#!/usr/bin/env bash
# Firebase projesini baştan sona kurar. Google girişini sen yaparsın, gerisi kendiliğinden olur:
# proje, Android uygulaması, app/google-services.json, veritabanı, anonim giriş ve güvenlik kuralları.
# Yarıda kalırsa yeniden çalıştırılabilir; biten adımlar tekrarlanmaz. Kart bağlanmaz.
#
# Kullanım: ./araclar/firebase.sh [proje-kimliği]
# Google Play sürümünün ayrı projesi için bunu değil, araclar/play-kurulum.sh'yi çalıştır.
set -euo pipefail

KOK=$(cd "$(dirname "$0")/.." && pwd)
if [[ ${SURUM:-aile} == play ]]; then
    PAKET=io.github.mrcan321.dijitalsaglik.ebeveyn
    AD="Dijital Saglik Ebeveyn"
    ON_EK=dijital-saglik-ebeveyn
    AYAR=$KOK/app/src/play/google-services.json
    SECILEN=$KOK/firebase/.firebaserc.play
else
    PAKET=io.github.mrcan321.dijitalsaglik
    AD="Dijital Saglik"
    ON_EK=dijital-saglik
    AYAR=$KOK/app/google-services.json
    SECILEN=$KOK/firebase/.firebaserc
fi
cd "$KOK/firebase"

command -v npm >/dev/null || { echo "Node.js bulunamadı, önce onu kur (sürüm 20 veya üstü)." >&2; exit 1; }
[[ -d node_modules ]] || npm ci

firebase() { npx --no-install firebase "$@"; }

# JSON'u okur: oku '<ifade>' ; ifade içinde veri "v" adıyla durur.
oku() { node -e "const v = JSON.parse(require('fs').readFileSync(0, 'utf8')); console.log(($1) ?? '')"; }

projeler() { firebase projects:list --json 2>/dev/null; }

# Cloud Shell gibi yerlerde araç, ortamın kendi hesabını da kullanabiliyor; onun Firebase'e yetmesi garanti değil.
girisli() { [[ -n ${FIREBASE_TOKEN:-} || -n $(firebase login:list --json 2>/dev/null | oku 'v.result?.length || ""') ]]; }

if ! girisli || ! liste=$(projeler); then
    echo "Google hesabınla giriş yap. Çıkan bağlantıyı tarayıcıda aç, verilen kodu buraya yapıştır."
    firebase login --no-localhost --reauth
    liste=$(projeler) || { echo "Firebase'e ulaşılamadı. İnternet bağlantını kontrol edip yeniden dene." >&2; exit 1; }
fi

onceki=""
[[ -f $SECILEN ]] && onceki=$(oku 'v.projects?.default' <"$SECILEN")
kurulu=""
[[ -f $AYAR ]] && kurulu=$(oku 'v.project_info?.project_id' <"$AYAR")
proje=${1:-${onceki:-$kurulu}}
# Proje kimliği bütün dünyada tek olmalı.
[[ -n $proje ]] || proje=$ON_EK-$(node -p 'require("crypto").randomBytes(3).toString("hex")')
if [[ -n $kurulu && $kurulu != "$proje" ]]; then
    echo "${AYAR#"$KOK"/} başka bir projeye ait: $kurulu. Onu değiştirmek istiyorsan önce dosyayı sil." >&2
    exit 1
fi
# Yarıda kalırsa aynı projeyle devam edilsin.
printf '{ "projects": { "default": "%s" } }\n' "$proje" >"$SECILEN"

if [[ $(oku "v.result.some((it) => it.projectId === '$proje')" <<<"$liste") == true ]]; then
    echo "Proje var: $proje"
else
    echo "Proje açılıyor: $proje"
    # Önceki denemede Google Cloud projesi açılmış, Firebase eklenmemiş olabilir.
    firebase projects:create "$proje" --display-name "$AD" --non-interactive ||
        firebase projects:addfirebase "$proje" --non-interactive || {
        echo "Proje açılamadı. Bu hesapla ilk projense iki sayfada da şartları kabul et, sonra komutu yeniden çalıştır:" >&2
        echo "  https://console.cloud.google.com" >&2
        echo "  https://console.firebase.google.com/?forceCheckTos=true" >&2
        exit 1
    }
fi

uygulama() { firebase apps:list ANDROID --project "$proje" --json 2>/dev/null | oku "v.result.find((it) => it.packageName === '$PAKET')?.appId"; }
kimlik=$(uygulama)
if [[ -z $kimlik ]]; then
    firebase apps:create ANDROID "$AD" --package-name "$PAKET" --project "$proje" --non-interactive
    kimlik=$(uygulama)
fi

if [[ ! -f $AYAR ]]; then
    firebase apps:sdkconfig ANDROID "$kimlik" --project "$proje" --out "$AYAR" --non-interactive
fi

# Veritabanı yoksa firebase.json'daki bölgede açılır.
# Google yeni projede yetkiyi birkaç dakika geç tanıyabiliyor.
for kez in 1 2 3 4 5 6; do
    firebase deploy --only firestore:rules,auth --project "$proje" --non-interactive && break
    [[ $kez != 6 ]] || { echo "Kurallar yüklenemedi. Birkaç dakika sonra komutu yeniden çalıştır, kaldığı yerden sürer." >&2; exit 1; }
    echo "Olmadı, birazdan yeniden denenecek..." >&2
    sleep "${BEKLEME:-20}"
done

echo
echo "Firebase hazır: $proje"
[[ $PAKET == *.ebeveyn ]] || echo "Ayar dosyası: app/google-services.json. APK için README.md, 2. bölümle devam et."
