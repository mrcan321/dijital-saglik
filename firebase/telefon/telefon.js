// Emülatördeki telefonu ADB ile, Chrome'u DevTools ile kullanır; testlerin eli ve gözüdür.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { promisify } from 'node:util';
import { inflateSync } from 'node:zlib';

const run = promisify(execFile);
const ADB = process.env.ADB ?? (process.env.ANDROID_HOME ? `${process.env.ANDROID_HOME}/platform-tools/adb` : 'adb');
/** Donanım hızlandırması olmayan bir makinede süreleri uzatmak için. */
const SLOW = Number(process.env.YAVAS ?? 1);
export const APP = 'io.github.mrcan321.dijitalsaglik';
export const OUTPUT = new URL('../telefon-ciktisi/', import.meta.url).pathname;

export const sleep = (seconds) => new Promise((done) => setTimeout(done, seconds * 1000));

export async function adb(...args) {
  const { stdout } = await run(ADB, args, { maxBuffer: 64 << 20 });
  return stdout.replaceAll('\r', '');
}

/** Çıkış kodu sıfır olmasa da çıktıyı verir. */
export async function shell(command) {
  try {
    return await adb('shell', command);
  } catch (error) {
    if (typeof error.code !== 'number') throw error;
    return `${error.stdout ?? ''}${error.stderr ?? ''}`;
  }
}

export async function script(...args) {
  const { stdout, stderr } = await run(new URL('../../araclar/telefon.sh', import.meta.url).pathname, args, {
    maxBuffer: 64 << 20, env: { ...process.env, ADB },
  });
  return (stdout + stderr).replaceAll('\r', '');
}

/** [probe] doğru bir değer dönene kadar bekler ve o değeri verir. */
export async function until(what, probe, seconds = 30) {
  const end = Date.now() + seconds * 1000 * SLOW;
  let last;
  for (;;) {
    try {
      last = await probe();
      if (last) return last;
    } catch (error) {
      last = error;
    }
    if (Date.now() > end) assert.fail(`${what} (son görülen: ${last instanceof Error ? last.message : JSON.stringify(last)})`);
    await sleep(0.5);
  }
}

export async function isSuspended(name) {
  const text = await shell(`dumpsys package ${name}`);
  const state = /^ +User 0:.*suspended=(true|false)/m.exec(text);
  assert.ok(state, `${name} telefonda yok`);
  return state[1] === 'true';
}

