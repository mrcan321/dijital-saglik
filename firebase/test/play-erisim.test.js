// araclar/play-erisim.sh'yi gerçek gcloud ile, Google'ın yerine geçen yerel bir sunucuya karşı çalıştırır.
import assert from 'node:assert/strict';
import { execFile, spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';

const SCRIPT = new URL('../../araclar/play-erisim.sh', import.meta.url).pathname;
const REPOSITORY = '1506234905';
const skip = spawnSync('gcloud', ['--version']).error ? 'gcloud yok' : false;
let google;
let server;
let config;

/** Google Cloud'daki durum. Betiğin sorduklarını bilir, tanımadığı isteği hata sayar. */
class Google {
  projects = new Map();
  unknown = [];
  termsAccepted = true;
  /** Yeni hesap, yetki verilirken bu kadar istek boyunca henüz görünmez. */
  slowAccounts = 0;

  answer(method, path, body) {
    const done = (response = {}) => [200, { name: 'operations/1', done: true, response }];
    const missing = [404, { error: { code: 404, status: 'NOT_FOUND', message: 'yok' } }];
    if (path.includes('/operations/')) return done();
    if (path.startsWith('/v1/projects?') || path === '/v1/projects') {
      if (method === 'GET') return [200, { projects: [...this.projects.values()].map(this.publicProject) }];
      if (!this.termsAccepted) return [403, { error: { code: 403, status: 'PERMISSION_DENIED', message: 'Callers must accept Terms of Service' } }];
      this.projects.set(body.projectId, { projectId: body.projectId, services: [], accounts: [], pools: new Map(), policy: { bindings: [] } });
      return done();
    }
    // Servis hesabı "projects/-/serviceAccounts/e-posta" diye de sorulabilir; projesi e-postasındadır.
    const id = /projects\/([^/:?]+)/.exec(path)?.[1];
    const project = this.projects.get(id === '-' ? /@([^.]+)\.iam/.exec(decodeURIComponent(path))?.[1] : id);
    if (!project) return missing;
    if (method === 'GET' && /^\/v1\/projects\/[^/:?]+(\?|$)/.test(path)) return [200, this.publicProject(project)];
    if (path.includes('/services')) {
      if (method === 'GET') return [200, { services: [] }];
      project.services.push(...(body.serviceIds ?? [/services\/([^:]+):/.exec(path)[1]]));
      return done();
    }
    const account = /\/serviceAccounts\/([^:?]+)/.exec(path)?.[1];
    if (path.includes('/serviceAccounts')) {
      if (path.includes(':getIamPolicy')) {
        if (this.slowAccounts-- > 0) return missing;
        return [200, project.policy];
      }
      if (path.includes(':setIamPolicy')) return [200, (project.policy = body.policy)];
      if (method === 'POST') {
        const created = { email: `${body.accountId}@${project.projectId}.iam.gserviceaccount.com`, projectId: project.projectId };
        project.accounts.push(created);
        return [200, created];
      }
      return project.accounts.some((it) => it.email === decodeURIComponent(account)) ? [200, project.accounts[0]] : missing;
    }
    const [, pool, provider] = /workloadIdentityPools(?:\/([^/?]+))?(?:\/providers(?:\/([^/?]+))?)?/.exec(path) ?? [];
    if (path.includes('/providers')) {
      const query = new URLSearchParams(path.split('?')[1]);
      if (method === 'GET') return project.pools.get(pool)?.[provider] ? [200, project.pools.get(pool)[provider]] : missing;
      const providers = project.pools.get(pool);
      const name = provider ?? query.get('workloadIdentityPoolProviderId');
      providers[name] = { ...providers[name], ...body };
      return done(providers[name]);
    }
    if (path.includes('/workloadIdentityPools')) {
      if (method === 'GET') return project.pools.has(pool) ? [200, { state: 'ACTIVE' }] : missing;
      project.pools.set(new URLSearchParams(path.split('?')[1]).get('workloadIdentityPoolId'), {});
      return done();
    }
    this.unknown.push(`${method} ${path}`);
    return [500, { error: { code: 500, message: 'tanınmayan istek' } }];
  }

  publicProject = ({ projectId }) => ({ projectId, projectNumber: '42', name: 'Play yukleme', lifecycleState: 'ACTIVE' });
}

beforeEach(async () => {
  google = new Google();
  config = mkdtempSync(join(tmpdir(), 'gcloud-'));
  server = createServer((request, response) => {
    let text = '';
    request.on('data', (part) => (text += part));
    request.on('end', () => {
      const [status, body] = google.answer(request.method, request.url, text ? JSON.parse(text) : {});
      response.writeHead(status, { 'content-type': 'application/json' }).end(JSON.stringify(body));
    });
  });
  await new Promise((ready) => server.listen(0, '127.0.0.1', ready));
});

afterEach(() => {
  server.close();
  rmSync(config, { recursive: true, force: true });
});

const run = () => {
  const local = `http://127.0.0.1:${server.address().port}/`;
  const endpoints = Object.fromEntries(['CLOUDRESOURCEMANAGER', 'SERVICEUSAGE', 'IAM'].map((it) => [`CLOUDSDK_API_ENDPOINT_OVERRIDES_${it}`, local]));
  const env = { PATH: process.env.PATH, HOME: config, NO_PROXY: '127.0.0.1', CLOUDSDK_CONFIG: config, CLOUDSDK_AUTH_ACCESS_TOKEN: 'sahte', CLOUDSDK_CORE_DISABLE_USAGE_REPORTING: 'true', BEKLEME: '0', ...endpoints };
  return new Promise((done) => execFile(SCRIPT, { env, timeout: 100_000 }, (error, stdout, stderr) => done({ code: error?.code ?? 0, stdout, stderr })));
};

function assertReady() {
  assert.deepEqual(google.unknown, []);
  assert.equal(google.projects.size, 1);
  const [project] = google.projects.values();
  assert.ok(project.services.includes('androidpublisher.googleapis.com'));
  assert.equal(project.accounts.length, 1);
  const provider = project.pools.get('github').depo;
  assert.equal(provider.attributeCondition, `assertion.repository_id == '${REPOSITORY}' && assertion.ref == 'refs/heads/main'`);
  assert.equal(provider.oidc.issuerUri, 'https://token.actions.githubusercontent.com');
  assert.deepEqual(project.policy.bindings, [
    {
      role: 'roles/iam.workloadIdentityUser',
      members: [`principalSet://iam.googleapis.com/projects/42/locations/global/workloadIdentityPools/github/attribute.repository_id/${REPOSITORY}`],
    },
  ]);
  return project;
}

test('sıfırdan kurar ve gönderilecek iki satırı yazar', { skip }, async () => {
  google.slowAccounts = 2;
  const { code, stdout, stderr } = await run();
  assert.equal(code, 0, stderr);
  const project = assertReady();
  assert.ok(stdout.includes(`servis hesabı: github-yukleme@${project.projectId}.iam.gserviceaccount.com`), stdout);
  assert.ok(stdout.includes('sağlayıcı: projects/42/locations/global/workloadIdentityPools/github/providers/depo'), stdout);
});

test('ikinci kez çalışınca aynı projeyi kullanır, hiçbir şeyi iki kez açmaz', { skip }, async () => {
  assert.equal((await run()).code, 0);
  const again = await run();
  assert.equal(again.code, 0, again.stderr);
  assert.match(again.stdout, /Proje var: play-yukleme-/);
  assertReady();
});

test('şartlar kabul edilmemişse ne yapılacağını söyler', { skip }, async () => {
  google.termsAccepted = false;
  const { code, stderr } = await run();
  assert.equal(code, 1);
  assert.match(stderr, /console\.cloud\.google\.com adresinde şartları kabul edip/);
});
