#!/usr/bin/env node
// Play sürümünün gizli ayarları tek satırda taşınır: Firebase ayarı, yükleme anahtarı ve anahtarın şifresi.
//
//   node araclar/play-ayarlari.mjs paketle KLASÖR     satırı yazar (araclar/play-kurulum.sh çağırır)
//   PLAY_AYARLARI=... node araclar/play-ayarlari.mjs ac    dosyaları derlemenin beklediği yerlere koyar
import { readFileSync, writeFileSync } from 'node:fs';

const file = (path) => new URL(`../${path}`, import.meta.url);
const FIREBASE = file('app/src/play/google-services.json');
const secret = { mode: 0o600 };

const commands = {
  paketle(folder) {
    const settings = {
      firebase: JSON.parse(readFileSync(FIREBASE, 'utf8')),
      anahtar: readFileSync(`${folder}/yukleme.jks`, 'base64'),
      sifre: readFileSync(`${folder}/sifre`, 'utf8'),
    };
    console.log(Buffer.from(JSON.stringify(settings)).toString('base64'));
  },
  ac() {
    let settings;
    try {
      settings = JSON.parse(Buffer.from(process.env.PLAY_AYARLARI ?? '', 'base64').toString('utf8'));
    } catch {
      console.error('PLAY_AYARLARI eksik veya yarım kopyalanmış. docs/play.md > Firebase ve imza bölümüne bak.');
      process.exit(1);
    }
    writeFileSync(FIREBASE, JSON.stringify(settings.firebase), secret);
    writeFileSync(file('play-yukleme.jks'), Buffer.from(settings.anahtar, 'base64'), secret);
    writeFileSync(file('play-keystore.properties'), `storeFile=play-yukleme.jks\nstorePassword=${settings.sifre}\nkeyAlias=yukleme\n`, secret);
  },
};

const command = commands[process.argv[2]];
if (!command) {
  console.error('Kullanım: node araclar/play-ayarlari.mjs paketle KLASÖR | ac');
  process.exit(2);
}
command(...process.argv.slice(3));
