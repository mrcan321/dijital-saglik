// araclar/firebase.sh'yi ve onu çağıran play-kurulum.sh'yi gerçek Firebase aracıyla, Google'ın yerine geçen yerel bir sunucuya karşı çalıştırır.
import assert from 'node:assert/strict';
import { execFile, execFileSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, statSync, symlinkSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';

const ROOT = new URL('../..', import.meta.url).pathname;
const PACKAGE = 'io.github.mrcan321.dijitalsaglik';
let dir;
let server;
let google;

/** Google'daki durum. Yalnızca Firebase aracının sorduklarını bilir, tanımadığı isteği hata sayar. */
class Google {
  projects = new Map();
  unknown = [];
  /** Hesabın kabul etmediği şartlar: 'cloud', 'firebase' veya hiçbiri. */
  missingTerms = null;
  /** Yeni projede yetki yayılana kadar reddedilecek istek sayısı. */
  denials = 0;

  answer(method, path, body) {
    const done = (response = {}) => [200, { name: 'operations/1', done: true, response }];
    const project = this.projects.get(/projects\/([^/:?]+)/.exec(path)?.[1]);
    if (path.includes('/token')) return [200, { access_token: 'sahte', expires_in: 3600, scope: 'https://www.googleapis.com/auth/cloud-platform' }];
    if (path.includes('/operations/')) return done();
    if (method === 'GET' && /^\/v1beta1\/projects(\?|$)/.test(path)) {
      return [200, { results: [...this.projects.values()].filter((it) => it.firebase).map(({ projectId }) => ({ projectId, projectNumber: '1', displayName: projectId })) }];
    }
    if (method === 'POST' && path === '/v1/projects') {
      if (this.missingTerms === 'cloud') {
        return [200, { name: 'operations/1', done: true, error: { code: 9, message: 'Callers must accept Terms of Service' } }];
      }
      if (this.projects.has(body.projectId)) return [409, { error: { code: 409, message: 'var' } }];
      this.projects.set(body.projectId, { projectId: body.projectId, apps: [] });
      return done();
    }
    if (path.endsWith(':addFirebase')) {
      if (!project || this.missingTerms === 'firebase') return [403, { error: { code: 403, message: 'The caller does not have permission' } }];
      project.firebase = true;
      return done({ projectId: project.projectId });
    }
    if (path.endsWith(':testIamPermissions')) return [200, { permissions: body.permissions }];
    if (path.includes('/services/')) {
      if (this.denials > 0) {
        this.denials -= 1;
        return [403, { error: { code: 403, message: 'Caller does not have required permission to use project' } }];
      }
      return [200, { state: 'ENABLED' }];
    }
    if (path.includes('/config')) {
      const file = { project_info: { project_id: [...this.projects.keys()][0] } };
      return [200, { configFilename: 'google-services.json', configFileContents: Buffer.from(JSON.stringify(file)).toString('base64') }];
    }
    if (path.includes('/androidApps') || path.includes(':searchApps')) {
      if (method === 'GET') return [200, { apps: project.apps }];
      const app = { ...body, appId: `1:1:android:${project.apps.length + 1}`, platform: 'ANDROID' };
      project.apps.push(app);
      return done(app);
    }
    if (path.includes('/databases')) {
      if (method === 'POST') {
        project.database = body;
        return done(body);
      }
      return project.database ? [200, project.database] : [404, { error: { code: 404, message: 'yok' } }];
    }
    if (path.endsWith(':provisionFirebaseApp')) {
      this.projects.get(body.parent.split('/')[1]).auth = body.firebaseAuthInput;
      return done();
    }
    if (path.endsWith(':test')) return [200, {}];
    if (path.includes('/rulesets')) {
      if (method === 'POST') {
        project.rules = body.source.files[0].content;
        return [200, { name: `projects/${project.projectId}/rulesets/1` }];
      }
      return [200, { source: { files: [{ name: 'firestore.rules', content: project.rules }] } }];
    }
    if (path.includes('/releases')) {
      if (method === 'GET') return [200, { releases: project.release ? [project.release] : [] }];
      project.release = body.release ?? body;
      return [200, project.release];
    }
    this.unknown.push(`${method} ${path}`);
    return [404, { error: { code: 404, message: 'tanınmayan istek' } }];
  }
}

beforeEach(async () => {
  dir = mkdtempSync(join(tmpdir(), 'kurulum-'));
  for (const name of ['araclar', 'app/src/play', 'firebase']) mkdirSync(join(dir, name), { recursive: true });
  for (const name of ['araclar/firebase.sh', 'araclar/play-kurulum.sh', 'araclar/play-ayarlari.mjs', 'firebase/firebase.json', 'firebase/firestore.rules', 'firebase/package.json']) cpSync(join(ROOT, name), join(dir, name));
  symlinkSync(join(ROOT, 'firebase/node_modules'), join(dir, 'firebase/node_modules'));
  google = new Google();
  server = createServer(async (request, response) => {
    let text = '';
    for await (const chunk of request) text += chunk;
    let body;
    try { body = JSON.parse(text); } catch { body = {}; }
    const [status, answer] = google.answer(request.method, decodeURIComponent(request.url), body);
    response.writeHead(status, { 'content-type': 'application/json' }).end(JSON.stringify(answer));
  });
  await new Promise((resolve) => { server.listen(0, '127.0.0.1', resolve); });
});
afterEach(() => {
  server.close();
  rmSync(dir, { recursive: true });
});

const setUp = (...args) => run('firebase.sh', args);

function run(script, args = [], change = {}) {
  const url = `http://127.0.0.1:${server.address().port}`;
  const env = { ...process.env, HOME: dir, XDG_CONFIG_HOME: join(dir, 'ayar'), FIREBASE_TOKEN: 'sahte', CI: '1', BEKLEME: '0' };
  // Hiçbir istek gerçek Google'a gitmesin.
  for (const name of Object.keys(env)) if (/_proxy$/i.test(name) || name === 'GOOGLE_APPLICATION_CREDENTIALS') delete env[name];
  for (const name of [
    'FIREBASE_TOKEN_URL', 'FIREBASE_API_URL', 'FIREBASE_RESOURCEMANAGER_URL', 'FIRESTORE_URL', 'FIREBASE_RULES_URL',
    'FIREBASE_SERVICE_USAGE_URL', 'FIREBASE_AUTH_MANAGEMENT_URL', 'FIREBASE_IDENTITY_URL', 'FIREBASE_IAM_URL',
    'FIREBASE_AUTHPROXY_URL',
  ]) env[name] = url;
  Object.assign(env, change);
  return new Promise((resolve) => {
    execFile(join(dir, 'araclar', script), args, { env, timeout: 120_000 }, (error, stdout, stderr) => resolve({ code: error ? error.code : 0, out: stdout + stderr }));
  });
}
const settings = () => join(dir, 'app/google-services.json');

test('bos hesapta her seyi kurar, yeniden calistirilinca tekrarlamaz', async () => {
  const first = await setUp();
  assert.equal(first.code, 0, first.out);
  assert.equal(google.projects.size, 1);
  const [project] = google.projects.values();
  assert.match(project.projectId, /^dijital-saglik-[0-9a-f]{6}$/);
  assert.deepEqual(project.apps.map((it) => it.packageName), [PACKAGE]);
  assert.equal(project.database.locationId, 'europe-west3');
  assert.equal(project.database.type, 'FIRESTORE_NATIVE');
  assert.deepEqual(project.auth, { anonymousAuthProviderMode: 'PROVIDER_ENABLED' });
  assert.equal(project.rules, readFileSync(join(ROOT, 'firebase/firestore.rules'), 'utf8'));
  assert.ok(project.release, 'kurallar yayımlanmalı');
  assert.equal(JSON.parse(readFileSync(settings(), 'utf8')).project_info.project_id, project.projectId);

  const second = await setUp();
  assert.equal(second.code, 0, second.out);
  assert.equal(google.projects.size, 1);
  assert.equal(project.apps.length, 1);
  assert.deepEqual(google.unknown, []);
});

for (const terms of ['cloud', 'firebase']) {
  test(`${terms} sartlari kabul edilmemisse soyler, sonra ayni projeyle devam eder`, async () => {
    google.missingTerms = terms;
    const refused = await setUp('ailem-saglik');
    assert.notEqual(refused.code, 0);
    assert.match(refused.out, new RegExp(`şartları kabul et[^]*https://console\\.${terms}\\.google\\.com`));
    assert.ok(!existsSync(settings()));

    google.missingTerms = null;
    const retried = await setUp();
    assert.equal(retried.code, 0, retried.out);
    assert.deepEqual([...google.projects.keys()], ['ailem-saglik']);
  });
}

test('yeni projede yetki gec gelirse kendiliginden yeniden dener', async () => {
  google.denials = 2;
  const result = await setUp();
  assert.equal(result.code, 0, result.out);
  assert.match(result.out, /birazdan yeniden denenecek/);
  assert.equal(google.denials, 0);
  assert.ok([...google.projects.values()][0].release, 'kurallar yayımlanmalı');
});

test('baska projenin ayar dosyasinin uzerine yazmaz', async () => {
  assert.equal((await setUp('birinci-proje')).code, 0);
  const other = await setUp('ikinci-proje');
  assert.notEqual(other.code, 0);
  assert.match(other.out, /başka bir projeye ait: birinci-proje/);
  assert.deepEqual([...google.projects.keys()], ['birinci-proje']);
});

test('giris yapilmamissa ortamdaki baska bir kimlige guvenmeden giris ister', async () => {
  const result = await run('firebase.sh', [], { FIREBASE_TOKEN: '' });
  assert.notEqual(result.code, 0);
  assert.match(result.out, /Google hesabınla giriş yap/);
  assert.equal(google.projects.size, 0);
});

test('Play surumunun ayri projesini ve yukleme anahtarini hazirlar, ikinci calistirmada ikisini de korur', async () => {
  const PLAY = 'app/src/play/google-services.json';
  const first = await run('play-kurulum.sh');
  assert.equal(first.code, 0, first.out);
  const [project] = google.projects.values();
  assert.match(project.projectId, /^dijital-saglik-ebeveyn-[0-9a-f]{6}$/);
  assert.ok(project.projectId.length <= 30, 'Google en çok 30 harf kabul eder');
  assert.deepEqual(project.apps.map((it) => it.packageName), [`${PACKAGE}.ebeveyn`]);
  assert.ok(project.release, 'kurallar yayımlanmalı');
  assert.ok(!existsSync(settings()), 'aile sürümünün ayarına dokunmamalı');

  const file = join(dir, 'PLAY_AYARLARI.txt');
  assert.equal(statSync(file).mode & 0o777, 0o600);
  const line = readFileSync(file, 'utf8').trim();
  assert.match(line, /^[A-Za-z0-9+/=]+$/);
  const password = readFileSync(join(dir, 'dijital-saglik-play/sifre'), 'utf8');
  assert.match(password, /^[0-9a-f]{48}$/);
  assert.ok(!first.out.includes(password) && !first.out.includes(line.slice(0, 40)), 'gizli bilgi ekrana yazılmamalı');

  // GitHub'daki derleme aynı satırı açıp kullanabilmeli.
  rmSync(join(dir, PLAY));
  execFileSync('node', [join(dir, 'araclar/play-ayarlari.mjs'), 'ac'], { env: { ...process.env, PLAY_AYARLARI: `${line}\n` } });
  assert.equal(JSON.parse(readFileSync(join(dir, PLAY), 'utf8')).project_info.project_id, project.projectId);
  const signing = Object.fromEntries(readFileSync(join(dir, 'play-keystore.properties'), 'utf8').trim().split('\n').map((it) => it.split('=')));
  const listed = execFileSync('keytool', ['-J-Duser.language=en', '-list', '-v', '-keystore', join(dir, signing.storeFile), '-storepass', signing.storePassword, '-alias', signing.keyAlias], { encoding: 'utf8' });
  assert.match(listed, /PrivateKeyEntry/);
  assert.match(listed, /4096-bit RSA/);

  const second = await run('play-kurulum.sh');
  assert.equal(second.code, 0, second.out);
  assert.equal(google.projects.size, 1);
  assert.equal(readFileSync(file, 'utf8').trim(), line);
  assert.deepEqual(google.unknown, []);
});

test('yarim kopyalanmis Play ayarini anlasilir bicimde reddeder', () => {
  for (const broken of ['', 'eyJmaXJlYmFzZSI6']) {
    assert.throws(
      () => execFileSync('node', [join(dir, 'araclar/play-ayarlari.mjs'), 'ac'], { env: { ...process.env, PLAY_AYARLARI: broken }, stdio: 'pipe' }),
      (error) => /eksik veya yarım kopyalanmış/.test(error.stderr.toString()),
    );
  }
  assert.ok(!existsSync(join(dir, 'play-yukleme.jks')));
});
