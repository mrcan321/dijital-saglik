// araclar/play.mjs'yi Google Play'in yerine geçen yerel bir sunucuyla dener.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import http from 'node:http';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const SCRIPT = fileURLToPath(new URL('../../araclar/play.mjs', import.meta.url));
const APP = '/androidpublisher/v3/applications/io.github.mrcan321.dijitalsaglik.ebeveyn';

/** @param answers "YÖNTEM yol" -> [durum, gövde] */
async function play(answers, ...args) {
  const calls = [];
  const server = http.createServer((req, res) => {
    calls.push(`${req.method} ${req.url}`);
    const [status, body] = req.headers.authorization === 'Bearer izin' ? answers[calls.at(-1)] ?? [500, {}] : [401, {}];
    res.writeHead(status, { 'content-type': 'application/json' }).end(JSON.stringify(body));
  });
  await new Promise((done) => server.listen(0, '127.0.0.1', done));
  const env = { ...process.env, PLAY_TOKEN: 'izin', PLAY_API: `http://127.0.0.1:${server.address().port}` };
  const result = await new Promise((done) =>
    execFile('node', [SCRIPT, ...args], { env }, (error, stdout, stderr) => done({ code: error?.code ?? 0, stdout, stderr })));
  server.close();
  return { ...result, calls };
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
