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
  // Kilit ekranı ve animasyonlar testleri yavaşlatmasın, Android'in "tam ekran" ipucu gelen aramanın düğmelerini örtmesin.
  await shell('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; svc power stayon true; locksettings set-disabled true; settings put secure immersive_mode_confirmations confirmed');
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

/** Arama, ekran kapalıysa veya önceki aramanın ekranı henüz kapanmadıysa tam ekran, yoksa üstten inen bildirimle gelir. */
async function receiveCall() {
  await adb('emu', 'gsm', 'call', NUMBER);
  await until('telefon çalmalı', async () => (await callState()) === RINGING);
  await until('arama açılmalı', async () => {
    if ((await callState()) === RINGING) {
      if ((await front()).endsWith('.InCallActivity')) await tap('Answer');
      else await tapGreen();
      await sleep(2);
    }
    return (await callState()) === IN_CALL;
  });
  await hangUp();
}

/** Arama yapılabiliyor, gelen arama ekran açıkken de kapalıyken de çalıyor ve açılıyor, SMS geliyor ve gidiyor. */
async function phoneAndSmsWork() {
  await home();
  await shell(`am start -a android.intent.action.DIAL -d tel:${NUMBER}`);
  await until('çevirici açılmalı', async () => (await front()).startsWith(DIALER));

  await shell(`am start -a android.intent.action.CALL -d tel:${NUMBER}`);
  await until('arama başlamalı', async () => (await callState()) === IN_CALL);
  await hangUp();

  await receiveCall();
  await shell('input keyevent SLEEP');
  await receiveCall();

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

test('standart kullanici uygulamayi kaldiramaz ve durduramaz', async () => {
  assert.match(await shell(`pm uninstall ${APP}`), /DEVICE_POLICY_MANAGER|Failure/);

  await home();
  await shell(`am start -a android.intent.action.DELETE -d package:${APP}`);
  await sleep(3);
  const confirm = (await screen()).find((it) => /^(OK|Uninstall)$/i.test(it.label));
  if (confirm) await shell(`input tap ${confirm.x} ${confirm.y}`);
  await sleep(3);
  assert.match(await shell(`pm path ${APP}`), /^package:/);

  await home();
  const canPress = async (app, name) => {
    await shell(`am start -f 0x10008000 -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:${app}`);
    return until(`${app}: ${name} düğmesi görünmeli`, async () => {
      const nodes = await screen();
      const button = nodes.find((it) => it.label === name);
      return button && { enabled: isEnabled(button, nodes) };
    });
  };
  assert.equal((await canPress(APP, 'Uninstall')).enabled, false, 'kaldırma düğmesi basılabilir durumda');
  assert.equal((await canPress(APP, 'Force stop')).enabled, false, 'durdurma düğmesi basılabilir durumda');
  assert.equal((await canPress(MAPS, 'Disable')).enabled, true, 'başka uygulamanın düğmesi basılabilir olmalı');

  const restrictions = await userRestrictions();
  for (const name of ['no_safe_boot', 'no_factory_reset', 'no_config_date_time', 'no_add_user']) assert.ok(restrictions.has(name), `${name} yok`);
  assert.ok(!restrictions.has('no_debugging_features'), 'ADB kapanmamalı');
});

test('toplam sure dolunca arama, SMS ve harita acik kalir', async () => {
  await manager.policy(NOTHING_LEFT);
  await until('Chrome kilitlenmeli', () => isSuspended(CHROME));
  for (const name of [DIALER, MESSAGES, MAPS, 'com.android.settings']) assert.equal(await isSuspended(name), false, name);
  await doesNotOpen(CHROME);
  await phoneAndSmsWork();
});

test('anlik kilitte yalnizca arama ve SMS acik kalir', async () => {
  await manager.policy({});
  await until('kilitler açılmalı', async () => (await suspendedApps()).length === 0);
  const id = await manager.lock('Yemek hazır');
  await until('kilit telefona ulaşmalı', async () => (await manager.status()).ack?.lock === id);
  await until('kilit ekranı gelmeli', async () => (await front()).includes('LockActivity'));
  assert.ok((await screen()).some((it) => it.label.includes('Yemek hazır')), 'not görünmeli');
  assert.ok(!(await shell('dumpsys notification --noredact')).includes('telefonunu kilitliyor'), 'geri sayım bildirimi kalmamalı');
  for (const name of [CHROME, MAPS]) assert.equal(await isSuspended(name), true, name);
  await doesNotOpen(MAPS);
  await phoneAndSmsWork();

  await manager.command({ lock: null });
  await until('kilit açılınca uygulamalar açılmalı', async () => (await suspendedApps()).length === 0);
});

test('Chrome site kurallarina uyar', async () => {
  const BLOCKED = 'net::ERR_BLOCKED_BY_ADMINISTRATOR';
  const chrome = await Chrome.open();
  try {
    assert.match(await chrome.go('https://example.com/'), /^https:\/\/example\.com\//);

    await manager.policy({ web: { siteMode: 'BLOCK_LISTED', blockedSites: ['example.com'], safeSearch: true } });
    await until('engellenen site açılmamalı', async () => (await chrome.go('https://example.com/')) === BLOCKED);
    assert.equal(await chrome.go('https://www.example.com/sayfa'), BLOCKED);
    assert.match(await chrome.go('https://example.org/'), /^https:\/\/example\.org\//);
    assert.match(await chrome.go('https://www.google.com/search?q=kedi'), /safe=active/);

    await manager.policy({ web: { siteMode: 'ONLY_LISTED', allowedSites: ['example.org'] } });
    await until('listede olmayan site açılmamalı', async () => (await chrome.go('https://www.iana.org/')) === BLOCKED);
    assert.match(await chrome.go('https://example.org/'), /^https:\/\/example\.org\//);

    await manager.policy({});
    await until('kural kalkınca site açılmalı', async () => (await chrome.go('https://example.com/')).startsWith('https://example.com/'));
  } finally {
    chrome.close();
  }
});

test('yetiskin filtresi sunucuya baglanir ve siteleri acmaz', async () => {
  // Cloudflare'in filtreyi denemek için ayırdığı adres.
  const ADULT = 'nudity.testcategory.com';
  const find = async (name) => (await shell(`ping -c 1 -W 1 ${name}`)).split('\n')[0];
  // Filtre kapalı sitelere 0.0.0.0 der, ping bunu kendi adresi olarak gösterir.
  const CLOSED = /\((0\.0\.0\.0|127\.0\.0\.1|::)\)/;
  assert.doesNotMatch(await until('adres filtresizken bulunmalı', async () => /^PING/.test(await find(ADULT)) && find(ADULT)), CLOSED);

  await manager.policy({ web: { adultFilter: true } });
  await until('filtre çalışmalı', async () => (await manager.status()).ack?.filterWorks === true, 90);
  assert.equal(await setting('global', 'private_dns_specifier'), 'family.cloudflare-dns.com');
  let seen;
  await until('yetişkin sitesi bulunamamalı', async () => CLOSED.test(seen = await find(ADULT))).catch((error) => { throw new Error(`${error.message}: ${seen}`); });
  assert.match(await find('example.org'), /^PING/);
  assert.doesNotMatch(await find('example.org'), CLOSED);
  assert.ok((await userRestrictions()).has('disallow_config_private_dns'), 'kişi DNS ayarını değiştirememeli');
  const chrome = await Chrome.open();
  try {
    assert.match(await chrome.go(`https://${ADULT}/`), /^net::ERR/);
    assert.match(await chrome.go('https://example.org/'), /^https:\/\/example\.org\//);
  } finally {
    chrome.close();
  }

  await manager.policy({});
  await until('filtre kalkmalı', async () => (await setting('global', 'private_dns_mode')) !== 'hostname');
  await until('adres yeniden bulunmalı', async () => /^PING/.test(seen = await find(ADULT)) && !CLOSED.test(seen));
});

test('anlik kilit telefon yeniden baslayinca surer', async () => {
  const id = await manager.lock();
  await until('kilit telefona ulaşmalı', async () => (await manager.status()).ack?.lock === id);
  await until('Chrome kilitlenmeli', () => isSuspended(CHROME));
  await adb('reboot');
  await sleep(15);
  await adb('wait-for-device');
  await until('telefon açılmalı', async () => (await shell('getprop sys.boot_completed')).trim() === '1', 180);
  await until('Chrome yeniden kilitlenmeli', () => isSuspended(CHROME), 60);
  await until('kilit ekranı gelmeli', async () => {
    await shell('input keyevent WAKEUP; wm dismiss-keyguard');
    return (await front()).includes('LockActivity');
  }, 90);
  await doesNotOpen(MAPS);

  // Yeni açılan telefonun internete ve sunucuya bağlanması sürebilir; sonraki testler bunu beklememeli.
  await manager.command({ lock: null });
  await until('telefon sunucuya yeniden bağlanıp kilidi açmalı', async () => !await isSuspended(CHROME), 120);
});

test('renksiz ekran saatinde Android ekrani grilestirir, saat bitince renkleri geri getirir', async () => {
  const isGray = async () => {
    const matrix = /colorTransformMatrix=((?:\[+[\d.,-]+\]+)+)/.exec(await shell('dumpsys SurfaceFlinger'));
    assert.ok(matrix, 'ekranın renk ayarı okunamadı');
    const [red, green, blue] = matrix[1].match(/[\d.-]+/g).map(Number).reduce((rows, value, i) => {
      (rows[i >> 2] ??= []).push(value);
      return rows;
    }, []);
    // Üç renk de aynı karışımdan oluşuyorsa ekran gridir.
    return String(red) === String(green) && String(green) === String(blue);
  };
  assert.equal(await isGray(), false);

  const [hour, minute] = (await shell('date +%H:%M')).trim().split(':').map(Number);
  const now = hour * 60 + minute;
  await manager.policy({ grayHours: { startMinute: (now + 1380) % 1440, endMinute: (now + 60) % 1440 } });
  // Google'ın Dijital Denge'si telefon açılırken renkleri bizden sonra geri açabilir; bekleme payı bunun için.
  await until('ekran grileşmeli', isGray, 150);

  const restoreColors = async () => {
    await shell('cmd color_display set-saturation 100');
    await until('renkler geri açılmalı', async () => !await isGray());
  };
  // Uygulama bunu telefon açıldıktan iki dakika sonra kendiliğinden düzeltir. Yavaş emülatörde o an geçmiş olur.
  if (Number((await shell('cat /proc/uptime')).split(' ')[0]) < 100) {
    await restoreColors();
    await until('ekran kendiliğinden yeniden grileşmeli', isGray, 150);
  }
  // Daha sonra olursa ekran bir kez kapanınca düzelir.
  await restoreColors();
  await shell('input keyevent SLEEP');
  await sleep(4);
  await shell('input keyevent WAKEUP; wm dismiss-keyguard');
  await until('ekran yeniden grileşmeli', isGray);

  await manager.policy({});
  await until('renkler dönmeli', async () => !await isGray());
});

test('normal ADB cikisi kilitliyken her seyi acar ve yoneticiye haber verir', async () => {
  await manager.lock();
  await until('Chrome kilitlenmeli', () => isSuspended(CHROME));
  assert.match(await script('cikis'), /yoneticiye bildirildi/);
  assert.deepEqual(await suspendedApps(), []);
  assert.match(await shell('dpm list-owners'), /no owners/);
  assert.ok(!(await userRestrictions()).has('no_factory_reset'));
  await until('yöneticiye haber gitmeli', async () => (await manager.events()).includes('ADB_RELEASE'));
  await home();
  await launch(MAPS);
  await until('uygulama açılmalı', async () => (await front()).startsWith(MAPS));
});

test('acil ADB cikisi kilitliyken her seyi acar ve yoneticiye haber verir', async () => {
  await pair();
  await manager.lock();
  await until('Chrome kilitlenmeli', () => isSuspended(CHROME));
  await script('acil-cikis');
  assert.deepEqual(await suspendedApps(), []);
  assert.match(await shell('dpm list-owners'), /no owners/);
  await until('yöneticiye haber gitmeli', async () => (await manager.events()).includes('PROTECTION_LOST'), 60);
  // Yetki kalktıktan sonra uygulama sıradan bir uygulama gibi kaldırılabilir.
  assert.match(await shell(`pm uninstall ${APP}`), /Success/);
});
