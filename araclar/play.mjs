#!/usr/bin/env node
// Play Console ile konuşur. GitHub'daki "Play" işi çalıştırır; yetkiyi araclar/play-erisim.sh kurar.
//
//   PLAY_TOKEN=... node araclar/play.mjs durum                bağlantıyı dener, kanallardaki sürümleri yazar
//   PLAY_TOKEN=... node araclar/play.mjs yukle PAKET KANAL    imzalı .aab dosyasını kanala koyar (iç test: internal)
//
// Kayıtlar herkese açık olduğu için iletişim bilgisi veya test kullanıcısı yazılmaz.
import { readFile } from 'node:fs/promises';

const PACKAGE = 'io.github.mrcan321.dijitalsaglik.ebeveyn';
const HOST = process.env.PLAY_API ?? 'https://androidpublisher.googleapis.com';
const APP = `androidpublisher/v3/applications/${PACKAGE}`;

class PlayError extends Error {
  constructor(status, message) {
    super(`Google ${status}: ${message}`);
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

/** Paketi [track] kanalına koyar ve yayınlar. Yarıda kalırsa taslak silinir, Play'deki sürüm değişmez. */
async function publish(bundle, track, status) {
  const { id } = await call('POST', `${APP}/edits`);
  const edit = `${APP}/edits/${id}`;
  try {
    const { versionCode } = await call('POST', `upload/${edit}/bundles?uploadType=media`, {
      body: bundle,
      headers: { 'content-type': 'application/octet-stream' },
    });
    await call('PUT', `${edit}/tracks/${track}`, {
      body: JSON.stringify({ track, releases: [{ versionCodes: [`${versionCode}`], status }] }),
      headers: { 'content-type': 'application/json' },
    });
    await call('POST', `${edit}:commit`);
    return versionCode;
  } catch (e) {
    await call('DELETE', edit).catch(() => {});
    throw e;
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
    try {
      console.log(`${track}: sürüm ${await publish(bundle, track, 'completed')} yayında`);
    } catch (e) {
      // Hiç yayınlanmamış uygulamada Google yalnızca taslak kabul eder.
      if (!(e instanceof PlayError) || !/status draft/.test(e.message)) throw e;
      console.log(`${track}: sürüm ${await publish(bundle, track, 'draft')} taslak olarak yüklendi`);
      console.log('Uygulamanın ilk kurulumu bitmediği için Google yayını Play Console\'da elle başlatmanı istiyor.');
    }
  },
};

function usage() {
  console.error('Kullanım: PLAY_TOKEN=... node araclar/play.mjs durum | yukle PAKET KANAL');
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
