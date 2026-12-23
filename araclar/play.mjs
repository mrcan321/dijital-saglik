#!/usr/bin/env node
// Play Console ile konuşur. GitHub'daki "Play" işi çalıştırır; yetkiyi araclar/play-erisim.sh kurar.
//
//   PLAY_TOKEN=... node araclar/play.mjs durum    bağlantıyı dener, kanallardaki sürümleri yazar
//
// Kayıtlar herkese açık olduğu için iletişim bilgisi veya test kullanıcısı yazılmaz.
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
};

const command = commands[process.argv[2]];
if (!command || !process.env.PLAY_TOKEN) {
  console.error(`Kullanım: PLAY_TOKEN=... node araclar/play.mjs ${Object.keys(commands).join('|')}`);
  process.exit(2);
}
try {
  await command(...process.argv.slice(3));
} catch (e) {
  if (!(e instanceof PlayError)) throw e;
  console.error(e.message);
  if (HELP[e.status]) console.error(HELP[e.status]);
  process.exit(1);
}
