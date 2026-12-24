// Karşı telefonun yerine geçer: aynı güvenlik kurallarıyla, istemci olarak bağlanır.
import { createHmac } from 'node:crypto';
import { initializeApp } from 'firebase/app';
import { connectAuthEmulator, getAuth, signInAnonymously } from 'firebase/auth';
import {
  collection, connectFirestoreEmulator, doc, getDoc, getDocs, getFirestore, query, serverTimestamp, setDoc, terminate, updateDoc, where,
} from 'firebase/firestore';

class Peer {
  static async signIn() {
    const app = initializeApp({ projectId: 'demo-dijital-saglik', apiKey: 'demo' }, this.name);
    const auth = getAuth(app);
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    const db = getFirestore(app);
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
    const { user } = await signInAnonymously(auth);
    return new this(db, user.uid);
  }

  constructor(db, uid) {
    this.db = db;
    this.uid = uid;
  }

  close() {
    return terminate(this.db);
  }
}

/** Denetlenen telefon; uygulamanın yönetici tarafını sınamak için. */
export class Child extends Peer {
  /** @returns eşleşme kodu */
  async createCode() {
    await setDoc(doc(this.db, 'devices', this.uid), {
      name: 'Elif', managerUid: null, managerName: null, protection: 'setup', lastSeenAt: serverTimestamp(),
      appVersion: 1, usageAccess: true, releaseRequestedAt: null, consent: 2,
    });
    const code = 'ABCD2345';
    await setDoc(doc(this.db, 'pairings', code), { deviceUid: this.uid, deviceName: 'Elif', createdAt: serverTimestamp() });
    return code;
  }

  report(fields) {
    return updateDoc(doc(this.db, 'devices', this.uid), { ...fields, lastSeenAt: serverTimestamp() });
  }

  write(path, data) {
    return setDoc(doc(this.db, `devices/${this.uid}/${path}`), data);
  }

  async read(path = '') {
    return (await getDoc(doc(this.db, `devices/${this.uid}/${path}`.replace(/\/$/, '')))).data();
  }
}

export class Manager extends Peer {

  async pair(code) {
    const { deviceUid } = (await getDoc(doc(this.db, 'pairings', code))).data();
    this.device = deviceUid;
    await updateDoc(doc(this.db, 'devices', deviceUid), {
      managerUid: this.uid, managerName: 'Ayşe', pairingCode: code, pairedAt: serverTimestamp(), protection: 'setup', releaseRequestedAt: null,
    });
    await this.policy({});
  }

  async status() {
    return (await getDoc(doc(this.db, 'devices', this.device))).data();
  }

  /** Telefonun son bildirdiği konum. */
  async location() {
    const data = (await getDoc(doc(this.db, `devices/${this.device}/state/location`))).data();
    return data && JSON.parse(data.json);
  }

  policy(rules) {
    return setDoc(doc(this.db, `devices/${this.device}/state/policy`), { json: JSON.stringify(rules), updatedAt: serverTimestamp() });
  }

  command(fields) {
    return setDoc(doc(this.db, `devices/${this.device}/state/control`), { ...fields, updatedAt: serverTimestamp() }, { merge: true });
  }

  /** @returns kilidin kimliği */
  async lock(note = '') {
    const now = Date.now();
    const id = `kilit-${now}`;
    await this.command({ lock: { id, sentAtMillis: now, startsAtMillis: now, untilMillis: null, note } });
    return id;
  }

  /** Yöneticinin telefonda okuyacağı açma kodu. Hesabı uygulamadan ayrı yazıldı: core/OfflineCode.kt */
  async unlockCode() {
    const { secret } = (await getDoc(doc(this.db, `devices/${this.device}/state/secret`))).data();
    const hash = createHmac('sha256', Buffer.from(secret, 'base64')).update(`${Math.floor(Date.now() / 300_000)}:0`).digest();
    return `${(hash.readUInt32BE(hash.at(-1) & 0xf) & 0x7fffffff) % 1_000_000}`.padStart(6, '0');
  }

  release() {
    return updateDoc(doc(this.db, 'devices', this.device), { releaseRequestedAt: serverTimestamp() });
  }

  /** Kullanım kaydı olan günler. */
  async usageDays() {
    return (await getDocs(collection(this.db, `devices/${this.device}/usage`))).docs.map((it) => it.id).sort();
  }

  async requests() {
    return (await getDocs(collection(this.db, `devices/${this.device}/requests`))).docs.map((it) => ({ ...it.data(), id: it.id }));
  }

  deny(requestId) {
    return updateDoc(doc(this.db, `devices/${this.device}/requests/${requestId}`), { status: 'DENIED', decidedAt: serverTimestamp(), decidedBy: 'Ayşe' });
  }

  /** @param granted verilen süre veya hak: `{ grantedMinutes }` ya da `{ grantedOpenings }` */
  approve(requestId, granted) {
    return updateDoc(doc(this.db, `devices/${this.device}/requests/${requestId}`), {
      status: 'APPROVED', ...granted, decidedAt: serverTimestamp(), decidedBy: 'Ayşe',
    });
  }

  /** İstenmeden verilen süre. */
  bonus(packageName, minutes) {
    return setDoc(doc(this.db, `devices/${this.device}/bonuses/bonus-${Date.now()}`), {
      targetType: 'APP', targetId: packageName, label: packageName, minutes, note: '', by: 'Ayşe', at: serverTimestamp(),
    });
  }

  /** "Şimdilik kapat". Boş liste hepsini açar. */
  closeApps(...packages) {
    const now = Date.now();
    return this.command({
      blocks: JSON.stringify(packages.map((id) => ({ id: `kapat-${now}-${id}`, target: { type: 'APP', id }, label: id, sentAtMillis: now }))),
    });
  }

  /** @returns görevin fotoğrafı, JPEG olarak */
  async photo(requestId) {
    return (await getDoc(doc(this.db, `devices/${this.device}/photos/${requestId}`))).data()?.jpeg.toUint8Array();
  }

  async messages() {
    const mine = query(collection(this.db, `devices/${this.device}/messages`), where('managerUid', '==', this.uid));
    return (await getDocs(mine)).docs.map((it) => it.data().text);
  }

  async events() {
    return (await getDocs(collection(this.db, `devices/${this.device}/events`))).docs.map((it) => it.data().type);
  }
}
