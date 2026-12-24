// Emülatördeki telefonu ADB ile, Chrome'u DevTools ile kullanır; testlerin eli ve gözüdür.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { mkdirSync, mkdtempSync, readdirSync, writeFileSync } from 'node:fs';
import { homedir, tmpdir } from 'node:os';
import { join } from 'node:path';
import { promisify } from 'node:util';

const run = promisify(execFile);
const ADB = process.env.ADB ?? (process.env.ANDROID_HOME ? `${process.env.ANDROID_HOME}/platform-tools/adb` : 'adb');
/** Donanım hızlandırması olmayan bir makinede süreleri uzatmak için. */
const SLOW = Number(process.env.YAVAS ?? 1);
export const APP = 'io.github.mrcan321.dijitalsaglik';
const OUTPUT = new URL('../telefon-ciktisi/', import.meta.url).pathname;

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

/** Simgesi olan boş bir uygulama yapar. @returns APK'nın yolu */
export async function emptyApp(name, label) {
  const sdkRoot = process.env.ANDROID_HOME;
  assert.ok(sdkRoot, 'ANDROID_HOME gerekli');
  const newest = (folder) => join(sdkRoot, folder, readdirSync(join(sdkRoot, folder)).sort((a, b) => a.localeCompare(b, 'en', { numeric: true })).at(-1));
  const tools = newest('build-tools');
  const folder = mkdtempSync(join(tmpdir(), 'uygulama-'));
  const [manifest, apk] = [join(folder, 'AndroidManifest.xml'), join(folder, 'uygulama.apk')];
  writeFileSync(manifest, `<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="${name}" android:versionCode="1">
    <uses-sdk android:minSdkVersion="31" android:targetSdkVersion="35"/>
    <application android:label="${label}" android:hasCode="false">
      <activity android:name="android.app.Activity" android:exported="true">
        <intent-filter>
          <action android:name="android.intent.action.MAIN"/>
          <category android:name="android.intent.category.LAUNCHER"/>
        </intent-filter>
      </activity>
    </application>
  </manifest>`);
  await run(join(tools, 'aapt2'), ['link', '-o', apk, '--manifest', manifest, '-I', join(newest('platforms'), 'android.jar')]);
  const keys = join(process.env.ANDROID_USER_HOME ?? join(homedir(), '.android'), 'debug.keystore');
  await run(join(tools, 'apksigner'), ['sign', '--ks', keys, '--ks-pass', 'pass:android', apk]);
  return apk;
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
  // Android 12 yalnızca ikinci biçimi yazar.
  return /(?:topResumedActivity=|^ {2}ResumedActivity: )ActivityRecord\{\S+ \S+ (\S+)/m.exec(await shell('dumpsys activity activities'))?.[1] ?? '';
}

/** Bir işi yapan varsayılan uygulamanın paket adı. Android sürümüne göre değişir, telefona sorulur. */
export async function handlerOf(intent) {
  const found = (await shell(`cmd package resolve-activity --brief -a ${intent}`)).trim().split('\n').at(-1);
  assert.match(found, /^[\w.]+\/\S+$/, `${intent} için uygulama yok: ${found}`);
  return found.split('/')[0];
}

let launcher;

/** Tuş hemen işlenmez; beklenmezse sonradan açılan uygulamanın üstüne ana ekran gelir. */
export async function home() {
  launcher ??= await handlerOf('android.intent.action.MAIN -c android.intent.category.HOME');
  await shell('input keyevent WAKEUP; wm dismiss-keyguard; input keyevent HOME');
  for (let i = 0; i < 20 && !(await front()).startsWith(`${launcher}/`); i += 1) await sleep(0.25);
}

/** Uygulamayı ana ekrandaki simgesine dokunulmuş gibi açar. */
export async function launch(name) {
  const found = (await shell(`cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER ${name}`)).trim().split('\n').at(-1);
  assert.match(found, /\//, `${name} açılamıyor: ${found}`);
  await shell(`am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10000000 -n '${found}'`);
}

export const sdk = async () => Number(await shell('getprop ro.build.version.sdk'));

export const setting = async (table, key) => (await shell(`settings get ${table} ${key}`)).trim();

export async function userRestrictions() {
  const text = await shell('dumpsys user');
  // Adların çoğu "no_", birkaçı "disallow_" ile başlar.
  return new Set(/Effective restrictions:\n(?: {4,}\S+\n)+/.exec(text)?.[0].match(/\b(no|disallow)_\w+/g) ?? []);
}

// --- Ekran ---

const decode = (text) => text.replace(/&(#\d+|\w+);/g, (all, name) =>
  name[0] === '#' ? String.fromCodePoint(Number(name.slice(1))) : { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }[name] ?? all);

/** Ekrandaki yazılar ve düğmeler. */
export async function screen() {
  let tries = 0;
  const xml = await until('ekran okunmalı', async () => {
    // Android 12, hızlı geçişlerden sonra etkin pencereyi unutabiliyor ve ekran bir daha okunamıyor. O zaman bütün pencereler okunur.
    const windows = (tries += 1) > 4 ? '--windows' : '';
    const text = await shell(`rm -f /sdcard/ekran.xml; uiautomator dump ${windows} /sdcard/ekran.xml >/dev/null; cat /sdcard/ekran.xml`);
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
export const scrollAndTap = async (match) => tap(match, await scrollTo(match));

/** @returns yazının göründüğü ekran */
export async function scrollTo(match) {
  for (let i = 0; i < 10; i += 1) {
    const nodes = await screen();
    if (nodes.some((it) => it.label === match)) return nodes;
    // Klavye açıksa onun üstünde kalan yerden kaydırılır.
    await shell('input swipe 540 1400 540 600 800');
    await sleep(1);
  }
  assert.fail(`ekranda bulunamadı: ${match}. Görünenler: ${(await screen()).map((it) => it.label).filter(Boolean).join(' | ')}`);
}

/** Üstten inen arama bildirimindeki yeşil "Cevapla" düğmesine dokunur. Bu bildirim ekran dökümünde görünmez, rengiyle bulunur. */
export async function tapGreen() {
  const { stdout: image } = await run(ADB, ['exec-out', 'screencap'], { maxBuffer: 64 << 20, encoding: 'buffer' });
  const width = image.readUInt32LE(0);
  const top = Math.floor(image.readUInt32LE(4) / 3);
  const pixels = image.subarray(image.length - width * image.readUInt32LE(4) * 4);
  let count = 0;
  let x = 0;
  let y = 0;
  for (let at = 0; at < width * top; at += 1) {
    const [red, green, blue] = [pixels[at * 4], pixels[at * 4 + 1], pixels[at * 4 + 2]];
    if (green > 100 && green > red + 60 && green > blue + 40) {
      count += 1;
      x += at % width;
      y += Math.floor(at / width);
    }
  }
  assert.ok(count > 5000, 'ekranın üstünde yeşil düğme yok');
  await shell(`input tap ${Math.round(x / count)} ${Math.round(y / count)}`);
}

/** Android ekranı renksiz mi gösteriyor? Ekran görüntüsü bu ayardan önce alındığı için ayarın kendisine bakılır. */
export async function isGray() {
  const matrix = /colorTransformMatrix=((?:\[+[\d.,-]+\]+)+)/.exec(await shell('dumpsys SurfaceFlinger'));
  assert.ok(matrix, 'ekranın renk ayarı okunamadı');
  const [red, green, blue] = matrix[1].match(/[\d.-]+/g).map(Number).reduce((rows, value, i) => {
    (rows[i >> 2] ??= []).push(value);
    return rows;
  }, []);
  // Üç renk de aynı karışımdan oluşuyorsa ekran gridir.
  return String(red) === String(green) && String(green) === String(blue);
}

/** Başka bir uygulama, örneğin Google'ın Dijital Denge'si, renkleri geri açmış gibi yapar. */
export async function restoreColors() {
  await shell('cmd color_display set-saturation 100');
  await until('renkler geri açılmalı', async () => !await isGray());
}

/** Ekranı kısa süre kapatıp açar. */
export async function blink() {
  await shell('input keyevent SLEEP');
  await sleep(4);
  await shell('input keyevent WAKEUP; wm dismiss-keyguard');
}

/** Android'in "Rahatsız Etme" durumu: bildirimler susuyor mu? Aramalar ve alarmlar bu durumda da duyulur. */
export const isQuiet = async () => (await setting('global', 'zen_mode')) === '1';

/** Bildirim sessizliğini kişinin yapacağı gibi Android'den kapatır. */
export async function endQuiet() {
  if (await sdk() >= 36) {
    // Android 16'da her modun kendi sayfası ve düğmesi vardır.
    const [, id] = /ZenRule\[id=(\w+),[^[]*?name=Bildirim sessizliği,/.exec(await shell('dumpsys notification --zen'));
    await shell(`am start -a android.settings.AUTOMATIC_ZEN_RULE_SETTINGS --es android.provider.extra.AUTOMATIC_ZEN_RULE_ID ${id}`);
    await until('kapatma düğmesi görünmeli', () => tap('Turn off').then(() => true));
  } else {
    await shell('cmd notification set_dnd off');
  }
  await until('bildirimler duyulmalı', async () => !await isQuiet());
}

/** Bir saat önce başlayıp bir saat sonra biten aralık. */
export async function hoursAroundNow() {
  const [hour, minute] = (await shell('date +%H:%M')).trim().split(':').map(Number);
  const now = hour * 60 + minute;
  return { startMinute: (now + 1380) % 1440, endMinute: (now + 60) % 1440 };
}

/** Bir test düştüğünde ne olduğunu anlamak için. */
export async function record(name, target = APP) {
  mkdirSync(OUTPUT, { recursive: true });
  const { stdout } = await run(ADB, ['exec-out', 'screencap', '-p'], { maxBuffer: 64 << 20, encoding: 'buffer' });
  writeFileSync(`${OUTPUT}${name}.png`, stdout);
  const labels = await screen().then((items) => items.map((it) => it.label).join(' | '), (e) => `ekran okunamadı: ${e.message}`);
  const app = await shell(`P=$(pidof ${target}); echo "süreç: $P"; [ -n "$P" ] && logcat -d --pid=$(echo $P | cut -d' ' -f1) | tail -80; dumpsys gfxinfo ${target} | grep -E "Total frames|Pipeline|Janky frames:"`);
  writeFileSync(`${OUTPUT}${name}.txt`, `ekran: ${labels}\n${app}\n` + await shell('dumpsys activity activities | grep -E "Resumed|Hist"; dumpsys notification --noredact | grep -A2 "NotificationRecord("; logcat -d -s DijitalSaglik ActivityTaskManager AndroidRuntime:E | tail -200; logcat -d -t 1500; echo "--- renk ve mod"; logcat -d -s DijitalSaglik ColorDisplayService ZenModeHelper; dumpsys color_display; dumpsys notification | sed -n "/Zen Mode:/,/Condition providers:/p"')
    // Telefonun bildiği kurallar: sunucudan gelmemiş mi, gelip uygulanmamış mı?
    + await shell(`run-as ${target} cat files/durum.json`));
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
