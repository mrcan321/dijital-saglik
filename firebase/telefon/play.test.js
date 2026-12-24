// Play sürümünü baştan sona sınar: rol seçimi, izinler, eşleşme ve erişilebilirlikle kilit. Yönetim yetkisi (Device Owner) yoktur.
// Nasıl çalıştırılacağı README.md > Geliştirme bölümünde. Testler sırayla çalışır, her biri öncekinin bıraktığı telefonu kullanır.
//
// Ekran dökümü alınırken Android erişilebilirlik hizmetlerini kısa süre durdurur; o yüzden kilit, öndeki etkinliğe bakılarak sınanır.
import assert from 'node:assert/strict';
import { after, afterEach, before, test } from 'node:test';
import {
  adb, blink, emptyApp, endQuiet, front, handlerOf, home, hoursAroundNow, isGray, isQuiet, launch, record, restoreColors, screen, scrollAndTap, scrollTo,
  sdk, setting, shell, sleep, suspendedApps, tap, until,
} from './telefon.js';
import { Child, Manager } from './yonetici.js';

const APP = 'io.github.mrcan321.dijitalsaglik.ebeveyn';
const SERVICE = `${APP}/io.github.mrcan321.dijitalsaglik.device.LockService`;
const APK = process.env.PLAY_APK ?? new URL('../../app/build/outputs/apk/play/debug/app-play-debug.apk', import.meta.url).pathname;
/** Sonradan yüklenen uygulama. */
const NEW_APP = 'com.ornek.yeni';
/** Açma hakkı sayılan uygulama; önceki testlerde hiç açılmamış olmalı. */
const GAME = 'com.ornek.oyun';
/** Süre kazanılan ve süre verilen uygulama; verilen süre gün boyu kaldığı için başka testte kullanılmaz. */
const PUZZLE = 'com.ornek.bulmaca';
const MAPS = 'com.google.android.apps.maps';
const CHROME = 'com.android.chrome';
const SETTINGS = 'com.android.settings';
let manager;
// Android sürümüne göre değişir, telefona sorulur.
let dialer;
let messages;

before(async () => {
  assert.equal((await shell('getprop ro.boot.qemu')).trim(), '1', 'bağlı cihaz emülatör değil');
  manager = await Manager.signIn();
  await shell('settings put global auto_time 1; settings put global auto_time_zone 1');
  await shell('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; svc power stayon true; locksettings set-disabled true');
  await shell(`pm uninstall ${APP}; pm uninstall ${NEW_APP}; pm uninstall ${GAME}; pm uninstall ${PUZZLE}`);
  dialer = await handlerOf('android.intent.action.DIAL -d tel:123');
  messages = await handlerOf('android.intent.action.SENDTO -d smsto:123');
});
after(() => manager.close());
afterEach(async (context) => {
  if (context.passed) return;
  await record(`play-${context.name.replace(/\W+/g, '-')}`, APP).catch(() => {});
  if (manager.device) await Promise.allSettled([manager.command({ lock: null, blocks: '[]' }), manager.policy({})]);
});

/** Yazıyı alana yazar. Yavaş telefonda ilk harf, alan daha odaklanmadan gidip kaybolabilir; o zaman silip yeniden yazar. */
const type = async (field, text) => {
  await tap(field);
  await until(`"${text}" yazılmalı`, async () => {
    await shell(`input text ${text}`);
    if ((await screen()).some((it) => it.label === text)) return true;
    await shell(`input keyevent MOVE_END; input keyevent ${Array(2 * text.length).fill('DEL').join(' ')}`);
    return false;
  });
};
/** Açılan izin sorusuna hayır der. */
const refuse = () => until('izin sorusu çıkmalı', () => tap(/^(Don.t allow|Deny)$/).then(() => true));
const lockShown = async () => (await front()).includes('.ui.LockActivity');
const allowLock = (on) => shell(on
  ? `settings put secure enabled_accessibility_services ${SERVICE}; settings put secure accessibility_enabled 1`
  : 'settings delete secure enabled_accessibility_services');
const lockAllowed = async () => (await shell('dumpsys accessibility')).includes(`Bound services:{Service[label=Dijital`);

async function opens(name) {
  await home();
  await launch(name);
  await until(`${name} açılmalı`, async () => (await front()).startsWith(`${name}/`));
  await sleep(2);
  assert.ok((await front()).startsWith(`${name}/`), `${name} açık kalmalı`);
}

async function isCovered(name) {
  await home();
  await launch(name);
  await until(`${name} yerine kilit ekranı gelmeli`, lockShown);
}

/** Kural telefona ulaşıp uygulanana kadar bekler. */
const applied = (name, covered) => until(`${name} ${covered ? 'kapanmalı' : 'açılmalı'}`, async () => {
  await home();
  await launch(name);
  await sleep(2);
  return (await lockShown()) === covered;
}, 45);

