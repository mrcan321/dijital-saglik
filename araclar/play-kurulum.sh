#!/usr/bin/env bash
# Google Play sürümünün ihtiyaç duyduğu iki şeyi hazırlar: ayrı Firebase projesi ve yükleme anahtarı.
# Tarayıcıdaki Google Cloud Shell'de bir kez çalıştırılır: https://shell.cloud.google.com
# Yarıda kalırsa yeniden çalıştırılabilir; var olan proje ve anahtar korunur. Kart bağlanmaz.
#
# Sonuç, GitHub'a PLAY_AYARLARI adıyla eklenecek tek satırlık bir dosyadır. İçindekiler ekrana yazılmaz.
#
# Kullanım: ./araclar/play-kurulum.sh [proje-kimliği]
set -euo pipefail
umask 077

KOK=$(cd "$(dirname "$0")/.." && pwd)
KASA=$HOME/dijital-saglik-play
DOSYA=$HOME/PLAY_AYARLARI.txt
command -v keytool >/dev/null || { echo "keytool yok. Bu betiği https://shell.cloud.google.com içinde çalıştır." >&2; exit 1; }

SURUM=play "$KOK/araclar/firebase.sh" "$@"

mkdir -p "$KASA"
if [[ ! -f $KASA/yukleme.jks ]]; then
    echo "Yükleme anahtarı üretiliyor..."
    rm -f "$KASA/yeni.jks"
    od -An -N24 -tx1 /dev/urandom | tr -d ' \n' >"$KASA/sifre"
    keytool -genkeypair -keystore "$KASA/yeni.jks" -storetype PKCS12 -storepass:file "$KASA/sifre" \
        -alias yukleme -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Dijital Saglik" 2>/dev/null
    mv "$KASA/yeni.jks" "$KASA/yukleme.jks"
fi
node "$KOK/araclar/play-ayarlari.mjs" paketle "$KASA" >"$DOSYA"

cat <<SON

Her şey hazır. Şimdi:

1. PLAY_AYARLARI.txt bilgisayarına inecek; çıkan pencerede indirmeyi onayla. Pencere çıkmazsa şunu yaz:
     cloudshell download ~/PLAY_AYARLARI.txt
2. Dosyayı aç, içindeki tek satırı kopyala ve GitHub'a PLAY_AYARLARI adıyla ekle:
     https://github.com/mrcan321/dijital-saglik/settings/secrets/actions/new

Dosyayı sakla ve kimseye gönderme, sohbete de yapıştırma. Bu ekranda gizli bir şey yok, onu gönderebilirsin.
SON
if command -v cloudshell >/dev/null; then cloudshell download "$DOSYA" || true; fi
