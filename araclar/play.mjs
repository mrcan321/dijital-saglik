#!/usr/bin/env node
// Play Console ile konuşur. GitHub'daki "Play" işi çalıştırır; yetkiyi araclar/play-erisim.sh kurar.
//
//   PLAY_TOKEN=... node araclar/play.mjs durum                bağlantıyı dener, kanallardaki sürümleri yazar
//   PLAY_TOKEN=... node araclar/play.mjs yukle PAKET KANAL    imzalı .aab dosyasını kanala koyar (iç test: internal)
//   PLAY_TOKEN=... node araclar/play.mjs gecir KAYNAK HEDEF  kaynaktaki son sürümü hedef kanala da koyar (kapalı test: alpha)
//   PLAY_TOKEN=... node araclar/play.mjs magaza [KLASÖR]      mağaza sayfasını magaza/ klasöründeki metin ve görsellerle değiştirir
//
// Kayıtlar herkese açık olduğu için iletişim bilgisi veya test kullanıcısı yazılmaz.
import { readdir, readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const LANGUAGE = 'tr-TR';
const PACKAGE = 'io.github.mrcan321.dijitalsaglik.ebeveyn';
const HOST = process.env.PLAY_API ?? 'https://androidpublisher.googleapis.com';
const APP = `androidpublisher/v3/applications/${PACKAGE}`;

class PlayError extends Error {
  constructor(status, message) {
    super(status ? `Google ${status}: ${message}` : message);
    this.status = status;
  }
}

async function call(method, path, { body, headers } = {}) {
  const response = await fetch(`${HOST}/${path}`, {
    method,
    headers: { authorization: `Bearer ${process.env.PLAY_TOKEN}`, ...headers },
    body,
  });
  const text = await response.text();
  if (!response.ok) {
    let message = text.slice(0, 300);
    try { message = JSON.parse(text).error.message; } catch {}
    throw new PlayError(response.status, message);
  }
  return text ? JSON.parse(text) : {};
}

/** Değişiklikler bir taslakta toplanır. [work] bitince taslak silinir; hiçbir şey yayınlanmaz. */
async function lookAround(work) {
  const { id } = await call('POST', `${APP}/edits`);
  try {
    return await work(`${APP}/edits/${id}`);
  } finally {
    await call('DELETE', `${APP}/edits/${id}`);
  }
}

/** [work] bitince değişiklikler Play'e işlenir. Yarıda kalırsa taslak silinir, Play'de hiçbir şey değişmez. */
async function change(work) {
  const { id } = await call('POST', `${APP}/edits`);
  const edit = `${APP}/edits/${id}`;
  try {
    const result = await work(edit);
    await call('POST', `${edit}:commit`);
    return result;
  } catch (e) {
    await call('DELETE', edit).catch(() => {});
    throw e;
  }
}

const put = (path, body) => call('PUT', path, { body: JSON.stringify(body), headers: { 'content-type': 'application/json' } });
const upload = (path, body, type) => call('POST', `upload/${path}?uploadType=media`, { body, headers: { 'content-type': type } });

/** [version] ile bulunan sürümü [track] kanalında yayınlar. */
async function publish(track, version) {
  const release = (status) => change(async (edit) => {
    const versionCode = await version(edit);
    await put(`${edit}/tracks/${track}`, { track, releases: [{ versionCodes: [`${versionCode}`], status }] });
    return versionCode;
  });
  try {
    console.log(`${track}: sürüm ${await release('completed')} yayında`);
  } catch (e) {
    // Hiç yayınlanmamış uygulamada Google yalnızca taslak kabul eder.
    if (!(e instanceof PlayError) || !/status draft/.test(e.message)) throw e;
    console.log(`${track}: sürüm ${await release('draft')} taslak olarak yüklendi`);
    console.log('Uygulamanın ilk kurulumu bitmediği için Google yayını Play Console\'da elle başlatmanı istiyor.');
  }
}

const HELP = {
  401: 'Kimlik kabul edilmedi. Google Cloud tarafı eksik olabilir: araclar/play-erisim.sh yeniden çalıştırılabilir.',
  403: 'Servis hesabının izni yok. Play Console > Kullanıcılar ve izinler: davet ve uygulama izinleri docs/play.md içinde.',
  404: 'Uygulama bulunamadı. Play Console\'da paket adı farklı olabilir veya ilk paketin elle yüklenmesi gerekir.',
};

const commands = {
  async durum() {
    const tracks = await lookAround(async (edit) => (await call('GET', `${edit}/tracks`)).tracks ?? []);
    console.log(`Bağlantı çalışıyor: ${PACKAGE}`);
    for (const { track, releases = [] } of tracks) {
      const text = releases.map((r) => `${(r.versionCodes ?? []).join('+') || 'boş'} (${r.status})`).join(', ');
      console.log(`  ${track}: ${text || 'sürüm yok'}`);
    }
  },

  async yukle(path, track) {
    if (!path || !track) usage();
    const bundle = await readFile(path);
    await publish(track, async (edit) => (await upload(`${edit}/bundles`, bundle, 'application/octet-stream')).versionCode);
  },

  /** Denenmiş paket yeniden derlenmeden bir sonraki kanala geçer. */
  async gecir(from, to) {
    if (!from || !to) usage();
    await publish(to, async (edit) => {
      const { releases = [] } = await call('GET', `${edit}/tracks/${from}`);
      const versions = releases.filter((it) => it.status === 'completed').flatMap((it) => it.versionCodes ?? []).map(Number);
      if (!versions.length) throw new PlayError(null, `${from} kanalında yayında sürüm yok`);
      return Math.max(...versions);
    });
  },

  async magaza(folder = fileURLToPath(new URL('../magaza', import.meta.url))) {
    const text = async (name) => (await readFile(`${folder}/${name}.txt`, 'utf8')).trim();
    const listing = { language: LANGUAGE, title: await text('baslik'), shortDescription: await text('kisa'), fullDescription: await text('uzun') };
    const files = (await readdir(`${folder}/gorseller`)).sort();
    const images = {
      icon: ['simge.png'],
      featureGraphic: ['kapak.png'],
      phoneScreenshots: files.filter((it) => /^ekran-\d+\.png$/.test(it)),
    };
    await change(async (edit) => {
      const page = `${edit}/listings/${LANGUAGE}`;
      await put(page, listing);
      for (const [type, names] of Object.entries(images)) {
        await call('DELETE', `${page}/${type}`);
        for (const name of names) await upload(`${page}/${type}`, await readFile(`${folder}/gorseller/${name}`), 'image/png');
      }
    });
    console.log(`Mağaza sayfası güncellendi: ${listing.title}, ${images.phoneScreenshots.length} ekran görüntüsü`);
  },
};

function usage() {
  console.error('Kullanım: PLAY_TOKEN=... node araclar/play.mjs durum | yukle PAKET KANAL | gecir KAYNAK HEDEF | magaza [KLASÖR]');
  process.exit(2);
}

const command = commands[process.argv[2]];
if (!command || !process.env.PLAY_TOKEN) usage();
try {
  await command(...process.argv.slice(3));
} catch (e) {
  if (!(e instanceof PlayError)) throw e;
  console.error(e.message);
  if (HELP[e.status]) console.error(HELP[e.status]);
  process.exit(1);
}
