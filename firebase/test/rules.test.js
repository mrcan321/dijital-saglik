import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  Bytes, collection, deleteDoc, doc, documentId, getDoc, getDocs, query, serverTimestamp, setDoc, Timestamp, updateDoc, where, writeBatch,
} from 'firebase/firestore';

const CODE = 'ABCD2345';
let env;
let child;
let parent;
let stranger;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-dijital-saglik',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(() => env.cleanup());

const device = (over = {}) => ({
  name: 'Telefon', managerUid: null, managerName: null, protection: 'setup',
  lastSeenAt: Timestamp.now(), appVersion: 1, usageAccess: true, releaseRequestedAt: null, ...over,
});
const request = (over = {}) => ({
  kind: 'EXTRA_TIME', status: 'PENDING', createdAt: Date.now(), reason: 'Ödev', grantedMinutes: null,
  decidedAt: null, autoGrantedAt: null, ...over,
});
const claim = (uid, over = {}) => ({
  managerUid: uid, managerName: 'Yönetici', pairingCode: CODE, pairedAt: serverTimestamp(),
  protection: 'setup', releaseRequestedAt: null, ...over,
});
const seed = (path, data) =>
  env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), path), data));

beforeEach(async () => {
  await env.clearFirestore();
  child = env.authenticatedContext('child').firestore();
  parent = env.authenticatedContext('parent').firestore();
  stranger = env.authenticatedContext('stranger').firestore();
});

describe('eşleşme', () => {
  beforeEach(async () => {
    await seed('devices/child', device());
    await seed(`pairings/${CODE}`, { deviceUid: 'child', deviceName: 'Telefon', createdAt: Timestamp.now() });
  });

  test('telefon kod üretir, yönetici kodla eşleşir', async () => {
    await assertSucceeds(setDoc(doc(child, 'pairings/WXYZ6789'), {
      deviceUid: 'child', deviceName: 'Telefon', createdAt: serverTimestamp(),
    }));
    await assertSucceeds(getDoc(doc(parent, `pairings/${CODE}`)));
    await assertSucceeds(updateDoc(doc(parent, 'devices/child'), claim('parent')));
  });

  test('başkasının telefonu adına kod üretilemez, kodlar listelenemez', async () => {
    await assertFails(setDoc(doc(stranger, 'pairings/WXYZ6789'), {
      deviceUid: 'child', deviceName: 'Telefon', createdAt: serverTimestamp(),
    }));
    await assertFails(getDocs(collection(stranger, 'pairings')));
  });

  test('kod olmadan, başka telefonun koduyla veya süresi geçmiş kodla eşleşilemez', async () => {
    await assertFails(updateDoc(doc(parent, 'devices/child'), claim('parent', { pairingCode: 'YYYY2222' })));
    await seed('pairings/YYYY2222', { deviceUid: 'other', deviceName: 'X', createdAt: Timestamp.now() });
    await assertFails(updateDoc(doc(parent, 'devices/child'), claim('parent', { pairingCode: 'YYYY2222' })));
    await seed(`pairings/${CODE}`, {
      deviceUid: 'child', deviceName: 'Telefon', createdAt: Timestamp.fromMillis(Date.now() - 11 * 60_000),
    });
    await assertFails(updateDoc(doc(parent, 'devices/child'), claim('parent')));
  });

  test('kimse kendi telefonunun yöneticisi olamaz', async () => {
    await assertFails(updateDoc(doc(child, 'devices/child'), claim('child')));
    await assertFails(updateDoc(doc(child, 'devices/child'), { managerUid: 'child' }));
    await assertFails(setDoc(doc(stranger, 'devices/stranger'), device({ managerUid: 'stranger' })));
  });

  test('yöneticisi olan telefon ancak serbest kaldıktan sonra başkasına geçer', async () => {
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active' }));
    await assertFails(updateDoc(doc(stranger, 'devices/child'), claim('stranger')));
    await seed('devices/child', device({ managerUid: 'parent', protection: 'released' }));
    await assertSucceeds(updateDoc(doc(stranger, 'devices/child'), claim('stranger')));
  });
});

