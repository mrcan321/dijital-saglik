// Uygulamayı baştan sona, içinde Telefon, Mesajlar, Haritalar, Ayarlar ve Chrome bulunan bir Android'de sınar.
// Nasıl çalıştırılacağı README.md > Geliştirme bölümünde. Testler sırayla çalışır, her biri öncekinin bıraktığı telefonu kullanır.
import assert from 'node:assert/strict';
import { after, afterEach, before, test } from 'node:test';
import {
  adb, APP, Chrome, front, home, isEnabled, isSuspended, launch, record, screen, script, scrollAndTap, setting, shell, sleep,
  suspendedApps, tap, tapGreen, until, userRestrictions,
} from './telefon.js';
import { Manager } from './yonetici.js';

const DIALER = 'com.google.android.dialer';
const MESSAGES = 'com.google.android.apps.messaging';
const MAPS = 'com.google.android.apps.maps';
const CHROME = 'com.android.chrome';
const NOTHING_LEFT = { totalLimit: { minutes: Array(7).fill(0) } };
const NUMBER = '5551234567';
let manager;

before(async () => {
  // Testler telefonu kilitler, yeniden başlatır ve uygulamayı siler; gerçek telefonda çalışmasın.
  assert.equal((await shell('getprop ro.boot.qemu')).trim(), '1', 'bağlı cihaz emülatör değil');
  manager = await Manager.signIn();
  // Kilit ekranı ve animasyonlar testleri yavaşlatmasın.
  await shell('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; svc power stayon true; locksettings set-disabled true');
});
after(() => manager.close());
afterEach(async (context) => {
  if (context.passed) return;
  await record(context.name.replace(/\W+/g, '-')).catch(() => {});
  // Yarım kalan test sonrakileri de düşürmesin.
  await hangUp();
  if (manager.device) await Promise.allSettled([manager.command({ lock: null }), manager.policy({})]);
});

async function pair() {
  await script('kur');
  await scrollAndTap('Kabul ediyorum, kod oluştur');
  const code = await until('eşleşme kodu görünmeli', async () =>
    (await screen()).map((it) => /^([A-HJ-NP-Z2-9]{4}) ([A-HJ-NP-Z2-9]{4})$/.exec(it.label)).find(Boolean));
  await manager.pair(code[1] + code[2]);
  await until('koruma başlamalı', async () => (await manager.status()).protection === 'active', 60);
}

const callState = async () => Math.max(...[...(await shell('dumpsys telephony.registry')).matchAll(/mCallState=(\d)/g)].map((it) => Number(it[1])));
const IDLE = 0;
const RINGING = 1;
const IN_CALL = 2;

/** Arama yokken bu tuş ekranı kapatır. */
async function hangUp() {
  if ((await callState()) === IDLE) return;
  await shell('input keyevent ENDCALL');
  await until('arama bitmeli', async () => (await callState()) === IDLE);
}

/** Arama yapılabiliyor, gelen arama çalıyor ve açılıyor, SMS geliyor ve gidiyor. */
async function phoneAndSmsWork() {
  await home();
  await shell(`am start -a android.intent.action.DIAL -d tel:${NUMBER}`);
  await until('çevirici açılmalı', async () => (await front()).startsWith(DIALER));

  await shell(`am start -a android.intent.action.CALL -d tel:${NUMBER}`);
  await until('arama başlamalı', async () => (await callState()) === IN_CALL);
  await hangUp();

  await adb('emu', 'gsm', 'call', NUMBER);
  await until('telefon çalmalı', async () => (await callState()) === RINGING);
  await until('cevapla düğmesi görünmeli', async () => {
    await tapGreen();
    return true;
  });
  await until('arama açılmalı', async () => (await callState()) === IN_CALL);
  await hangUp();

  const text = `merhaba${Date.now()}`;
  await adb('emu', 'sms', 'send', NUMBER, text);
  await until('SMS gelmeli', async () => (await shell('content query --uri content://sms/inbox --projection body')).includes(text));
  await home();
  await shell(`am start -a android.intent.action.SENDTO -d sms:${NUMBER} --es sms_body cevap${text}`);
  await until('Mesajlar açılmalı', async () => (await front()).startsWith(MESSAGES));
  await until('gönder düğmesi görünmeli', async () => {
    await tap(/^send\b(?!.*(emoji|gif|photo))/i);
    return true;
  }).catch(async (error) => {
    throw new Error(`${error.message}. Görünenler: ${(await screen()).map((it) => it.label).filter(Boolean).join(' | ')}`);
  });
  await until('SMS gitmeli', async () => (await shell('content query --uri content://sms/sent --projection body')).includes(`cevap${text}`));
}

