// araclar/play.mjs'yi Google Play'in yerine geçen yerel bir sunucuyla dener.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import http from 'node:http';
import { mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const SCRIPT = fileURLToPath(new URL('../../araclar/play.mjs', import.meta.url));
const APP = '/androidpublisher/v3/applications/io.github.mrcan321.dijitalsaglik.ebeveyn';

const folder = mkdtempSync(join(tmpdir(), 'play-'));
const BUNDLE = join(folder, 'uygulama.aab');
writeFileSync(BUNDLE, Buffer.from([0x50, 0x4b, 3, 4, 0, 0xff]));
after(() => rmSync(folder, { recursive: true }));

/** @param answers "YÖNTEM yol" -> [durum, gövde] veya gelen gövdeye göre bunu veren işlev */
async function play(answers, ...args) {
  const calls = [];
  const bodies = {};
  const server = http.createServer(async (req, res) => {
    const name = `${req.method} ${req.url}`;
    calls.push(name);
    const chunks = [];
    for await (const chunk of req) chunks.push(chunk);
    bodies[name] = Buffer.concat(chunks);
    const answer = answers[name] ?? [500, {}];
    const [status, body] = req.headers.authorization !== 'Bearer izin' ? [401, {}] : typeof answer === 'function' ? answer(bodies) : answer;
    res.writeHead(status, { 'content-type': 'application/json' }).end(JSON.stringify(body));
  });
  await new Promise((done) => server.listen(0, '127.0.0.1', done));
  const env = { ...process.env, PLAY_TOKEN: 'izin', PLAY_API: `http://127.0.0.1:${server.address().port}` };
  const result = await new Promise((done) =>
    execFile('node', [SCRIPT, ...args], { env }, (error, stdout, stderr) => done({ code: error?.code ?? 0, stdout, stderr })));
  server.close();
  return { ...result, calls, bodies };
}

test('durum: kanalları yazar, açtığı taslağı siler', async () => {
  const { code, stdout, calls } = await play({
    [`POST ${APP}/edits`]: [200, { id: '7' }],
    [`GET ${APP}/edits/7/tracks`]: [200, { tracks: [
      { track: 'internal', releases: [{ versionCodes: ['3'], status: 'completed' }] },
      { track: 'production' },
    ] }],
    [`DELETE ${APP}/edits/7`]: [200, {}],
  }, 'durum');
  assert.equal(code, 0);
  assert.match(stdout, /internal: 3 \(completed\)\n {2}production: sürüm yok/);
  assert.deepEqual(calls.at(-1), `DELETE ${APP}/edits/7`);
});

test('durum: izin yoksa ne yapılacağını söyler', async () => {
  const { code, stderr } = await play({
    [`POST ${APP}/edits`]: [403, { error: { message: 'The caller does not have permission' } }],
  }, 'durum');
  assert.equal(code, 1);
  assert.match(stderr, /Google 403: The caller does not have permission\nServis hesabının izni yok/);
});

const EDIT = `${APP}/edits/7`;
const uploading = {
  [`POST ${APP}/edits`]: [200, { id: '7' }],
  [`POST /upload${EDIT}/bundles?uploadType=media`]: [200, { versionCode: 12 }],
  [`PUT ${EDIT}/tracks/internal`]: [200, {}],
  [`POST ${EDIT}:commit`]: [200, {}],
  [`DELETE ${EDIT}`]: [200, {}],
};
const release = (bodies) => JSON.parse(bodies[`PUT ${EDIT}/tracks/internal`]).releases[0];

test('yukle: paketi olduğu gibi gönderir ve kanalda yayınlar', async () => {
  const { code, stdout, calls, bodies } = await play(uploading, 'yukle', BUNDLE, 'internal');
  assert.equal(code, 0);
  assert.match(stdout, /internal: sürüm 12 yayında/);
  assert.deepEqual([...bodies[`POST /upload${EDIT}/bundles?uploadType=media`]], [0x50, 0x4b, 3, 4, 0, 0xff]);
  assert.deepEqual(release(bodies), { versionCodes: ['12'], status: 'completed' });
  assert.equal(calls.at(-1), `POST ${EDIT}:commit`);
});

test('yukle: hiç yayınlanmamış uygulamada taslak bırakır', async () => {
  const { code, stdout, bodies } = await play({
    ...uploading,
    [`POST ${EDIT}:commit`]: (seen) => release(seen).status === 'draft'
      ? [200, {}]
      : [400, { error: { message: 'Only releases with status draft may be created on draft app.' } }],
  }, 'yukle', BUNDLE, 'internal');
  assert.equal(code, 0);
  assert.match(stdout, /sürüm 12 taslak olarak yüklendi/);
  assert.equal(release(bodies).status, 'draft');
});

test('yukle: Google paketi reddederse sebebi yazar ve taslağı siler', async () => {
  const { code, stderr, calls } = await play({
    ...uploading,
    [`POST /upload${EDIT}/bundles?uploadType=media`]: [403, { error: { message: 'Version code 12 has already been used.' } }],
  }, 'yukle', BUNDLE, 'internal');
  assert.equal(code, 1);
  assert.match(stderr, /Version code 12 has already been used/);
  assert.equal(calls.at(-1), `DELETE ${EDIT}`);
});

test('yukle: kanal yazılmazsa hiçbir şey göndermez', async () => {
  const { code, calls } = await play(uploading, 'yukle', BUNDLE);
  assert.equal(code, 2);
  assert.deepEqual(calls, []);
});

test('magaza: metinleri ve görselleri sırayla değiştirir', async () => {
  const store = join(folder, 'magaza');
  mkdirSync(join(store, 'gorseller'), { recursive: true });
  for (const [name, text] of Object.entries({ baslik: 'Ad\n', kisa: 'Kısa\n', uzun: 'Uzun\nmetin\n' })) writeFileSync(join(store, `${name}.txt`), text);
  for (const name of ['simge', 'kapak', 'ekran-2', 'ekran-1']) writeFileSync(join(store, 'gorseller', `${name}.png`), name);
  const page = `${EDIT}/listings/tr-TR`;
  const seen = [];
  const answers = { ...uploading, [`PUT ${page}`]: [200, {}] };
  for (const type of ['icon', 'featureGraphic', 'phoneScreenshots']) {
    const name = `POST /upload${page}/${type}?uploadType=media`;
    answers[`DELETE ${page}/${type}`] = () => [200, seen.push(`${type} silindi`) && {}];
    answers[name] = (bodies) => [200, seen.push(`${type} ${bodies[name]}`) && {}];
  }
  const { code, bodies, calls } = await play(answers, 'magaza', store);
  assert.equal(code, 0);
  assert.deepEqual(JSON.parse(bodies[`PUT ${page}`]), { language: 'tr-TR', title: 'Ad', shortDescription: 'Kısa', fullDescription: 'Uzun\nmetin' });
  assert.deepEqual(seen, [
    'icon silindi', 'icon simge', 'featureGraphic silindi', 'featureGraphic kapak',
    'phoneScreenshots silindi', 'phoneScreenshots ekran-1', 'phoneScreenshots ekran-2',
  ]);
  assert.equal(calls.at(-1), `POST ${EDIT}:commit`);
});

test("magaza/ klasörü Google'ın sınırlarına uyar", () => {
  const store = fileURLToPath(new URL('../../magaza', import.meta.url));
  for (const [name, limit] of [['baslik', 30], ['kisa', 80], ['uzun', 4000]]) {
    const { length } = readFileSync(join(store, `${name}.txt`), 'utf8').trim();
    assert.ok(length > 0 && length <= limit, `${name}: ${length} harf, en çok ${limit}`);
  }
  // Yalnızca aile sürümünde olan özellikler mağazada anlatılmamalı.
  assert.doesNotMatch(readFileSync(join(store, 'uzun.txt'), 'utf8'), /adım|kamera|site|VPN|interneti (kes|durdur)|ana ekrandan gizle/i);
  // PNG başlığı: genişlik, yükseklik ve renk türü (2: saydamlıksız, 6: saydamlıklı).
  const look = (name) => {
    const png = readFileSync(join(store, 'gorseller', name));
    return { width: png.readUInt32BE(16), height: png.readUInt32BE(20), color: png[25], size: png.length };
  };
  const icon = look('simge.png');
  assert.deepEqual([icon.width, icon.height, icon.color], [512, 512, 6]);
  assert.ok(icon.size <= 1 << 20);
  const cover = look('kapak.png');
  assert.deepEqual([cover.width, cover.height, cover.color], [1024, 500, 2]);
  const shots = readdirSync(join(store, 'gorseller')).filter((it) => it.startsWith('ekran-'));
  assert.ok(shots.length >= 4 && shots.length <= 8, `${shots.length} ekran görüntüsü`);
  for (const name of shots) {
    const { width, height, color, size } = look(name);
    assert.deepEqual([width, height, color], [1080, 1920, 2], name);
    assert.ok(size <= 8 << 20, name);
  }
});
