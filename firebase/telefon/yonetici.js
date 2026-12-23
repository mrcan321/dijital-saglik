// Yönetici telefonunun yerine geçer: aynı güvenlik kurallarıyla, istemci olarak bağlanır.
import { initializeApp } from 'firebase/app';
import { connectAuthEmulator, getAuth, signInAnonymously } from 'firebase/auth';
import {
  collection, connectFirestoreEmulator, doc, getDoc, getDocs, getFirestore, serverTimestamp, setDoc, terminate, updateDoc,
} from 'firebase/firestore';

export class Manager {
  static async signIn() {
    const app = initializeApp({ projectId: 'demo-dijital-saglik', apiKey: 'demo' });
    const auth = getAuth(app);
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    const db = getFirestore(app);
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
    const { user } = await signInAnonymously(auth);
    return new Manager(db, user.uid);
  }

  constructor(db, uid) {
    this.db = db;
    this.uid = uid;
  }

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

  release() {
    return updateDoc(doc(this.db, 'devices', this.device), { releaseRequestedAt: serverTimestamp() });
  }

  async events() {
    return (await getDocs(collection(this.db, `devices/${this.device}/events`))).docs.map((it) => it.data().type);
  }

  close() {
    return terminate(this.db);
  }
}
