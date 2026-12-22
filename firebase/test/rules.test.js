import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  collection, deleteDoc, doc, documentId, getDoc, getDocs, query, serverTimestamp, setDoc, Timestamp, updateDoc, where,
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

  test('karşılıklı yönetim: iki kişi birbirini yönetebilir', async () => {
    await seed('devices/parent', device({ managerUid: 'child', protection: 'active' }));
    await assertSucceeds(setDoc(doc(child, 'devices/parent/state/policy'), policy));
    await assertSucceeds(setDoc(doc(parent, 'devices/child/state/policy'), policy));
    await assertFails(setDoc(doc(parent, 'devices/parent/state/policy'), policy));
  });
});