async function pair() {
  await scrollAndTap('Kabul ediyorum, kod oluştur');
  const code = await until('eşleşme kodu görünmeli', async () =>
    (await screen()).map((it) => /^([A-HJ-NP-Z2-9]{4}) ([A-HJ-NP-Z2-9]{4})$/.exec(it.label)).find(Boolean));
  await manager.pair(code[1] + code[2]);
  await until('koruma başlamalı', async () => (await manager.status()).protection === 'active', 60);
}

const sees = (label) => until(`ekranda "${label}" olmalı`, async () =>
  (await screen()).some((it) => (label instanceof RegExp ? label.test(it.label) : it.label === label)));

test('rol secilir, izinler acilir ve telefon eslesir', async () => {
  await adb('install', '-r', APK);
  await launch(APP);
  await until('rol sorulmalı', async () => (await screen()).some((it) => it.label === 'Bu telefonu kim kullanıyor?'));
  await tap('Çocuk');
  // İzin istenmeden önce ne için kullanılacağı yazar ve onay alınır.
  await until('kilitleme izni istenmeli', () => tap('İzni aç').then(() => true));
  await until('açıklama çıkmalı', async () => (await screen()).some((it) => it.label === 'Bu izin ne işe yarar?'));
  await tap('Kabul ediyorum');
  await until('erişilebilirlik ayarları açılmalı', async () => (await front()).startsWith(SETTINGS));
  await until('uygulama listede olmalı', async () => (await screen()).some((it) => it.label.startsWith('Dijital Sağlık')));

  await allowLock(true);
  await until('uygulama kendiliğinden geri gelmeli', async () => (await front()).startsWith(`${APP}/`));
  await until('kullanım erişimi istenmeli', async () => (await screen()).some((it) => it.label === 'Kullanım erişimi gerekli'));
  // Ekran, verilen izni uygulamadan çıkıp girmeden görmeli.
  await shell(`appops set ${APP} GET_USAGE_STATS allow`);
  await sees('Yöneticinle eşleş');
  await pair();
  if (await sdk() >= 33) {
    // Android iki retten sonra izni bir daha sormaz; düğme o zaman ayarı açmalı.
    await until('bildirim izni istenmeli', () => tap('Bildirimlere izin ver').then(() => true));
    await refuse();
    await until('izin yeniden istenmeli', () => tap('Bildirimlere izin ver').then(() => true));
    await refuse();
    await until('bildirim ayarı açılmalı', async () => (await front()).startsWith(SETTINGS));
    await shell(`pm grant ${APP} android.permission.POST_NOTIFICATIONS`);
    await home();
  }
  await until('kilitleme izni açık görünmeli', async () => (await manager.status()).ack?.lockWorks !== false);
});

test('App Check kaydi yokken de uygulama calisir', async () => {
  // Test projesi App Check'e kayıtlı değildir, yani kanıt hiç alınamaz. Bunu kayda Auth yazar; Firestore sessizce sürer.
  assert.match(await shell('logcat -d -s LocalRequestInterceptor:W'), /Error getting App Check token; using placeholder token/);
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await applied(CHROME, true);
  await manager.policy({});
  await applied(CHROME, false);
});

test('suresi dolan uygulamanin yerine kilit ekrani gelir, arama ve SMS acik kalir', async () => {
  await opens(CHROME);
  // Kural, uygulama ekrandayken gelirse de kapanmalı.
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await until('açık olan Chrome örtülmeli', lockShown);
  await isCovered(CHROME);
  for (const name of [dialer, messages, MAPS]) {
    await opens(name);
    // Mesajlar, giriş ekranını sonradan açılan uygulamanın üstüne getirebiliyor.
    if (name === messages) await shell(`am force-stop ${messages}`);
  }
  assert.deepEqual(await suspendedApps(), [], 'bu sürüm uygulamaları askıya alamaz');
});