describe('eşleşmiş telefon', () => {
  beforeEach(async () => {
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active' }));
    await seed('devices/child/state/policy', { json: '{}', updatedAt: Timestamp.now() });
    await seed('devices/child/requests/r1', request());
  });

  const policy = { json: '{"resetMinute":0}', updatedAt: serverTimestamp() };

  test('kuralları yalnızca yönetici yazar, telefon okur', async () => {
    await assertSucceeds(setDoc(doc(parent, 'devices/child/state/policy'), policy));
    await assertSucceeds(getDoc(doc(child, 'devices/child/state/policy')));
    await assertFails(setDoc(doc(child, 'devices/child/state/policy'), policy));
    await assertFails(deleteDoc(doc(child, 'devices/child/state/policy')));
    await assertFails(setDoc(doc(stranger, 'devices/child/state/policy'), policy));
  });

  test('yabancı hiçbir şey okuyamaz, yönetici yalnızca kendi telefonlarını listeler', async () => {
    for (const path of ['devices/child', 'devices/child/state/policy', 'devices/child/requests/r1',
      'devices/child/usage/2027-01-04', 'devices/child/state/apps', 'devices/child/events/e1']) {
      await assertFails(getDoc(doc(stranger, path)));
    }
    await assertSucceeds(getDocs(query(collection(parent, 'devices'), where('managerUid', '==', 'parent'))));
    await assertFails(getDocs(collection(parent, 'devices')));
  });

  test('girişsiz kullanıcı hiçbir şey okuyamaz', async () => {
    const anon = env.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anon, 'devices/child')));
    await assertFails(getDoc(doc(anon, `pairings/${CODE}`)));
  });

  test('telefon durumunu yazar ama yöneticisini değiştiremez', async () => {
    const ref = doc(child, 'devices/child');
    await assertSucceeds(updateDoc(ref, { lastSeenAt: serverTimestamp(), protection: 'active' }));
    await assertFails(updateDoc(ref, { managerUid: null }));
    await assertFails(updateDoc(ref, { managerUid: 'stranger' }));
    await assertFails(deleteDoc(ref));
  });

  test('süreleri ve uygulama listesini yalnızca telefon yazar', async () => {
    for (const path of ['devices/child/usage/2027-01-04', 'devices/child/state/apps']) {
      await assertSucceeds(setDoc(doc(child, path), { json: '{}' }));
      await assertSucceeds(getDoc(doc(parent, path)));
      await assertFails(setDoc(doc(parent, path), { json: '{}' }));
    }
  });

  test('yönetici son günlerin sürelerini uygulamanın kullandığı sorguyla okur', async () => {
    for (const day of ['2026-12-20', '2027-01-03', '2027-01-04']) await seed(`devices/child/usage/${day}`, { json: '{}' });
    const recent = (db) => getDocs(query(collection(db, 'devices/child/usage'), where(documentId(), '>=', '2026-12-28')));
    const result = await assertSucceeds(recent(parent));
    assert.deepEqual(result.docs.map((d) => d.id), ['2027-01-03', '2027-01-04']);
    await assertFails(recent(stranger));
  });

  test('istek onaylanmış olarak açılamaz ve telefon kendine süre veremez', async () => {
    await assertSucceeds(setDoc(doc(child, 'devices/child/requests/r2'), request()));
    await assertFails(setDoc(doc(child, 'devices/child/requests/r3'), request({ status: 'APPROVED', grantedMinutes: 60 })));
    await assertFails(setDoc(doc(child, 'devices/child/requests/r4'), request({ grantedMinutes: 60 })));
    const r1 = doc(child, 'devices/child/requests/r1');
    await assertFails(updateDoc(r1, { status: 'APPROVED', grantedMinutes: 60 }));
    await assertFails(updateDoc(r1, { grantedMinutes: 60 }));
    await assertSucceeds(updateDoc(r1, { autoGrantedAt: Date.now() }));
    await assertSucceeds(updateDoc(r1, { status: 'EXPIRED' }));
  });

  test('yönetici isteği bir kez cevaplar ve sebebi değiştiremez', async () => {
    const r1 = doc(parent, 'devices/child/requests/r1');
    await assertFails(updateDoc(r1, { reason: 'başka' }));
    await assertFails(updateDoc(doc(stranger, 'devices/child/requests/r1'), {
      status: 'APPROVED', grantedMinutes: 10, decidedAt: serverTimestamp(),
    }));
    await assertSucceeds(updateDoc(r1, { status: 'APPROVED', grantedMinutes: 10, decidedAt: serverTimestamp() }));
    await assertFails(updateDoc(r1, { status: 'DENIED', grantedMinutes: null, decidedAt: serverTimestamp() }));
  });

  test('ek açma hakkını da yalnızca yönetici verir', async () => {
    const extra = { kind: 'EXTRA_OPENINGS', requestedOpenings: 5 };
    await assertSucceeds(setDoc(doc(child, 'devices/child/requests/a1'), request(extra)));
    await assertFails(setDoc(doc(child, 'devices/child/requests/a2'), request({ ...extra, grantedOpenings: 5 })));
    await assertFails(updateDoc(doc(child, 'devices/child/requests/a1'), { grantedOpenings: 5 }));
    await assertSucceeds(updateDoc(doc(parent, 'devices/child/requests/a1'), {
      status: 'APPROVED', grantedOpenings: 3, decidedAt: serverTimestamp(),
    }));
  });

  test('otomatik açılan süre yöneticinin sonradan cevap vermesini engellemez', async () => {
    await assertSucceeds(updateDoc(doc(child, 'devices/child/requests/r1'), { autoGrantedAt: Date.now() }));
    await assertSucceeds(updateDoc(doc(parent, 'devices/child/requests/r1'), {
      status: 'DENIED', grantedMinutes: null, decidedAt: serverTimestamp(),
    }));
  });

  test('ADB çıkışı kaydı yazılır, sonradan silinemez', async () => {
    const event = doc(child, 'devices/child/events/e1');
    await assertSucceeds(setDoc(event, { type: 'ADB_RELEASE', at: Date.now() }));
    await assertSucceeds(getDoc(doc(parent, 'devices/child/events/e1')));
    await assertFails(updateDoc(event, { type: 'X' }));
    await assertFails(deleteDoc(event));
  });

  test('denetimi yönetici bitirir, telefon isteği yalnızca temizler', async () => {
    await assertFails(updateDoc(doc(child, 'devices/child'), { releaseRequestedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(doc(parent, 'devices/child'), { releaseRequestedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(doc(child, 'devices/child'), { releaseRequestedAt: null, protection: 'released' }));
  });

  test('yönetici telefonu ancak serbest kaldıktan sonra listeden çıkarır', async () => {
    const ref = doc(parent, 'devices/child');
    await assertFails(updateDoc(ref, { managerUid: null, managerName: null }));
    await seed('devices/child', device({ managerUid: 'parent', protection: 'released' }));
    await assertSucceeds(updateDoc(ref, { managerUid: null, managerName: null }));
  });

  const lock = (over = {}) => ({
    id: 'k1', sentAtMillis: Date.now(), startsAtMillis: Date.now(), untilMillis: null, note: '', ...over,
  });
  const control = (over = {}) => ({ lock: lock(), updatedAt: serverTimestamp(), ...over });
  const mutual = (over = {}) => seed('devices/parent', device({ managerUid: 'child', protection: 'active', ...over }));
  const lockChild = () => setDoc(doc(parent, 'devices/child/state/control'), control({ lock: lock({ id: 'k2' }) }), { merge: true });

  test('anlık kilidi yalnızca yönetici gönderir, telefon kendi kilidini açamaz', async () => {
    const path = 'devices/child/state/control';
    await assertSucceeds(setDoc(doc(parent, path), control()));
    await assertSucceeds(getDoc(doc(child, path)));
    await assertFails(getDoc(doc(stranger, path)));
    await assertFails(setDoc(doc(child, path), control({ lock: null })));
    await assertFails(deleteDoc(doc(child, path)));
    await assertFails(setDoc(doc(stranger, path), control()));
    await assertFails(setDoc(doc(parent, path), control({ lock: lock({ note: 'a'.repeat(201) }) })));
    await assertSucceeds(setDoc(doc(parent, path), { ring: { id: 'c', sentAtMillis: 1 }, updatedAt: serverTimestamp() }, { merge: true }));
    await assertSucceeds(setDoc(doc(parent, path), control({ lock: null }), { merge: true }));
  });

  test('seni kilitleyeni sen kilitleyemezsin, ama açabilir ve çaldırabilirsin', async () => {
    await mutual();
    await assertSucceeds(lockChild());
    await seed('devices/child/state/control', { lock: lock() });
    await seed('devices/parent/state/control', { lock: lock() });
    await assertFails(lockChild());
    const ref = doc(parent, 'devices/child/state/control');
    await assertSucceeds(setDoc(ref, { ring: { id: 'c', sentAtMillis: 1 }, updatedAt: serverTimestamp() }, { merge: true }));
    await assertSucceeds(setDoc(ref, control({ lock: null }), { merge: true }));
  });

  test('geri sayımdaki kilit de karşılık vermeyi engeller', async () => {
    await mutual();
    await seed('devices/parent/state/control', { lock: lock({ startsAtMillis: Date.now() + 120_000 }) });
    await assertFails(lockChild());
  });

  test('süresi geçmiş, kodla açılmış veya koruması kalkmış kilit engel değildir', async () => {
    await mutual();
    await seed('devices/parent/state/control', { lock: lock({ untilMillis: Date.now() - 1000 }) });
    await assertSucceeds(lockChild());
    await seed('devices/parent/state/control', { lock: lock({ untilMillis: Date.now() + 60_000 }) });
    await assertFails(lockChild());
    await mutual({ ack: { opened: ['i1', 'k1'] } });
    await assertSucceeds(lockChild());
    await mutual({ protection: 'released' });
    await assertSucceeds(lockChild());
  });

  test('açma kodunun anahtarını telefon yazar, yönetici okur', async () => {
    const path = 'devices/child/state/secret';
    await assertSucceeds(setDoc(doc(child, path), { secret: 'x' }));
    await assertSucceeds(getDoc(doc(parent, path)));
    await assertFails(getDoc(doc(stranger, path)));
    await assertFails(setDoc(doc(parent, path), { secret: 'y' }));
  });

  test('telefon komutun ulaştığını bildirir', async () => {
    await assertSucceeds(updateDoc(doc(child, 'devices/child'), { ack: { lock: 'k1' } }));
    await assertFails(updateDoc(doc(parent, 'devices/child'), { ack: { lock: 'k2' } }));
  });

  test('bonus süreyi yalnızca yönetici verir', async () => {
    const bonus = (over = {}) => ({
      targetType: 'DEVICE', targetId: '', label: 'Telefon', minutes: 30, note: '', at: serverTimestamp(), ...over,
    });
    await assertSucceeds(setDoc(doc(parent, 'devices/child/bonuses/b1'), bonus()));
    await assertSucceeds(getDoc(doc(child, 'devices/child/bonuses/b1')));
    await assertFails(setDoc(doc(child, 'devices/child/bonuses/b2'), bonus()));
    await assertFails(updateDoc(doc(child, 'devices/child/bonuses/b1'), { minutes: 300 }));
    await assertFails(setDoc(doc(parent, 'devices/child/bonuses/b3'), bonus({ minutes: 5000 })));
  });

  test('iki taraf mesajlaşır, kimse başkası adına yazamaz', async () => {
    const message = (from, over = {}) => ({ from, managerUid: 'parent', text: 'Yemek hazır', at: serverTimestamp(), ...over });
    const at = (db, id) => doc(db, `devices/child/messages/${id}`);
    await assertSucceeds(setDoc(at(parent, 'm1'), message('manager')));
    await assertSucceeds(setDoc(at(child, 'm2'), message('device')));
    await assertFails(setDoc(at(child, 'm3'), message('manager')));
    await assertFails(setDoc(at(parent, 'm4'), message('device')));
    await assertFails(setDoc(at(stranger, 'm5'), message('manager')));
    await assertFails(setDoc(at(parent, 'm6'), message('manager', { text: 'a'.repeat(501) })));
    await assertFails(updateDoc(at(parent, 'm1'), { text: 'başka' }));
    const list = (db) => getDocs(query(collection(db, 'devices/child/messages'), where('managerUid', '==', 'parent')));
    assert.equal((await assertSucceeds(list(parent))).size, 2);
    assert.equal((await assertSucceeds(list(child))).size, 2);
    await assertFails(list(stranger));
  });

  test('mesaj 7 gün dolmadan silinemez, yeni yönetici eskileri göremez', async () => {
    const old = (days, over = {}) => ({
      from: 'manager', managerUid: 'parent', text: 'x', at: Timestamp.fromMillis(Date.now() - days * 86_400_000), ...over,
    });
    await seed('devices/child/messages/yeni', old(6));
    await seed('devices/child/messages/eski', old(8));
    await assertFails(deleteDoc(doc(child, 'devices/child/messages/yeni')));
    await assertSucceeds(deleteDoc(doc(child, 'devices/child/messages/eski')));
    await seed('devices/child', device({ managerUid: 'stranger', protection: 'active' }));
    await assertFails(getDoc(doc(stranger, 'devices/child/messages/yeni')));
    await assertFails(getDoc(doc(parent, 'devices/child/messages/yeni')));
  });

  test('karşılıklı yönetim: iki kişi birbirini yönetebilir', async () => {
    await seed('devices/parent', device({ managerUid: 'child', protection: 'active' }));
    await assertSucceeds(setDoc(doc(child, 'devices/parent/state/policy'), policy));
    await assertSucceeds(setDoc(doc(parent, 'devices/child/state/policy'), policy));
    await assertFails(setDoc(doc(parent, 'devices/parent/state/policy'), policy));
  });
});

describe('konum ve güvenlik', () => {
  const spot = (over = {}) => ({ managerUid: 'parent', json: '{}', updatedAt: serverTimestamp(), ...over });

  beforeEach(async () => {
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active' }));
  });

  for (const path of ['state/location', 'routes/2027-01-04']) {
    test(`${path}: telefon yazar, yalnızca yöneticisi okur`, async () => {
      await assertSucceeds(getDoc(doc(parent, `devices/child/${path}`)));
      await assertSucceeds(setDoc(doc(child, `devices/child/${path}`), spot()));
      await assertSucceeds(getDoc(doc(parent, `devices/child/${path}`)));
      await assertFails(getDoc(doc(stranger, `devices/child/${path}`)));
      await assertFails(setDoc(doc(parent, `devices/child/${path}`), spot()));
      await assertFails(setDoc(doc(child, `devices/child/${path}`), spot({ managerUid: 'stranger' })));
    });

    test(`${path}: sonraki yönetici önceki dönemi göremez, telefon silebilir`, async () => {
      await seed(`devices/child/${path}`, { managerUid: 'parent', json: '{}', updatedAt: Timestamp.now() });
      await seed('devices/child', device({ managerUid: 'stranger', protection: 'active' }));
      await assertFails(getDoc(doc(stranger, `devices/child/${path}`)));
      await assertFails(getDoc(doc(parent, `devices/child/${path}`)));
      await assertFails(deleteDoc(doc(stranger, `devices/child/${path}`)));
      await assertSucceeds(deleteDoc(doc(child, `devices/child/${path}`)));
    });
  }

  test('yönetici rotaları topluca listeleyemez, telefon eskileri silmek için listeler', async () => {
    await assertFails(getDocs(collection(parent, 'devices/child/routes')));
    await assertSucceeds(getDocs(collection(child, 'devices/child/routes')));
  });

  test('konumu yönetici sorar, acil durumu gördüğünü yazar, interneti durdurur', async () => {
    const control = { updatedAt: serverTimestamp(), locate: { id: 'k', sentAtMillis: 1 }, sosSeen: 's', internetCut: { id: 'i', sentAtMillis: 1, untilMillis: null } };
    await assertSucceeds(setDoc(doc(parent, 'devices/child/state/control'), control, { merge: true }));
    await assertFails(setDoc(doc(child, 'devices/child/state/control'), control, { merge: true }));
  });

  test('rızayı yalnızca denetlenen telefon yazar', async () => {
    await assertSucceeds(updateDoc(doc(child, 'devices/child'), { consent: 2 }));
    await assertFails(updateDoc(doc(parent, 'devices/child'), { consent: 3 }));
  });

  test('görev fotoğrafı: telefon gönderir, yalnızca yöneticisi görür ve kararla birlikte siler', async () => {
    const photo = (over = {}) => ({ managerUid: 'parent', jpeg: Bytes.fromUint8Array(new Uint8Array(1000)), at: serverTimestamp(), ...over });
    const send = writeBatch(child);
    send.set(doc(child, 'devices/child/requests/g1'), request({ kind: 'TASK', ruleId: 'oda' }));
    send.set(doc(child, 'devices/child/photos/g1'), photo());
    await assertSucceeds(send.commit());
    await assertSucceeds(getDoc(doc(parent, 'devices/child/photos/g1')));
    await assertFails(getDoc(doc(stranger, 'devices/child/photos/g1')));
    await assertFails(setDoc(doc(parent, 'devices/child/photos/g2'), photo()));
    await assertFails(setDoc(doc(child, 'devices/child/photos/g2'), photo({ managerUid: 'stranger' })));
    await assertFails(setDoc(doc(child, 'devices/child/photos/g2'), photo({ jpeg: 'metin' })));
    await assertFails(setDoc(doc(child, 'devices/child/photos/g2'), photo({ jpeg: Bytes.fromUint8Array(new Uint8Array(900001)) })));
    // Kişi kendi görevini onaylayamaz.
    await assertFails(updateDoc(doc(child, 'devices/child/requests/g1'), { status: 'APPROVED', grantedMinutes: 20, decidedAt: serverTimestamp() }));

    const decide = writeBatch(parent);
    decide.update(doc(parent, 'devices/child/requests/g1'), { status: 'APPROVED', grantedMinutes: 20, grantedOpenings: null, decidedAt: serverTimestamp() });
    decide.delete(doc(parent, 'devices/child/photos/g1'));
    await assertSucceeds(decide.commit());
    await assertSucceeds(getDoc(doc(parent, 'devices/child/photos/g1')));
  });

  test('görev fotoğrafı: sonraki yönetici göremez, telefon geri çekebilir', async () => {
    await seed('devices/child/photos/g1', { managerUid: 'parent', jpeg: Bytes.fromUint8Array(new Uint8Array(10)), at: Timestamp.now() });
    await seed('devices/child', device({ managerUid: 'stranger', protection: 'active' }));
    await assertFails(getDoc(doc(stranger, 'devices/child/photos/g1')));
    await assertFails(getDoc(doc(parent, 'devices/child/photos/g1')));
    await assertSucceeds(getDocs(collection(child, 'devices/child/photos')));
    await assertSucceeds(deleteDoc(doc(child, 'devices/child/photos/g1')));
  });
});

describe('geçici vekil', () => {
  const INVITE = 'VEKK2345';
  const HOUR = 3_600_000;
  const until = Timestamp.fromMillis(Date.now() + 48 * HOUR);
  let granny;

  const invite = (over = {}) => ({
    managerUid: 'parent', managerName: 'Ayşe', deviceIds: ['child'], can: ['REQUESTS'], until, createdAt: Timestamp.now(), ...over,
  });
  const deputy = (over = {}) => ({ name: 'Büyükanne', can: ['REQUESTS'], until, code: INVITE, ...over });
  const join = (db, uid, over = {}) => updateDoc(doc(db, 'devices/child'), { [`deputies.${uid}`]: deputy(over) });
  const appoint = (can, over = {}) =>
    seed('devices/child', device({ managerUid: 'parent', protection: 'active', deputies: { granny: deputy({ can, ...over }) } }));
  const decision = { status: 'APPROVED', grantedMinutes: 10, decidedAt: serverTimestamp(), decidedBy: 'Büyükanne' };
  const at = (db, path) => doc(db, `devices/child/${path}`);
  const command = (over) => ({ ...over, updatedAt: serverTimestamp() });
  const lock = { id: 'k1', sentAtMillis: 1, startsAtMillis: 1, untilMillis: null, note: '', by: 'Büyükanne' };

  beforeEach(async () => {
    granny = env.authenticatedContext('granny').firestore();
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active' }));
    await seed('devices/child/state/policy', { json: '{}', updatedAt: Timestamp.now() });
    await seed('devices/child/requests/sure', request());
    await seed('devices/child/requests/kural', request({ kind: 'RULE_PROPOSAL' }));
    await seed(`invites/${INVITE}`, invite());
  });

  test('daveti yalnızca kendi adına ve listelenemeyecek biçimde açar', async () => {
    const fresh = invite({ createdAt: serverTimestamp() });
    await assertSucceeds(setDoc(doc(parent, 'invites/YYYY2222'), fresh));
    await assertFails(setDoc(doc(stranger, 'invites/YYYY3333'), fresh));
    await assertFails(setDoc(doc(parent, 'invites/kisa'), fresh));
    await assertFails(getDocs(collection(stranger, 'invites')));
    await assertFails(deleteDoc(doc(stranger, 'invites/YYYY2222')));
    await assertSucceeds(deleteDoc(doc(parent, 'invites/YYYY2222')));
  });

  test('kodla yalnızca kendini, davetteki yetki ve süreyle ekler', async () => {
    await assertFails(join(granny, 'granny', { can: ['REQUESTS', 'RULES'] }));
    await assertFails(join(granny, 'granny', { until: Timestamp.fromMillis(Date.now() + 999 * HOUR) }));
    await assertFails(join(granny, 'granny', { code: 'YYYY9999' }));
    await assertFails(join(granny, 'stranger'));
    await assertFails(updateDoc(doc(granny, 'devices/child'), { 'deputies.granny': deputy(), managerUid: 'granny' }));
    await assertSucceeds(join(granny, 'granny'));
    await assertSucceeds(getDoc(doc(granny, 'devices/child')));
  });

  test('denetlenen kişi kendi telefonuna veya diğer cihazından vekil olamaz', async () => {
    await assertFails(join(child, 'child'));
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active', siblings: { tablet: 'Tablet' } }));
    await assertFails(join(env.authenticatedContext('tablet').firestore(), 'tablet'));
  });

  test('yöneticisi olmayan birinin daveti veya süresi geçmiş kod işe yaramaz', async () => {
    await seed(`invites/${INVITE}`, invite({ managerUid: 'stranger' }));
    await assertFails(join(granny, 'granny'));
    await seed(`invites/${INVITE}`, invite({ deviceIds: ['baska'] }));
    await assertFails(join(granny, 'granny'));
    await seed(`invites/${INVITE}`, invite({ createdAt: Timestamp.fromMillis(Date.now() - 11 * 60_000) }));
    await assertFails(join(granny, 'granny'));
  });

  test('istek yetkisi: süre verir, kuralları ve kilidi değiştiremez', async () => {
    await appoint(['REQUESTS']);
    await assertSucceeds(getDocs(collection(granny, 'devices/child/requests')));
    await assertSucceeds(updateDoc(at(granny, 'requests/sure'), decision));
    await assertFails(updateDoc(at(granny, 'requests/kural'), { ...decision, grantedMinutes: null }));
    await assertSucceeds(setDoc(at(granny, 'bonuses/b1'), {
      targetType: 'DEVICE', targetId: '', label: 'Telefon', minutes: 30, note: '', by: 'Büyükanne', at: serverTimestamp(),
    }));
    await assertFails(setDoc(at(granny, 'state/policy'), { json: '{}', updatedAt: serverTimestamp() }));
    await assertFails(setDoc(at(granny, 'state/control'), command({ lock })));
    await assertFails(getDoc(at(granny, 'usage/2027-01-04')));
    await assertFails(getDoc(at(granny, 'state/location')));
  });

  test('kural yetkisi: kuralları yazar ve kural önerisini cevaplar', async () => {
    await appoint(['RULES']);
    await assertSucceeds(setDoc(at(granny, 'state/policy'), { json: '{}', updatedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(at(granny, 'requests/kural'), { ...decision, grantedMinutes: null }));
    await assertFails(updateDoc(at(granny, 'requests/sure'), decision));
  });

  test('kilit yetkisi: komut verir ama konum soramaz ve acil çağrıyı görmüş sayılmaz', async () => {
    await appoint(['LOCK']);
    const ref = at(granny, 'state/control');
    await assertSucceeds(setDoc(ref, command({ lock }), { merge: true }));
    await assertSucceeds(setDoc(ref, command({ lock: null, blocks: '[]', ring: { id: 'r', sentAtMillis: 1 } }), { merge: true }));
    await assertFails(setDoc(ref, command({ locate: { id: 'l', sentAtMillis: 1 } }), { merge: true }));
    await assertFails(setDoc(ref, command({ sosSeen: 's' }), { merge: true }));
    await appoint(['LOCATION']);
    await assertSucceeds(setDoc(ref, command({ locate: { id: 'l', sentAtMillis: 1 } }), { merge: true }));
    await assertFails(setDoc(ref, command({ lock }), { merge: true }));
  });

  test('kendi telefonu kilitli olan vekil de başkasını kilitleyemez', async () => {
    await appoint(['LOCK']);
    await seed('devices/granny', device({ managerUid: 'child', protection: 'active' }));
    await seed('devices/granny/state/control', { lock });
    await assertFails(setDoc(at(granny, 'state/control'), command({ lock }), { merge: true }));
  });

  test('özet ve konum yetkisi yalnızca kendi alanını okutur', async () => {
    await seed('devices/child/state/location', { managerUid: 'parent', json: '{}', updatedAt: Timestamp.now() });
    await appoint(['REPORTS']);
    await assertSucceeds(getDoc(at(granny, 'usage/2027-01-04')));
    await assertFails(getDoc(at(granny, 'state/location')));
    await appoint(['LOCATION']);
    await assertSucceeds(getDoc(at(granny, 'state/location')));
    await assertFails(getDoc(at(granny, 'usage/2027-01-04')));
  });

  test('hiçbir vekil mesajları, olayları ve açma kodunun anahtarını göremez, denetimi bitiremez', async () => {
    await appoint(['REQUESTS', 'LOCK', 'RULES', 'REPORTS', 'LOCATION']);
    await seed('devices/child/messages/m1', { from: 'device', managerUid: 'parent', text: 'x', at: Timestamp.now() });
    for (const path of ['messages/m1', 'events/e1', 'state/secret']) await assertFails(getDoc(at(granny, path)));
    await assertFails(updateDoc(doc(granny, 'devices/child'), { releaseRequestedAt: serverTimestamp() }));
  });

  test('süresi dolan vekil hiçbir şey yapamaz', async () => {
    await appoint(['REQUESTS', 'LOCK', 'RULES', 'REPORTS', 'LOCATION'], { until: Timestamp.fromMillis(Date.now() - 1000) });
    await assertFails(getDoc(doc(granny, 'devices/child')));
    await assertFails(getDoc(at(granny, 'state/policy')));
    await assertFails(updateDoc(at(granny, 'requests/sure'), decision));
    await assertFails(setDoc(at(granny, 'state/control'), command({ lock }), { merge: true }));
  });

  test('yönetici vekili kaldırır, vekil kendisi ayrılır, denetlenen kişi kaldıramaz', async () => {
    await appoint(['REQUESTS']);
    await assertFails(updateDoc(doc(child, 'devices/child'), { deputies: {} }));
    await assertFails(updateDoc(doc(stranger, 'devices/child'), { deputies: {} }));
    await assertSucceeds(updateDoc(doc(granny, 'devices/child'), { deputies: {} }));
    await appoint(['REQUESTS']);
    await assertSucceeds(updateDoc(doc(parent, 'devices/child'), { deputies: {} }));
    await assertFails(getDoc(doc(granny, 'devices/child')));
  });

  test('yeni yönetici önceki dönemin vekillerini ve cihaz bağlarını devralmaz', async () => {
    await seed('devices/child', device({
      managerUid: 'parent', protection: 'released', deputies: { granny: deputy() }, siblings: { tablet: 'Tablet' },
    }));
    await seed(`pairings/${CODE}`, { deviceUid: 'child', deviceName: 'Telefon', createdAt: Timestamp.now() });
    await assertFails(updateDoc(doc(stranger, 'devices/child'), claim('stranger')));
    await assertSucceeds(updateDoc(doc(stranger, 'devices/child'), claim('stranger', { deputies: {}, siblings: {} })));
  });
});

describe('aynı kişinin cihazları', () => {
  let tablet;

  beforeEach(async () => {
    tablet = env.authenticatedContext('tablet').firestore();
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active', siblings: { tablet: 'Tablet' } }));
    await seed('devices/tablet', device({ managerUid: 'parent', protection: 'active', siblings: { child: 'Telefon' } }));
  });

  test('kardeş cihaz yalnızca kullanımı ve uygulama adlarını okur', async () => {
    await assertSucceeds(getDoc(doc(tablet, 'devices/child/usage/2027-01-04')));
    await assertSucceeds(getDoc(doc(tablet, 'devices/child/state/apps')));
    await assertFails(setDoc(doc(tablet, 'devices/child/usage/2027-01-04'), { json: '{}' }));
    await assertFails(setDoc(doc(tablet, 'devices/child/state/apps'), { json: '{}' }));
    for (const path of ['devices/child', 'devices/child/state/policy', 'devices/child/requests/r', 'devices/child/state/location']) {
      await assertFails(getDoc(doc(tablet, path)));
    }
    await assertFails(getDoc(doc(stranger, 'devices/child/usage/2027-01-04')));
    await assertFails(getDoc(doc(stranger, 'devices/child/state/apps')));
  });

  test('cihazları yalnızca yönetici bağlar ve ayırır', async () => {
    await assertFails(updateDoc(doc(child, 'devices/child'), { siblings: { stranger: 'X' } }));
    await assertFails(updateDoc(doc(parent, 'devices/child'), { siblings: { child: 'Kendisi' } }));
    await assertSucceeds(updateDoc(doc(parent, 'devices/child'), { siblings: {} }));
    await assertFails(getDoc(doc(tablet, 'devices/child/usage/2027-01-04')));
  });

  test('kural ve geçmiş iki cihaza birlikte yazılır', async () => {
    const batch = writeBatch(parent);
    for (const id of ['child', 'tablet']) {
      batch.set(doc(parent, `devices/${id}/state/policy`), { json: '{}', updatedAt: serverTimestamp() });
      batch.set(doc(parent, `devices/${id}/changes/c1`), {
        managerUid: 'parent', byUid: 'parent', byName: 'Ayşe', title: 'Kurallar değişti', lines: ['x'], before: '{}', at: serverTimestamp(),
      });
    }
    await assertSucceeds(batch.commit());
  });
});

describe('değişiklik geçmişi', () => {
  const change = (over = {}) => ({
    managerUid: 'parent', byUid: 'parent', byName: 'Ayşe', title: 'Kurallar değişti', lines: ['Kamera: açık → kapalı'], before: '{}',
    at: serverTimestamp(), ...over,
  });
  const path = (id) => `devices/child/changes/${id}`;
  const list = (db) => getDocs(query(collection(db, 'devices/child/changes'), where('managerUid', '==', 'parent')));

  beforeEach(async () => {
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active' }));
    await seed(path('ilk'), change({ at: Timestamp.now() }));
  });

  test('yönetici yazar, iki taraf okur, kimse değiştiremez', async () => {
    await assertSucceeds(setDoc(doc(parent, path('c1')), change()));
    assert.equal((await assertSucceeds(list(child))).size, 2);
    assert.equal((await assertSucceeds(list(parent))).size, 2);
    await assertFails(list(stranger));
    await assertFails(setDoc(doc(child, path('c2')), change({ byUid: 'child' })));
    await assertFails(updateDoc(doc(parent, path('c1')), { title: 'başka' }));
    await assertFails(deleteDoc(doc(parent, path('c1'))));
    await assertFails(deleteDoc(doc(child, path('c1'))));
  });

  test('başkası adına veya geçmiş tarihle yazılamaz', async () => {
    await assertFails(setDoc(doc(parent, path('c1')), change({ byUid: 'child' })));
    await assertFails(setDoc(doc(parent, path('c1')), change({ at: Timestamp.fromMillis(1) })));
  });

  test('vekilin değişikliği kendi adıyla yazılır', async () => {
    const granny = env.authenticatedContext('granny').firestore();
    const until = Timestamp.fromMillis(Date.now() + 3_600_000);
    await seed('devices/child', device({ managerUid: 'parent', protection: 'active', deputies: { granny: { name: 'Büyükanne', can: ['LOCATION'], until, code: 'x' } } }));
    await assertSucceeds(setDoc(doc(granny, path('v1')), change({ byUid: 'granny', byName: 'Büyükanne' })));
    await assertFails(setDoc(doc(granny, path('v2')), change()));
    await assertFails(setDoc(doc(granny, path('v3')), change({ byUid: 'granny' })));
    await assertFails(getDoc(doc(granny, path('ilk'))));
  });

  test('sonraki yönetici önceki dönemi göremez, 30 günden eskiler silinebilir', async () => {
    await seed(path('eski'), change({ at: Timestamp.fromMillis(Date.now() - 31 * 86_400_000) }));
    await assertSucceeds(deleteDoc(doc(parent, path('eski'))));
    await seed('devices/child', device({ managerUid: 'stranger', protection: 'active' }));
    await assertFails(getDoc(doc(stranger, path('ilk'))));
    await assertFails(list(stranger));
  });
});

describe('kayıtların silinmesi', () => {
  const DAY = 86_400_000;
  const ago = (days) => Timestamp.fromMillis(Date.now() - days * DAY);
  const RECORDS = {
    'state/policy': { json: '{}', updatedAt: ago(1) },
    'state/control': { lock: null, updatedAt: ago(1) },
    'state/secret': { secret: 'x', updatedAt: ago(1) },
    'state/apps': { json: '{}', updatedAt: ago(1) },
    'state/location': { managerUid: 'parent', json: '{}', updatedAt: ago(1) },
    'routes/2026-12-22': { managerUid: 'parent', json: '{}', updatedAt: ago(1) },
    'usage/2026-12-22': { json: '{}', updatedAt: ago(1) },
    'requests/r1': request(),
    'photos/r1': { managerUid: 'parent', jpeg: Bytes.fromUint8Array(new Uint8Array(3)), at: ago(1) },
    'bonuses/b1': { targetType: 'DEVICE', targetId: '', label: '', minutes: 5, note: '', by: 'Ayşe', at: ago(1) },
    'messages/m1': { from: 'device', managerUid: 'parent', text: 'merhaba', at: ago(1) },
    'changes/c1': { managerUid: 'parent', byUid: 'parent', byName: 'Ayşe', title: 'x', lines: [], before: '{}', at: ago(1) },
    'events/e1': { type: 'ADB_RELEASE', at: Date.now() - DAY, detail: '' },
  };
  const path = (record) => `devices/child/${record}`;

  /** Uygulama gibi: kayıtlar ve telefonun belgesi tek seferde. */
  function eraseAll(db) {
    const batch = writeBatch(db);
    for (const record of Object.keys(RECORDS)) batch.delete(doc(db, path(record)));
    batch.delete(doc(db, 'devices/child'));
    return batch.commit();
  }
  const setUp = async (over) => {
    if (over) await seed('devices/child', device({ managerUid: 'parent', protection: 'active', ...over }));
    for (const [record, data] of Object.entries(RECORDS)) await seed(path(record), data);
  };

  test('denetim sürerken kimse silemez', async () => {
    await setUp({});
    for (const db of [child, parent, stranger]) {
      await assertFails(eraseAll(db));
      await assertFails(deleteDoc(doc(db, 'devices/child')));
      for (const record of ['state/policy', 'usage/2026-12-22', 'requests/r1', 'bonuses/b1', 'messages/m1', 'changes/c1', 'events/e1']) {
        await assertFails(deleteDoc(doc(db, path(record))));
      }
    }
  });

  test('telefon serbest kalınca yalnızca yöneticisi hepsini siler', async () => {
    await setUp({ protection: 'released' });
    await assertFails(eraseAll(stranger));
    // Telefon, ADB çıkışını yöneticisi görmeden silememeli.
    await assertFails(eraseAll(child));
    for (const name of ['usage', 'requests', 'bonuses', 'events']) await assertSucceeds(getDocs(collection(parent, path(name))));
    for (const name of ['messages', 'changes', 'routes', 'photos']) {
      const own = await assertSucceeds(getDocs(query(collection(parent, path(name)), where('managerUid', '==', 'parent'))));
      assert.equal(own.size, 1, name);
    }
    await assertSucceeds(eraseAll(parent));
  });

  test('önceki dönemin konumu silme bahanesiyle de okunamaz', async () => {
    await setUp({ managerUid: 'stranger', protection: 'released' });
    for (const name of ['routes', 'photos', 'messages', 'changes']) {
      await assertFails(getDocs(collection(stranger, path(name))));
      await assertFails(getDocs(query(collection(stranger, path(name)), where('managerUid', '==', 'parent'))));
    }
  });

  test('bitirme isteğine bir gündür cevap vermeyen telefon silinebilir', async () => {
    await setUp({ releaseRequestedAt: ago(2), lastSeenAt: ago(0.5) });
    await assertFails(eraseAll(parent));
    await setUp({ releaseRequestedAt: null, lastSeenAt: ago(5) });
    await assertFails(eraseAll(parent));
    await setUp({ releaseRequestedAt: ago(2), lastSeenAt: ago(1.1) });
    await assertFails(eraseAll(child));
    await assertSucceeds(eraseAll(parent));
  });

  test('yöneticisi kalmayan veya belgesi silinmiş telefon kendi kayıtlarını siler', async () => {
    await setUp({ managerUid: null, protection: 'released' });
    await assertFails(eraseAll(parent));
    await assertSucceeds(eraseAll(child));
    await setUp(null);
    await assertFails(eraseAll(parent));
    for (const record of Object.keys(RECORDS)) await assertSucceeds(deleteDoc(doc(child, path(record))));
  });

  test('telefon 90 günden eskileri ve önceki dönemin yazışmalarını siler', async () => {
    await setUp({});
    const old = {
      'usage/2026-09-01': { ...RECORDS['usage/2026-12-22'], updatedAt: ago(91) },
      'requests/eski': request({ createdAt: Date.now() - 91 * DAY }),
      'bonuses/eski': { ...RECORDS['bonuses/b1'], at: ago(91) },
      'events/eski': { ...RECORDS['events/e1'], at: Date.now() - 91 * DAY },
      'messages/onceki': { ...RECORDS['messages/m1'], managerUid: 'stranger' },
      'changes/onceki': { ...RECORDS['changes/c1'], managerUid: 'stranger' },
    };
    for (const [record, data] of Object.entries(old)) {
      await seed(path(record), data);
      await assertFails(deleteDoc(doc(parent, path(record))));
      await assertSucceeds(deleteDoc(doc(child, path(record))));
    }
  });
});
