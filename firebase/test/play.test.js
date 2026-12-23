// araclar/play.mjs'yi Google Play'in yerine geçen yerel bir sunucuyla dener.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import http from 'node:http';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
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