test('geri tusu ve son uygulamalar kapali uygulamaya dondurmez', async () => {
  // Önceki test yarıda kaldıysa kurallar silinmiştir.
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await applied(CHROME, true);
  await shell('input keyevent BACK');
  await sleep(3);
  assert.doesNotMatch(await front(), /^com\.android\.chrome\//);
  await shell('input keyevent APP_SWITCH');
  await sleep(2);
  await shell('input keyevent APP_SWITCH');
  await sleep(4);
  assert.doesNotMatch(await front(), /^com\.android\.chrome\//);
});

test('anlik kilitte harita da kapanir, kilit acilinca ekran kendiliginden kalkar', async () => {
  await manager.policy({});
  await applied(CHROME, false);
  const id = await manager.lock('Yemek hazır');
  await until('kilit telefona ulaşmalı', async () => (await manager.status()).ack?.lock === id);
  await until('kilit ekranı gelmeli', lockShown);
  await isCovered(MAPS);
  await opens(dialer);
  await isCovered(MAPS);
  await manager.command({ lock: null });
  await until('kilit ekranı kalkmalı', async () => !await lockShown());
  await applied(MAPS, false);
});

test('uygulama kendi suresi dolunca kapanir, digerleri acik kalir', async () => {
  await manager.policy({ appLimits: { [CHROME]: { minutes: Array(7).fill(1) } } });
  await home();
  await launch(CHROME);
  // Önceki testlerin kullandığı süre de sayılır, yani bir dakikadan kısa sürebilir.
  await until('bir dakika dolunca Chrome örtülmeli', lockShown, 120);
  await isCovered(CHROME);
  await opens(MAPS);
  await manager.policy({});
  await applied(CHROME, false);
});

test('yeni yuklenen uygulama onaylanana kadar kapalidir', async () => {
  await adb('install', await emptyApp(NEW_APP, 'Yeni oyun'));
  try {
    await applied(NEW_APP, true);
    const request = await until('onay isteği yöneticiye gitmeli', async () => (await manager.requests()).find((it) => it.packageName === NEW_APP));
    assert.equal(request.kind, 'APP_APPROVAL');
    await opens(CHROME);
    await manager.policy({ approvedApps: [NEW_APP] });
    await applied(NEW_APP, false);
    await manager.policy({});
    await applied(NEW_APP, true);
  } finally {
    await shell(`pm uninstall ${NEW_APP}`);
  }
});

test('uygulama yalnizca saatinde ve hakki kadar acilir, kapaliyken dokunmak haktan dusmez', async () => {
  const { startMinute, endMinute } = await hoursAroundNow();
  const rules = { approvedApps: [GAME], openingLimits: { [GAME]: { minutes: Array(7).fill(1) } } };
  await manager.policy({ ...rules, appHours: { [GAME]: [{ startMinute: endMinute, endMinute: startMinute }] } });
  await adb('install', await emptyApp(GAME, 'Eski oyun'));
  try {
    await applied(GAME, true);
    await sees(/^Yalnızca belirli saatlerde açılıyor\. .* olunca açılır\.$/);
    // Yarım dakika içindeki dönüşler tek açma sayılır; burada ayrı açmalar olması isteniyor.
    await home();
    await sleep(35);
    await manager.policy(rules);
    await applied(GAME, false);
    await home();
    await sleep(35);
    await isCovered(GAME);
    await sees('Bugünkü 1 açma hakkı doldu.');

    await tap('Ek açma iste');
    await sees('Eski oyun kaç kez daha açılsın?');
    await scrollAndTap('Ödevim için');
    await scrollAndTap('Gönder');
    const request = await until('istek yöneticiye ulaşmalı', async () => (await manager.requests()).find((it) => it.kind === 'EXTRA_OPENINGS'));
    await manager.approve(request.id, { grantedOpenings: 1 });
    await applied(GAME, false);
  } finally {
    await manager.policy({});
    await shell(`pm uninstall ${GAME}`);
  }
});

test('saat kilidi, grup siniri ve simdilik kapatma uygulamayi kapatir, sebebi ekranda yazar', async () => {
  await manager.policy({ windows: [{ id: 'ders', name: 'Ders', days: [1, 2, 3, 4, 5, 6, 7], ...await hoursAroundNow() }] });
  await applied(CHROME, true);
  await sees(/^Ders kilidi saat .* olunca biter\.$/);
  await opens(dialer);
  await manager.policy({ groups: [{ id: 'internet', name: 'İnternet', packages: [CHROME], limit: { minutes: Array(7).fill(0) } }] });
  await applied(MAPS, false);
  await isCovered(CHROME);
  await sees('İnternet grubu bugün kapalı.');
  await manager.policy({});
  await applied(CHROME, false);
  await manager.closeApps(CHROME);
  await applied(CHROME, true);
  await sees(/^Yöneticin şimdilik kapattı\./);
  await opens(MAPS);
  await manager.closeApps();
  await applied(CHROME, false);
});

test('cocuk soru cozerek sure kazanir, bitmeden uyarilir, ek sure ve bonus da kilidi acar', async () => {
  await manager.policy({
    approvedApps: [PUZZLE],
    appLimits: { [PUZZLE]: { minutes: Array(7).fill(0) } },
    warnMinutes: [1],
    earn: { rules: [{ id: 'mat', kind: 'MATH', name: 'Matematik', minutes: 2, target: { type: 'APP', id: PUZZLE } }] },
  });
  await adb('install', await emptyApp(PUZZLE, 'Bulmaca'));
  try {
    await applied(PUZZLE, true);
    await sees('Süre kazan');
    await tap('Süre kazan');
    await sees('Matematik');
    await tap('Soruları çöz');
    for (let number = 1; number <= 10; number += 1) {
      const [, a, sign, b] = await until(`${number}. soru görünmeli`, async () => {
        const labels = (await screen()).map((it) => it.label);
        return labels.includes(`Soru ${number} / 10`) && labels.map((it) => /^(\d+) ([+−]) (\d+)$/.exec(it)).find(Boolean);
      });
      await type('Cevabın', `${sign === '+' ? Number(a) + Number(b) : a - b}`);
      await tap('Cevapla');
      await sees('Doğru.');
      await tap(number < 10 ? 'Sonraki soru' : 'Sonucu gör');
    }
    await sees('2 dk kazandın.');
    await applied(PUZZLE, false);
    await until('süre bitmeden uyarılmalı', async () => /Bulmaca: .* kaldı/.test(await shell('dumpsys notification --noredact')), 100);
    await until('kazanılan süre bitince kapanmalı', lockShown, 100);

    await tap('Ek süre iste');
    await sees('Ne kadar?');
    await scrollAndTap('Ödevim için');
    await scrollAndTap('Gönder');
    const request = await until('istek yöneticiye ulaşmalı', async () =>
      (await manager.requests()).find((it) => it.kind === 'EXTRA_TIME' && it.status === 'PENDING'));
    await manager.approve(request.id, { grantedMinutes: 1 });
    await applied(PUZZLE, false);
    await until('verilen süre bitince kapanmalı', lockShown, 100);
    await manager.bonus(PUZZLE, 5);
    await applied(PUZZLE, false);
  } finally {
    await manager.policy({});
    await shell(`pm uninstall ${PUZZLE}`);
  }
});

test('zorunlu molada arama acik kalir, mola kendiliginden biter', async () => {
  await manager.policy({ breaks: { afterMinutes: 1, minutes: 1 } });
  await home();
  await launch(CHROME);
  await until('bir dakika kullanınca mola başlamalı', lockShown, 100);
  await sees('Mola zamanı');
  await opens(dialer);
  await isCovered(CHROME);
  await until('mola bitince kilit ekranı kalkmalı', async () => !await lockShown(), 90);
  await manager.policy({});
});

test('yonetici telefonu caldirir, cocuk acil durum cagrisi yapar', async () => {
  const rings = async () => /state:started.*usage=USAGE_ALARM/.test(await shell('dumpsys audio'));
  assert.equal(await rings(), false);
  await shell('cmd audio set-ringer-mode SILENT');
  const id = `cal-${Date.now()}`;
  await manager.command({ ring: { id, sentAtMillis: Date.now() } });
  await until('sessizdeki telefon çalmalı', rings);
  await until('yönetici çaldığını görmeli', async () => (await manager.status()).ack?.ring === id);
  await manager.command({ ring: null });
  await until('telefon susmalı', async () => !await rings());
  await shell('cmd audio set-ringer-mode NORMAL');

  await manager.policy({ sosButton: true });
  await home();
  await launch(APP);
  await sees('Acil durum');
  await tap('Acil durum');
  await sees('Yardım istensin mi?');
  await tap('Yardım iste');
  const call = await until('çağrı yöneticiye ulaşmalı', async () => (await manager.events()).includes('SOS') && (await manager.status()).ack?.sos);
  await sees('Çağrı gitti, Ayşe henüz görmedi.');
  await manager.command({ sosSeen: call });
  await sees('Ayşe çağrını gördü.');
  await tap('Güvendeyim, bitir');
  await until('yönetici bittiğini görmeli', async () => (await manager.events()).includes('SOS_ENDED'));
  await manager.policy({});
});

test('yazismayi yonetici acar, cocuk ilk yazisindan once guvenlik hatirlatmasini okur', async () => {
  const shows = (nodes, label) => nodes.some((it) => it.label === label);
  await home();
  await launch(APP);
  await sees('Ek süre iste');
  // Kapalıyken sebep hazır cümlelerden seçilir.
  await tap('Ek süre iste');
  await sees('Ne kadar?');
  assert.ok(!shows(await scrollTo('Ödevim için'), 'Yöneticine yazacağın sebep'), 'serbest yazı alanı olmamalı');
  await tap('Ödevim için');
  await scrollAndTap('Gönder');
  const request = await until('istek yöneticiye ulaşmalı', async () => (await manager.requests()).find((it) => it.kind === 'EXTRA_TIME' && it.status === 'PENDING'));
  assert.equal(request.reason, 'Ödevim için');
  await manager.deny(request.id);
  await sees('Ek süre iste');
  assert.ok(!shows(await scrollTo('Kullanım özetim'), 'Mesajlar'), 'yönetici açmadan mesajlar görünmemeli');

  await manager.policy({ messaging: true });
  await sees('Mesajlar');
  await tap('Mesajlar');
  await sees('Göndermeden önce');
  assert.ok(!shows(await screen(), 'Geliyorum'), 'hatırlatma okunmadan yazılamamalı');
  await tap('Okudum, anladım');
  await sees('Geliyorum');
  await tap('Geliyorum');
  await until('mesaj yöneticiye ulaşmalı', async () => (await manager.messages()).includes('Geliyorum'));

  await manager.policy({});
  await sees('Yöneticin mesajlaşmayı açmadı. Açarsa buradan yazabilirsin.');
  await shell('input keyevent BACK; input swipe 540 700 540 1700; input swipe 540 700 540 1700');
});

test('ayar kilidi ayarlari ve uygulama silmeyi kapatir', async () => {
  await opens(SETTINGS);
  await manager.policy({ settingsLocked: true });
  await applied(SETTINGS, true);
  for (const intent of ['android.settings.ACCESSIBILITY_SETTINGS', `android.settings.APPLICATION_DETAILS_SETTINGS -d package:${APP}`, `android.intent.action.DELETE -d package:${APP}`]) {
    await home();
    await shell(`am start -a ${intent}`);
    await until(`${intent} açılmamalı`, lockShown);
  }
  await opens(CHROME);
  await manager.policy({});
  await applied(SETTINGS, false);
});

test('internetsiz acma kodu anlik kilidi ve kilitli ayarlari acar', async () => {
  await manager.policy({ settingsLocked: true });
  await applied(SETTINGS, true);
  const id = await manager.lock();
  await until('kilit telefona ulaşmalı', async () => (await manager.status()).ack?.lock === id);
  const code = await manager.unlockCode();
  await shell('cmd connectivity airplane-mode enable');
  try {
    await isCovered(MAPS);
    await until('kod ekranı açılabilmeli', () => tap('Açma kodu gir').then(() => true));
    await sees('Telefon internetsizse yöneticini ara. Söylediği 6 rakamı buraya yaz.');
    await type('Kod', code);
    await scrollAndTap('Aç');
    await until('kod kabul edilmeli', async () => (await screen()).some((it) => /^Kilit açıldı\. Ayarlar \d+ dakika açık\.$/.test(it.label)));
    for (const name of [MAPS, SETTINGS]) await opens(name);
  } finally {
    await shell('cmd connectivity airplane-mode disable');
  }
  await until('yönetici kodun kullanıldığını görmeli', async () => (await manager.events()).includes('CODE_USED'), 120);
  await manager.command({ lock: null });
  await manager.policy({});
});

test('kilit telefon yeniden baslayinca surer', async () => {
  const id = await manager.lock();
  await until('kilit telefona ulaşmalı', async () => (await manager.status()).ack?.lock === id);
  await adb('reboot');
  await sleep(15);
  await adb('wait-for-device');
  await until('telefon açılmalı', async () => (await shell('getprop sys.boot_completed')).trim() === '1', 180);
  await until('hizmet bağlanmalı', lockAllowed, 90);
  await applied(MAPS, true);
  await manager.command({ lock: null });
  await until('telefon sunucuya yeniden bağlanmalı', async () => (await manager.status()).ack?.lock !== id, 120);
  await applied(MAPS, false);
});

test('izin kapatilirsa yonetici haberdar olur, acilinca kilit geri gelir', async () => {
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await applied(CHROME, true);
  await allowLock(false);
  await until('yönetici görmeli', async () => (await manager.status()).ack?.lockWorks === false, 60);
  await until('yöneticiye haber gitmeli', async () => (await manager.events()).includes('LOCK_ACCESS_OFF'), 60);
  await allowLock(true);
  await until('hizmet bağlanmalı', lockAllowed);
  await until('yönetici düzeldiğini görmeli', async () => (await manager.status()).ack?.lockWorks === true, 60);
  await isCovered(CHROME);
});

test('saat elle ayarlanirsa uygulamalar kapanir, duzelince kendiliginden acilir', async () => {
  await manager.policy({});
  await applied(CHROME, false);
  const day = async () => (await shell('date +%Y-%m-%d')).trim();
  const today = await day();
  try {
    await shell('settings put global auto_time 0');
    await applied(CHROME, true);
    await until('yönetici görmeli', async () => (await manager.status()).ack?.clockWorks === false, 60);
    await until('yöneticiye haber gitmeli', async () => (await manager.events()).includes('CLOCK_CHANGED'), 60);
    // Yarına geçmek hiçbir şeyi açmamalı; saati düzeltmek için ayarlar ve arama açık kalır.
    await shell(`cmd alarm set-time ${Date.now() + 86_400_000}`);
    await until('saat ilerlemeli', async () => await day() !== today);
    await sleep(12);
    await isCovered(CHROME);
    for (const name of [SETTINGS, dialer]) await opens(name);
    await home();
    await launch(APP);
    await sees('Otomatik saat kapalı');
    const days = await manager.usageDays();
    assert.ok(days.every((it) => it <= today), `yanlış günün kaydı gönderilmemeli: ${days}`);
  } finally {
    await shell(`cmd alarm set-time ${Date.now()}`);
    await shell('settings put global auto_time 1');
  }
  await until('yönetici düzeldiğini görmeli', async () => (await manager.status()).ack?.clockWorks === true, 90);
  await applied(CHROME, false);
});

test('konum izni acilinca ilk konum yoneticiye hemen gider, konum kapaninca haberi olur', async () => {
  await manager.policy({ locationOn: true });
  await home();
  await launch(APP);
  // Google, konumun ne için toplandığının izin istenmeden önce yazılmasını ister.
  await sees('Konum izni gerekli');
  await until('yönetici iznin kapalı olduğunu görmeli', async () => (await manager.status()).ack?.locationWorks === false, 60);
  assert.equal(await manager.location(), undefined, 'izin yokken konum gitmemeli');
  await shell(`cmd location set-location-enabled true; for P in FINE COARSE BACKGROUND; do pm grant ${APP} android.permission.ACCESS_\${P}_LOCATION; done`);
  const fix = await until('konum yöneticiye ulaşmalı', async () => {
    await adb('emu', 'geo', 'fix', '32.85', '39.92');
    return (await manager.location())?.fix;
  }, 90);
  assert.ok(Math.abs(fix.point.lat - 39.92) < 0.01 && Math.abs(fix.point.lng - 32.85) < 0.01, JSON.stringify(fix));
  await until('uyarı ekrandan kalkmalı', async () => !(await screen()).some((it) => it.label === 'Konum izni gerekli'));
  await shell('cmd location set-location-enabled false');
  await until('yönetici konumun kapandığını görmeli', async () => (await manager.status()).ack?.locationWorks === false, 60);
  // Android 16'da Google'ın kendi uyarısı ekranın üstüne çıkar.
  await until('konumun kapalı olduğu yazmalı', async () => {
    if ((await front()).startsWith('com.google.android.gms/')) await shell('input keyevent BACK');
    return (await screen()).some((it) => it.label === 'Telefonun konumu kapalı. Yöneticin bunu görüyor.');
  });
  await shell('cmd location set-location-enabled true');
  await manager.policy({});
  await until('konum kapatılınca sunucudan silinmeli', async () => await manager.location() === undefined, 60);
});

test('bir yere girince oranin kurali baslar, ayrilinca biter', async () => {
  await shell(`cmd location set-location-enabled true; for P in FINE COARSE BACKGROUND; do pm grant ${APP} android.permission.ACCESS_\${P}_LOCATION; done`);
  await manager.policy({
    locationOn: true,
    places: [{ id: 'okul', name: 'Okul', area: { points: [{ lat: 39.92, lng: 32.85 }], radiusMeters: 200 }, closedApps: [CHROME] }],
  });
  /** Telefonu taşır ve yöneticinin "Şimdi sor" düğmesiyle konumu yeniletir. */
  const moveTo = (lng, lat, event) => until(`${event} haberi yöneticiye gitmeli`, async () => {
    await adb('emu', 'geo', 'fix', lng, lat);
    await manager.command({ locate: { id: `konum-${Date.now()}`, sentAtMillis: Date.now() } });
    await sleep(5);
    return (await manager.events()).includes(event);
  }, 120);
  await moveTo('32.85', '39.92', 'PLACE_ENTER');
  await applied(CHROME, true);
  await sees('Okul bölgesinde kapalı.');
  await opens(MAPS);
  await moveTo('32.95', '39.98', 'PLACE_EXIT');
  await applied(CHROME, false);
  await manager.policy({});
});

test('gorevin fotografi yoneticiye gider, onaylaninca kazanilan sure islemeye baslar', async () => {
  // Kazanılan süre gün boyu geçerlidir; sonraki testlerdeki toplam süreyi uzatmasın diye tek uygulamaya verilir.
  await manager.policy({
    approvedApps: [GAME],
    appLimits: { [GAME]: { minutes: Array(7).fill(0) } },
    earn: { rules: [{ id: 'oda', kind: 'TASK', name: 'Odanı topla', minutes: 10, target: { type: 'APP', id: GAME } }] },
  });
  await adb('install', await emptyApp(GAME, 'Eski oyun'));
  try {
    await applied(GAME, true);
    await sees('Süre kazan');
    await tap('Süre kazan');
    await sees('Odanı topla');
    await tap('Yaptım, fotoğraf çek');
    // Kamera izni ancak burada istenir. Kilit sürerken de izin penceresi kapanmamalı.
    await refuse();
    await until('kamera izni yeniden istenebilmeli', () => tap('İzin ver').then(() => true));
    await until('kamera izni istenmeli', () => tap(/^While using the app$/i).then(() => true));
    await until('fotoğraf çekilmeli', async () => {
      const nodes = await screen();
      if (nodes.some((it) => it.label === 'Çektiğin fotoğraf')) return true;
      await tap('Fotoğraf çek', nodes);
      await sleep(3);
      return false;
    }, 60);
    await scrollAndTap('Gönder');
    const task = await until('görev yöneticiye ulaşmalı', async () => (await manager.requests()).find((it) => it.kind === 'TASK'));
    const photo = await until('fotoğraf yöneticiye ulaşmalı', () => manager.photo(task.id));
    assert.deepEqual([...photo.subarray(0, 2)], [0xff, 0xd8], 'JPEG olmalı');
    await sees('Yöneticinin onayını bekliyor');
    await tap('Geri');
    await isCovered(GAME);
    await manager.approve(task.id, { grantedMinutes: 10 });
    await applied(GAME, false);
  } finally {
    await manager.policy({});
    await shell(`pm uninstall ${GAME}`);
  }
});

test('gizli alan acilinca ve misafir kullaniciya gecilince yoneticinin haberi olur', async () => {
  const createUser = async (options) => {
    const text = await shell(`pm create-user ${options}`);
    return /created user id (\d+)/.exec(text)?.[1] ?? assert.fail(text);
  };
  // Gizli Alan Android 15'te geldi; öncekilerde iş profili denenir.
  const type = await sdk() >= 35 ? '--user-type android.os.usertype.profile.PRIVATE' : '--managed';
  await until('başta tek alan olmalı', async () => (await manager.status()).ack?.otherProfile === false, 60);
  const profile = await createUser(`--profileOf 0 ${type} Alan`);
  try {
    await until('yönetici ikinci alanı görmeli', async () => (await manager.status()).ack?.otherProfile === true, 60);
    await until('yöneticiye haber gitmeli', async () => (await manager.events()).includes('OTHER_PROFILE'), 60);
  } finally {
    await shell(`pm remove-user ${profile}`);
  }
  await until('yönetici alanın kalktığını görmeli', async () => (await manager.status()).ack?.otherProfile === false, 60);

  const guest = await createUser('--guest Misafir');
  try {
    await shell(`am switch-user ${guest}`);
    await until('kullanıcı değişimi haber verilmeli', async () => (await manager.events()).includes('USER_SWITCHED'), 90);
  } finally {
    await shell('am switch-user 0');
    // Android, geçiş ekranı daha kalkmadan yeni kullanıcıyı bildirir; öndeki ekranın kimin olduğuna bakılır.
    await until('asıl kullanıcıya dönülmeli', async () =>
      /ResumedActivity[=:] ?ActivityRecord\{\S+ u0 /.test(await shell('dumpsys activity activities')), 90);
    await shell(`pm remove-user ${guest}`);
  }
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await applied(CHROME, true);
  await manager.policy({});
  await applied(CHROME, false);
});

test('renksiz ekran ve bildirim sessizligi izin verilince calisir, izin kapaninca yonetici gorur', async () => {
  const gray = { grayHours: await hoursAroundNow() };
  const quiet = { windows: [{ id: 'ders', name: 'Ders', days: [1, 2, 3, 4, 5, 6, 7], ...await hoursAroundNow(), quiet: true }] };
  await manager.policy(gray);
  await until('yönetici iznin kapalı olduğunu görmeli', async () => (await manager.status()).ack?.modesWork === false, 60);
  await home();
  await launch(APP);
  // Uygulamanın kendi kuralını açıp kapatabilmesi Android 15'te geldi. Öncekilerde izin istenmez, yönetici çalışmadığını görür.
  if (await sdk() < 35) {
    await sees('Ek süre iste');
    assert.ok(!(await screen()).some((it) => it.label === 'Rahatsız Etme erişimi gerekli'), 'işe yaramayacak izin istenmemeli');
    await manager.policy({});
    return;
  }
  await sees('Rahatsız Etme erişimi gerekli');
  assert.equal(await isGray(), false);

  await shell(`cmd notification allow_dnd ${APP}`);
  await until('yönetici iznin açıldığını görmeli', async () => (await manager.status()).ack?.modesWork === true, 60);
  await until('ekran grileşmeli', isGray, 60);
  await restoreColors();
  await blink();
  await until('ekran yeniden grileşmeli', isGray);

  await manager.policy(quiet);
  await until('renkler dönmeli', async () => !await isGray());
  await until('bildirimler susmalı', isQuiet);
  await endQuiet();
  await until('bildirimler yeniden susmalı', isQuiet, 60);
  await manager.policy(gray);
  await until('bildirimler geri gelmeli', async () => !await isQuiet());
  await until('ekran grileşmeli', isGray);

  // İzin ayarlardan kapatılınca Android uygulamanın kurallarını kendisi siler. ADB ile kapatmak silmez, o yüzden ekrandan kapatılır.
  await shell(`am start -a android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS -d package:${APP}`);
  await until('izin ayarı açılmalı', () => tap(/^Allow /).then(() => true));
  await until('onay sorulmalı', () => tap(/^OK$/i).then(() => true));
  await until('izin kapanınca renkler dönmeli', async () => !await isGray());
  await until('yönetici iznin kapandığını görmeli', async () => (await manager.status()).ack?.modesWork === false, 60);
  await manager.policy({});
});

test('denetim bitince her sey acilir ve izin birakilir', async () => {
  await home();
  await launch(APP);
  await sees('Ek süre iste');
  await tap('Ek süre iste');
  await sees('Ne kadar?');
  await manager.release();
  await until('denetim bitmeli', async () => (await manager.status()).protection === 'released', 60);
  await until('erişilebilirlik izni bırakılmalı', async () => !(await setting('secure', 'enabled_accessibility_services')).includes(APP));
  // Çocuk hangi ekranda olursa olsun, artık karşılığı olmayan o ekranda kalmamalı.
  await sees(/^Denetim bitti/);
  await opens(CHROME);
});

test('sunucudaki kayitlari silinen telefon kurallari kendiliginden kaldirir', async () => {
  await allowLock(true);
  await until('hizmet bağlanmalı', lockAllowed);
  await home();
  await launch(APP);
  await pair();
  await manager.policy({ totalLimit: { minutes: Array(7).fill(0) } });
  await applied(CHROME, true);
  // Yönetici bunu ancak telefondan bir gün haber gelmeyince yapabilir; burada güvenlik kuralları atlanır.
  const { status } = await fetch(
    `http://127.0.0.1:8080/v1/projects/demo-dijital-saglik/databases/(default)/documents/devices/${manager.device}`,
    { method: 'DELETE', headers: { authorization: 'Bearer owner' } },
  );
  assert.equal(status, 200);
  await applied(CHROME, false);
  assert.ok(!(await setting('secure', 'enabled_accessibility_services')).includes(APP));
});

test('ebeveyn telefonu kodla eslesir, denetim bitince kayitlari siler', async () => {
  const child = await Child.signIn();
  try {
    const code = await child.createCode();
    await shell(`pm clear ${APP}`);
    await launch(APP);
    const birthYear = async (year) => {
      await sees('Bu telefonu kim kullanıyor?');
      await tap('Ebeveyn');
      await sees('Hangi yıl doğdun?');
      await type('Doğum yılı', `${year}`);
      await tap('Devam');
    };
    // Çocuk ebeveyn olamaz, hemen başka bir yıl da deneyemez.
    await birthYear(new Date().getFullYear() - 12);
    await sees('Ebeveyn şu an seçilemiyor. Yarın yeniden deneyebilirsin.');
    await tap('Ebeveyn');
    await sleep(1);
    assert.ok(!(await screen()).some((it) => it.label === 'Hangi yıl doğdun?'), 'yıl yeniden sorulmamalı');
    await shell(`pm clear ${APP}`);
    await launch(APP);
    await birthYear(1985);
    // Google bu tür uygulamalara yalnızca çocuk için izin verir.
    await sees('Yalnızca kendi çocuğun için');
    await tap('Ebeveyni veya velisiyim');
    await sees('Henüz telefon yok');
    await tap('Telefon ekle');
    await sees('Karşı tarafta görünecek adın');
    await type('Kod', code);
    await type('Karşı tarafta görünecek adın', 'Anne');
    await scrollAndTap('Eşleş');
    await until('eşleşme tamamlanmalı', async () => (await child.read()).managerName === 'Anne');

    await child.write('usage/2026-12-22', { json: '{}', updatedAt: new Date() });
    await child.write('events/e1', { type: 'BATTERY_LOW', at: Date.now(), detail: '' });
    await child.report({ protection: 'active' });
    await sees('Elif');
    await tap('Elif');
    await scrollAndTap('Mesaj gönder');
    await sees('Mesajlaşma kapalı');
    await tap('Mesajlaşmayı aç');
    await until('mesajlaşma açılmalı', async () => JSON.parse((await child.read('state/policy')).json).messaging === true);
    await sees('Mesajlaşmayı kapat');
    await shell('input keyevent BACK; sleep 1; input keyevent BACK');
    await sees('Elif');
    assert.ok(!(await screen()).some((it) => it.label === 'Kayıtları sil ve listeden çıkar'), 'denetim sürerken silinemez');
    await child.report({ protection: 'released' });
    await sees('Kayıtları sil ve listeden çıkar');
    await tap('Kayıtları sil ve listeden çıkar');
    await sees('Elif silinsin mi?');
    await tap('Sil');
    await until('telefonun belgesi silinmeli', async () => await child.read() === undefined);
    for (const path of ['state/policy', 'state/control', 'usage/2026-12-22', 'events/e1']) {
      assert.equal(await child.read(path), undefined, `${path} silinmeli`);
    }
    await sees('Henüz telefon yok');
  } finally {
    await child.close();
  }
});