export async function suspendedApps() {
  const text = await shell('dumpsys package packages');
  return text.split(/^ {2}Package \[/m).slice(1).filter((it) => /suspended=true/.test(it)).map((it) => it.slice(0, it.indexOf(']')));
}

/** Şu an ekranda olan "paket/etkinlik". */
export async function front() {
  return /topResumedActivity=ActivityRecord\{\S+ \S+ (\S+)/.exec(await shell('dumpsys activity activities'))?.[1] ?? '';
}

export const home = () => shell('input keyevent WAKEUP; wm dismiss-keyguard; input keyevent HOME');

/** Uygulamayı ana ekrandaki simgesine dokunulmuş gibi açar. */
export async function launch(name) {
  const found = (await shell(`cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER ${name}`)).trim().split('\n').at(-1);
  assert.match(found, /\//, `${name} açılamıyor: ${found}`);
  await shell(`am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10000000 -n '${found}'`);
}

export const setting = async (table, key) => (await shell(`settings get ${table} ${key}`)).trim();

export async function userRestrictions() {
  const text = await shell('dumpsys user');
  return new Set(/Effective restrictions:\n([\s\S]*?)\n\s*\n|Effective restrictions:\n((?: {4,}\S+\n)+)/.exec(text)?.[0].match(/no_\w+/g) ?? []);
}

// --- Ekran ---

const decode = (text) => text.replace(/&(#\d+|\w+);/g, (all, name) =>
  name[0] === '#' ? String.fromCodePoint(Number(name.slice(1))) : { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }[name] ?? all);

/** Ekrandaki yazılar ve düğmeler. */
export async function screen() {
  const xml = await until('ekran okunmalı', async () => {
    const text = await shell('rm -f /sdcard/ekran.xml; uiautomator dump /sdcard/ekran.xml >/dev/null; cat /sdcard/ekran.xml');
    return text.startsWith('<?xml') && text;
  }, 60);
  return [...xml.matchAll(/<node ([^>]*)>/g)].map(([, attributes]) => {
    const node = Object.fromEntries([...attributes.matchAll(/([\w-]+)="([^"]*)"/g)].map(([, key, value]) => [key, decode(value)]));
    const [left, top, right, bottom] = node.bounds.match(/\d+/g).map(Number);
    return { ...node, label: node.text || node['content-desc'], left, top, right, bottom, x: (left + right) >> 1, y: (top + bottom) >> 1 };
  });
}

/** Düğmenin yazısı değil, onu saran kutu kapalı görünür. */
export const isEnabled = (button, nodes) =>
  nodes.filter((it) => it.left <= button.x && button.x < it.right && it.top <= button.y && button.y < it.bottom).every((it) => it.enabled === 'true');

export async function tap(match, nodes) {
  const found = (nodes ?? await screen()).find((it) => (match instanceof RegExp ? match.test(it.label) : it.label === match));
  assert.ok(found, `ekranda yok: ${match}`);
  await shell(`input tap ${found.x} ${found.y}`);
}

/** Yazı görünene kadar aşağı kaydırır, sonra dokunur. */
export async function scrollAndTap(match) {
  for (let i = 0; i < 8; i += 1) {
    const nodes = await screen();
    if (nodes.some((it) => it.label === match)) return tap(match, nodes);
    await shell('input swipe 540 1700 540 700 800');
    await sleep(1);
  }
  assert.fail(`ekranda bulunamadı: ${match}. Görünenler: ${(await screen()).map((it) => it.label).filter(Boolean).join(' | ')}`);
}

/** Ekranın renkliliği: 0 gri, 1 tam renkli. Emülatörün kendi çizdiği görüntüye bakar; Android'in ekran görüntüsü renkleri değiştirmeden verir. */
export async function colorfulness(name) {
  const folder = `${OUTPUT}${name}/`;
  rmSync(folder, { recursive: true, force: true });
  mkdirSync(folder, { recursive: true });
  await adb('emu', 'screenrecord', 'screenshot', folder);
  const file = await until('emülatör görüntüsü oluşmalı', () => readdirSync(folder).find((it) => it.endsWith('.png')));
  await sleep(1);
  return pngColorfulness(readFileSync(folder + file));
}

export function pngColorfulness(png) {
  const width = png.readUInt32BE(16);
  const height = png.readUInt32BE(20);
  const channels = { 2: 3, 6: 4 }[png[25]];
  assert.ok(png[24] === 8 && channels, 'beklenmeyen PNG türü');
  const parts = [];
  for (let at = 8; at < png.length; at += png.readUInt32BE(at) + 12) {
    if (png.toString('latin1', at + 4, at + 8) === 'IDAT') parts.push(png.subarray(at + 8, at + 8 + png.readUInt32BE(at)));
  }
  const data = inflateSync(Buffer.concat(parts));
  const stride = width * channels;
  let above = Buffer.alloc(stride);
  let most = 0;
  for (let row = 0; row < height; row += 1) {
    const filter = data[row * (stride + 1)];
    const line = Buffer.from(data.subarray(row * (stride + 1) + 1, (row + 1) * (stride + 1)));
    for (let i = 0; i < stride; i += 1) {
      const a = i >= channels ? line[i - channels] : 0;
      const b = above[i];
      const c = i >= channels ? above[i - channels] : 0;
      const p = a + b - c;
      const paeth = Math.abs(p - a) <= Math.abs(p - b) && Math.abs(p - a) <= Math.abs(p - c) ? a : Math.abs(p - b) <= Math.abs(p - c) ? b : c;
      line[i] = (line[i] + [0, a, b, (a + b) >> 1, paeth][filter]) & 255;
    }
    for (let i = 0; i < stride; i += channels) {
      most = Math.max(most, Math.max(line[i], line[i + 1], line[i + 2]) - Math.min(line[i], line[i + 1], line[i + 2]));
    }
    above = line;
  }
  return most / 255;
}

/** Bir test düştüğünde ne olduğunu anlamak için. */
export async function record(name) {
  mkdirSync(OUTPUT, { recursive: true });
  const { stdout } = await run(ADB, ['exec-out', 'screencap', '-p'], { maxBuffer: 64 << 20, encoding: 'buffer' });
  writeFileSync(`${OUTPUT}${name}.png`, stdout);
  writeFileSync(`${OUTPUT}${name}.txt`, await shell('dumpsys activity activities | grep -E "Resumed|Hist"; dumpsys color_display; dumpsys notification | grep -A60 "Zen Mode"; logcat -d -t 1500'));
}

// --- Chrome ---

/** Chrome'u bilgisayardan kullanır. Adresi yine Chrome'un kendisi açar, yani yönetici kuralları geçerlidir. */
export class Chrome {
  static async open() {
    // İlk açılış soruları olmasın. Yalnızca geliştirme imajlarında okunur.
    await shell(`echo "chrome --disable-fre --no-first-run --no-default-browser-check" > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome`);
    await shell('am force-stop com.android.chrome; am start -a android.intent.action.VIEW -d about:blank -p com.android.chrome');
    await adb('forward', 'tcp:9333', 'localabstract:chrome_devtools_remote');
    const page = await until('Chrome açılmalı', async () => {
      const pages = await (await fetch('http://127.0.0.1:9333/json/list')).json();
      return pages.find((it) => it.type === 'page');
    }, 90);
    const socket = new WebSocket(page.webSocketDebuggerUrl);
    await new Promise((done, failed) => { socket.onopen = done; socket.onerror = () => failed(new Error('DevTools bağlantısı kurulamadı')); });
    return new Chrome(socket);
  }

  constructor(socket) {
    this.socket = socket;
    this.waiting = new Map();
    this.last = 0;
    socket.onmessage = ({ data }) => {
      const message = JSON.parse(data);
      this.waiting.get(message.id)?.(message);
      this.waiting.delete(message.id);
    };
  }

  async send(method, params = {}) {
    const id = (this.last += 1);
    const answer = await new Promise((done, failed) => {
      this.waiting.set(id, done);
      setTimeout(() => failed(new Error(`${method} cevapsız kaldı`)), 60_000 * SLOW).unref();
      this.socket.send(JSON.stringify({ id, method, params }));
    });
    assert.ok(!answer.error, answer.error?.message);
    return answer.result;
  }

  /** @returns açılmadıysa Chrome'un hata adı, açıldıysa sayfanın son adresi */
  async go(url) {
    const { errorText } = await this.send('Page.navigate', { url });
    if (errorText) return errorText;
    await sleep(1.5);
    return decodeURIComponent((await this.send('Runtime.evaluate', { expression: 'location.href' })).result.value);
  }

  close() {
    this.socket.close();
  }
}