/** Simgesine dokunulan uygulama öne gelmiyor. */
async function doesNotOpen(name) {
  await home();
  await launch(name);
  await sleep(3);
  assert.doesNotMatch(await front(), new RegExp(`^${name}/`));
}

test('kurulum ve eslesme', async () => {
  await pair();
  assert.deepEqual(await suspendedApps(), []);
});

// GEÇİCİ: yeniden başlatmadan sonra ekranın bazen grileşmemesini yakalamak için.
test('gri ekran tekrari', async () => {
  const gray = async () => {
    const m = /colorTransformMatrix=((?:\[+[\d.,-]+\]+)+)/.exec(await shell('dumpsys SurfaceFlinger'))[1].match(/[\d.-]+/g).map(Number);
    return [0, 1, 2, 3].every((c) => m[c] === m[4 + c] && m[c] === m[8 + c]);
  };
  const results = [];
  const toggle = async (name) => {
    const [hour, minute] = (await shell('date +%H:%M')).trim().split(':').map(Number);
    const now = hour * 60 + minute;
    for (const [on, rules] of [[true, { grayHours: { startMinute: (now + 1380) % 1440, endMinute: (now + 60) % 1440 } }], [false, {}]]) {
      const start = Date.now();
      await manager.policy(rules);
      let ok = await until('gri', async () => await gray() === on, 30).then(() => true, () => false);
      if (!ok) {
        await record(`gri-${name}-${on}`);
        ok = await until('gri', async () => await gray() === on, 60).then(() => 'geç', () => 'hiç');
        await record(`gri-${name}-${on}-sonra`);
      }
      results.push(`${name} ${on}: ${ok} ${Math.round((Date.now() - start) / 100) / 10} sn`);
      if (ok !== true || Date.now() - start > 6000) console.log(results.at(-1), JSON.stringify((await manager.status()).ack));
    }
  };
  for (let i = 1; i <= 9; i += 1) {
    await manager.policy({ web: { adultFilter: true } });
    await sleep(3);
    await manager.policy({});
    const id = await manager.lock();
    await until('kilit', async () => (await manager.status()).ack?.lock === id);
    await until('Chrome', () => isSuspended(CHROME));
    await adb('reboot');
    await sleep(15);
    await adb('wait-for-device');
    await until('açılış', async () => (await shell('getprop sys.boot_completed')).trim() === '1', 180);
    await until('Chrome', () => isSuspended(CHROME), 60);
    await until('kilit ekranı', async () => {
      await shell('input keyevent WAKEUP; wm dismiss-keyguard');
      return (await front()).includes('LockActivity');
    }, 90);
    await doesNotOpen(MAPS);
    await manager.command({ lock: null });
    await until('açılma', async () => !await isSuspended(CHROME), 120);
    for (let k = 1; k <= 14; k += 1) await toggle(`${i}.${k}`);
    console.log(`${i}. tur bitti, en yavaş ${Math.max(...results.map((it) => Number(/ ([\d.]+) sn/.exec(it)[1])))} sn`);
  }
  assert.ok(results.every((it) => /: true /.test(it)), results.join('\n'));
});
