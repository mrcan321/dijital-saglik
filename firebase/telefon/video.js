// Google Play'in beyan formları için istediği üç videoyu çeker. Çocuğun ve ebeveynin telefonu iki ayrı emülatördür,
// uygulama gerçekten çalışır; hiçbir ekran çizim değildir. Açıklamalar, Google'ın inceleyenleri için İngilizcedir.
//   npm run video                      çeker ve birleştirir. Önce: araclar/emulator.sh 36 ve araclar/emulator.sh 36 5556
//   node telefon/video.js birlestir    önceki çekimi yeniden birleştirir
// Çıktı: firebase/telefon-ciktisi/video/
import assert from 'node:assert/strict';
import { execFile, spawn } from 'node:child_process';
import { mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { promisify } from 'node:util';
import { adb, front, handlerOf, home, launch, record, screen, shell, sleep, until } from './telefon.js';

const run = promisify(execFile);
const ADB = process.env.ANDROID_HOME ? `${process.env.ANDROID_HOME}/platform-tools/adb` : 'adb';
const APP = 'io.github.mrcan321.dijitalsaglik.ebeveyn';
const APK = process.env.PLAY_APK ?? new URL('../../app/build/outputs/apk/play/debug/app-play-debug.apk', import.meta.url).pathname;
const OUTPUT = new URL('../telefon-ciktisi/video/', import.meta.url).pathname;
const CHROME = 'com.android.chrome';
const MAPS = 'com.google.android.apps.maps';

const CHILD = { name: 'child', serial: 'emulator-5554' };
const PARENT = { name: 'parent', serial: 'emulator-5556' };
/** Bundan sonraki komutlar bu telefona gider. */
const on = (phone) => { process.env.ANDROID_SERIAL = phone.serial; };

// --- Çekim ---

let scene;
const time = () => (Date.now() - scene.startedAt) / 1000;

/** Videonun yanında, bir sonrakine kadar duran açıklama. */
const say = (text) => scene.captions.push({ at: time(), text });

/** [work] sürerken geçen süre videodan çıkarılır. */
async function offCamera(work) {
  if (!scene) return work();
  const from = time();
  const result = await work();
  scene.cuts.push([from, time()]);
  return result;
}

const matches = (label, match) => (match instanceof RegExp ? match.test(label) : label === match);

/** Yazıyı arar, gerekirse aşağı kaydırır. */
async function find(match) {
  for (let i = 0; i < 8; i += 1) {
    const found = await offCamera(async () => {
      for (let k = 0; k < 6; k += 1) {
        const node = (await screen()).find((it) => matches(it.label, match));
        if (node) return node;
        await sleep(0.5);
      }
      return undefined;
    });
    if (found) return found;
    await shell('input swipe 540 1700 540 1000 500');
    await sleep(0.7);
  }
  const labels = (await screen()).map((it) => it.label).filter(Boolean).join(' | ');
  return assert.fail(`ekranda bulunamadı: ${match}. Görünenler: ${labels}`);
}

/** Düğmeye dokunur; dokunulan yer videoda işaretlenir. */
async function touch(phone, match, { before = 0.7, after = 1 } = {}) {
  on(phone);
  const node = await find(match);
  console.log(`${phone.name}: ${node.label.slice(0, 60)}`);
  await sleep(scene ? before : 0);
  scene?.taps.push({ phone: phone.name, at: time(), x: node.x, y: node.y });
  await shell(`input tap ${node.x} ${node.y}`);
  await sleep(after);
}

async function write(phone, label, text) {
  await touch(phone, label);
  await shell(`input keyevent KEYCODE_MOVE_END; input keyevent ${Array(40).fill('KEYCODE_DEL').join(' ')}; input text '${text}'`);
  await sleep(1);
}

async function film(name, phones, work) {
  scene = { name, startedAt: Date.now(), phones: {}, captions: [], cuts: [], taps: [] };
  const recorders = [];
  for (const phone of phones) {
    on(phone);
    await shell(`rm -f /sdcard/${name}.mp4`);
    const recorder = spawn(ADB, ['shell', 'screenrecord', '--size', '720x1600', '--bit-rate', '4000000', '--time-limit', '180', `/sdcard/${name}.mp4`], { stdio: 'inherit' });
    recorders.push({ phone, done: new Promise((end) => recorder.once('exit', end)) });
    await until('çekim başlamalı', async () => (await shell(`stat -c %s /sdcard/${name}.mp4`)).trim().match(/^\d+$/));
    scene.phones[phone.name] = { startedAt: time() };
  }
  // Hiç kıpırdamayan ekran kayda girmiyor; bildirim perdesi açılıp kapanınca ilk kare yazılır.
  for (const phone of phones) {
    on(phone);
    await shell('cmd statusbar expand-notifications; sleep 1; cmd statusbar collapse');
  }
  await sleep(2);
  scene.cuts.push([0, time()]);
  await work();
  scene.endedAt = time();
  for (const { phone, done } of recorders) {
    on(phone);
    // Kodlayıcı geriden gelir; hemen durdurulursa son saniyeler kaybolur. Dosya büyümeyi bırakınca hepsi yazılmıştır.
    let size = '';
    await until('kayıt yazılmalı', async () => {
      await sleep(4);
      const last = size;
      size = await shell(`stat -c %s /sdcard/${name}.mp4`);
      return size === last;
    }, 60);
    await shell('pkill -INT screenrecord');
    await done;
    await adb('pull', `/sdcard/${name}.mp4`, `${OUTPUT}${name}-${phone.name}.mp4`);
  }
  writeFileSync(`${OUTPUT}${name}.json`, JSON.stringify(scene, null, 1));
  scene = undefined;
}

// --- Senaryo ---

async function prepare(phone) {
  on(phone);
  assert.equal((await shell('getprop ro.boot.qemu')).trim(), '1', 'bağlı cihaz emülatör değil');
  await shell('settings put global window_animation_scale 1; svc power stayon true; locksettings set-disabled true; cmd uimode night no');
  await shell(`pm uninstall ${APP}`);
  await adb('install', APK);
  await shell(`pm grant ${APP} android.permission.POST_NOTIFICATIONS; cmd deviceidle whitelist +${APP}`);
  // Klavye düğmelerin üstünü örtmesin; yazı ADB'den gelir.
  await shell('pm disable-user --user 0 com.google.android.inputmethod.latin');
  // Chrome'un ilk açılış soruları olmasın.
  await shell('echo "chrome --disable-fre --no-first-run --no-default-browser-check" > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome');
}

async function accessibility() {
  on(CHILD);
  await launch(APP);
  await touch(CHILD, 'Çocuk');
  await home();
  await film('1a', [CHILD], async () => {
    say('The app is set up on the child\'s phone.');
    await sleep(1);
    await launch(APP);
    await sleep(3);
    await touch(CHILD, 'İzni aç');
    say('Prominent disclosure, shown before the permission is requested. In English:\n\n"What is this permission for?\n\nDijital Sağlık uses Android\'s accessibility service only for this: to show the lock screen instead of an app whose time is up or that the parent has closed.\n\n• It sees which app is opened.\n• It cannot read the text on the screen, what you type or your passwords.\n• What it sees through this permission does not leave the phone."');
    await sleep(11);
    say('The user agrees by tapping "Kabul ediyorum" (I agree).');
    await touch(CHILD, 'Kabul ediyorum', { before: 2 });
    say('The user turns the service on in Android settings.');
    await sleep(1);
    await touch(CHILD, /^Dijital Sağlık/);
    await touch(CHILD, /^Use Dijital Sağlık/);
    await touch(CHILD, 'Allow', { before: 2 });
    say('The app comes back by itself and the setup continues.');
    await sleep(3);
  });

  // Eşleşme çekilmez: kullanım erişimi, kod ve ebeveynin telefonu.
  on(CHILD);
  await shell(`appops set ${APP} GET_USAGE_STATS allow`);
  await write(CHILD, 'Yöneticinin göreceği ad', 'Elif');
  await touch(CHILD, 'Kabul ediyorum, kod oluştur');
  const code = await until('eşleşme kodu görünmeli', async () =>
    (await screen()).map((it) => /^([A-HJ-NP-Z2-9]{4}) ([A-HJ-NP-Z2-9]{4})$/.exec(it.label)).find(Boolean));
  on(PARENT);
  await launch(APP);
  await touch(PARENT, 'Ebeveyn');
  await write(PARENT, 'Doğum yılı', '1985');
  await touch(PARENT, 'Devam');
  await touch(PARENT, 'Ebeveyni veya velisiyim');
  await touch(PARENT, 'Telefon ekle');
  await write(PARENT, 'Kod', code[1] + code[2]);
  await write(PARENT, 'Karşı tarafta görünecek adın', 'Anne');
  await touch(PARENT, 'Eşleş', { after: 4 });
  await touch(PARENT, 'Elif', { after: 3 });
  await find('Uygulama veya grup seç');

  on(CHILD);
  const dialer = await handlerOf('android.intent.action.DIAL -d tel:123');
  // İlk açılışı uzun sürüyor, çekimden önce bir kez açılır.
  await launch(dialer);
  await sleep(10);
  await home();
  await film('1b', [CHILD, PARENT], async () => {
    say('The two phones are paired. The parent closes one app, Chrome, on the child\'s phone.');
    await sleep(2);
    await touch(PARENT, 'Uygulama veya grup seç');
    await touch(PARENT, 'Chrome');
    await touch(PARENT, 'Kapat', { after: 3 });
    say('The child opens Chrome.\n\nThe accessibility service detects that a closed app has come to the front, and the app\'s own lock screen is shown in its place.');
    on(CHILD);
    await launch(CHROME);
    await offCamera(() => until('kilit ekranı gelmeli', async () => (await front()).includes('.ui.LockActivity')));
    await sleep(6);
    say('Other apps, such as Phone, open normally.');
    await home();
    await sleep(1.5);
    await launch(dialer);
    await sleep(4);
  });
  await touch(PARENT, 'Aç', { after: 3 });
}

const move = async (lng, lat) => {
  on(CHILD);
  const answer = await adb('emu', 'geo', 'fix', `${lng}`, `${lat}`);
  assert.match(answer, /OK/, `konum verilemedi: ${answer}`);
};

async function whereabouts() {
  on(CHILD);
  const places = [...(await shell('dumpsys location')).matchAll(/last location=Location\[(\w+) (\S+)/g)].map((it) => `${it[1]} ${it[2]}`);
  console.log(`telefondaki konum: ${places.join(' | ')}`);
  return places;
}

async function location() {
  on(CHILD);
  await shell('cmd location set-location-enabled true');
  // Emülatör verilen yere geç geçiyor. O arada uygulama başka ülkeyi görürse rota okyanusu aşar;
  // o yüzden konumu önce Haritalar sorar.
  await shell(`pm grant ${MAPS} android.permission.ACCESS_FINE_LOCATION; pm grant ${MAPS} android.permission.ACCESS_COARSE_LOCATION`);
  await launch(MAPS);
  await until('konum yerine oturmalı', async () => {
    await move(32.8543, 39.9208);
    await sleep(3);
    const places = await whereabouts();
    return places.length > 0 && places.every((it) => it.includes(' 39.92'));
  }, 180);
  await shell(`am force-stop ${MAPS}`);
  await home();
  await launch(APP);
  await touch(PARENT, 'Konum', { after: 2 });
  await find('Konumu aç');
  await film('2a', [CHILD, PARENT], async () => {
    say('Location is off by default.\nThe parent turns it on for the child\'s phone.');
    await touch(PARENT, 'Konumu aç', { before: 1.5, after: 2 });
    on(CHILD);
    await find('Konum izni gerekli');
    say('Prominent disclosure on the child\'s phone, before the permission is requested. In English:\n\n"Dijital Sağlık collects location data even when the app is closed or not in use. This lets your parent see your last location and your 7-day route, set rules for places such as school, and find you in an emergency.\n\nYour location is not shared with anyone else."');
    await sleep(7);
    await touch(CHILD, 'Kabul ediyorum');
    say('The permission is given in two steps:\nfirst "While using the app",\nthen "Allow all the time".');
    await touch(CHILD, /^while using the app$/i, { after: 1.5 });
    await touch(CHILD, /^allow all the time$/i, { after: 1.5 });
  });
  on(CHILD);
  await shell('input keyevent BACK');

  on(CHILD);
  await home();
  on(PARENT);
  await until('konum yöneticiye ulaşmalı', async () =>
    (await screen()).some((it) => /yaklaşık \d+ m/.test(it.label) && !it.label.startsWith('Harita')), 120);
  await whereabouts();
  // Harita parçaları insin.
  await sleep(8);
  await film('2b', [CHILD, PARENT], async () => {
    say('The app is closed on the child\'s phone.\n\nThe parent still sees the last location on the map. Place alerts, rules for places and the SOS button need the same background access.');
    await sleep(4);
    say('The parent asks for the current location. The child\'s phone answers in the background.');
    await move(32.8610, 39.9180);
    await touch(PARENT, 'Şimdi sor', { after: 0 });
    await sleep(6);
  });
}

async function foreground() {
  on(PARENT);
  await shell('input keyevent BACK');
  await sleep(2);
  await shell('input swipe 540 900 540 2000 300; input swipe 540 900 540 2000 300');
  await find('Hemen kilitle');
  on(CHILD);
  await home();
  await launch(CHROME);
  await sleep(4);
  // Chrome'un kendi sorusu ekranı örtmesin.
  if ((await screen()).some((it) => it.label === 'No thanks')) await touch(CHILD, 'No thanks');
  await film('3', [CHILD, PARENT], async () => {
    say('The child is using the phone.\n\nA foreground service keeps the connection to the parent\'s phone and applies the rules on time.');
    await sleep(4);
    say('The parent taps "Hemen kilitle" (Lock now). The command must reach the phone immediately.');
    await touch(PARENT, 'Hemen kilitle', { after: 0 });
    on(CHILD);
    // Kilidin gelişi kesilmeden görünür.
    await until('kilit ekranı gelmeli', async () => (await front()).includes('.ui.LockActivity'));
    await sleep(4);
    say('The user always sees the ongoing notification of the service.');
    await shell('cmd statusbar expand-notifications');
    await sleep(5);
    await shell('cmd statusbar collapse');
    await sleep(1);
    say('The parent unlocks the phone.');
    await touch(PARENT, 'Kilidi aç', { after: 0 });
    on(CHILD);
    await until('kilit kalkmalı', async () => !(await front()).includes('.ui.LockActivity'));
    await sleep(4);
  });
}

// --- Birleştirme ---

const VIDEOS = [
  { file: 'erisilebilirlik.mp4', title: 'Accessibility service', scenes: ['1a', '1b'] },
  { file: 'arka-planda-konum.mp4', title: 'Location in the background', scenes: ['2a', '2b'] },
  { file: 'on-plan-hizmeti.mp4', title: 'Foreground service (special use)', scenes: ['3'] },
];
const FPS = 30;
const HEIGHT = 960;
const PLACES = { child: { x: 890, label: 'Child\'s phone' }, parent: { x: 1410, label: 'Parent\'s phone' } };
const FONT = '/usr/share/fonts/truetype/dejavu/DejaVuSans';

const wrap = (text, width) => text.split('\n').map((line) => line.split(' ').reduce((lines, word) => {
  if (lines.length > 0 && `${lines.at(-1)} ${word}`.length <= width) lines[lines.length - 1] += ` ${word}`;
  else lines.push(word);
  return lines;
}, []).join('\n')).join('\n').split('\n');

async function join({ title, file, scenes }) {
  const parts = [];
  for (const name of scenes) {
    const shot = JSON.parse(readFileSync(`${OUTPUT}${name}.json`, 'utf8'));
    /** Çıkarılan bölümlerden sonra videodaki an. */
    const at = (t) => t - shot.cuts.reduce((sum, [from, to]) => sum + Math.max(0, Math.min(t, to) - from), 0);
    const total = at(shot.endedAt);
    const keep = `not(${shot.cuts.map(([from, to]) => `between(t,${from.toFixed(3)},${to.toFixed(3)})`).join('+')})`;
    const names = Object.keys(shot.phones);
    const filters = [`color=c=0xF4F1FA:s=1920x1080:r=${FPS}:d=${total.toFixed(3)}[k0]`];
    names.forEach((phone, i) => {
      const { startedAt } = shot.phones[phone];
      filters.push(`[${i}:v]fps=${FPS},tpad=start_mode=clone:start_duration=${startedAt.toFixed(3)}:stop_mode=clone:stop_duration=600,` +
        `trim=0:${shot.endedAt.toFixed(3)},select='${keep}',setpts=N/${FPS}/TB,scale=-2:${HEIGHT}[p${i}]`);
      filters.push(`[k${i}][p${i}]overlay=${PLACES[phone].x}:85:shortest=0[k${i + 1}]`);
    });
    const texts = [];
    const write = (id, text, options) => {
      const path = `${OUTPUT}${name}-${id}.txt`;
      writeFileSync(path, text);
      texts.push(`drawtext=textfile=${path}:expansion=none:${options}`);
    };
    write('baslik', title, `fontfile=${FONT}-Bold.ttf:fontsize=40:fontcolor=0x2B2140:x=70:y=85`);
    write('altbaslik', 'Dijital Sağlık: Ebeveyn (parental control)', `fontfile=${FONT}.ttf:fontsize=26:fontcolor=0x5D5470:x=70:y=145`);
    for (const phone of names) {
      write(phone, PLACES[phone].label, `fontfile=${FONT}-Bold.ttf:fontsize=28:fontcolor=0x2B2140:x=${PLACES[phone].x}:y=35`);
    }
    shot.captions.forEach(({ at: from, text }, i) => {
      const until = shot.captions[i + 1]?.at ?? shot.endedAt + 1;
      // Her satır ayrı yazılır: bazı ffmpeg sürümleri satır sonunu kutucuk olarak çizer.
      wrap(text, 44).forEach((line, k) => {
        if (line) {
          write(`yazi${i}-${k}`, line, `fontfile=${FONT}.ttf:fontsize=30:fontcolor=0x2B2140:x=70:y=${250 + k * 46}-ascent+30:` +
            `enable='gte(t,${at(from).toFixed(3)})*lt(t,${at(until).toFixed(3)})'`);
        }
      });
    });
    shot.taps.forEach(({ phone, at: when, x, y }, i) => {
      const scale = HEIGHT / 2400;
      const from = at(when);
      write(`dokunus${i}`, '●', `fontfile=${FONT}.ttf:fontsize=80:fontcolor=0x6A3DE8@0.55:x=${Math.round(PLACES[phone].x + x * scale)}-tw/2:` +
        `y=${Math.round(85 + y * scale)}-th/2:enable='between(t,${(from - 0.35).toFixed(3)},${(from + 0.25).toFixed(3)})'`);
    });
    filters.push(`[k${names.length}]${texts.join(',')},format=yuv420p[son]`);
    const part = `${OUTPUT}${name}.mp4`;
    writeFileSync(`${OUTPUT}${name}.filtre`, filters.join(';\n'));
    await run('ffmpeg', ['-y', '-loglevel', 'error', ...names.flatMap((phone) => ['-i', `${OUTPUT}${name}-${phone}.mp4`]),
      '-filter_complex_script', `${OUTPUT}${name}.filtre`, '-map', '[son]', '-t', total.toFixed(3), '-c:v', 'libx264', '-crf', '20', part]);
    parts.push(part);
    console.log(`${name}: ${total.toFixed(1)} sn`);
  }
  writeFileSync(`${OUTPUT}parcalar.txt`, parts.map((it) => `file '${it}'`).join('\n'));
  await run('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'concat', '-safe', '0', '-i', `${OUTPUT}parcalar.txt`, '-c', 'copy', '-movflags', '+faststart', `${OUTPUT}${file}`]);
}

if (process.argv[2] !== 'birlestir') {
  rmSync(OUTPUT, { recursive: true, force: true });
  mkdirSync(OUTPUT, { recursive: true });
  try {
    for (const phone of [CHILD, PARENT]) await prepare(phone);
    await accessibility();
    await location();
    await foreground();
  } catch (error) {
    scene = undefined;
    for (const phone of [CHILD, PARENT]) {
      on(phone);
      await record(`video/hata-${phone.name}`, APP).catch(() => {});
    }
    throw error;
  }
}
for (const video of VIDEOS) await join(video);
