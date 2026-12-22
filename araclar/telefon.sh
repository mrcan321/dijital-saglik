#!/usr/bin/env bash
# Denetlenen telefonla ilgili bütün ADB işleri.
# WSL'de Linux adb telefonu göremezse Windows'taki kullanılabilir: ADB=adb.exe ./araclar/telefon.sh durum
set -euo pipefail

PAKET=io.github.mrcan321.dijitalsaglik
YONETICI=$PAKET/.AdminReceiver
KOK=$(cd "$(dirname "$0")/.." && pwd)
APK_VARSAYILAN=$KOK/app/build/outputs/apk/denetlenen/debug/app-denetlenen-debug.apk

if [[ -z ${ADB:-} ]]; then
    if command -v adb >/dev/null; then ADB=adb
    elif command -v adb.exe >/dev/null; then ADB=adb.exe
    else echo "adb bulunamadı. Kur veya ADB=/yol/adb ile yerini göster." >&2; exit 1
    fi
fi

kullanim() {
    cat <<YARDIM
Kullanım: $0 <komut>

  hesaplar     Telefonda kalan hesapları gösterir. Kurulumdan önce boş olmalı.
  kur [apk]    Uygulamayı kurar ve Device Owner yapar.
  guncelle [apk]  Yeni sürümü ayarları silmeden yükler.
  durum        Yetkinin ve kilitli uygulamaların durumunu gösterir.
  cikis        Normal çıkış: yöneticiye haber verir, bütün kısıtlamaları kaldırır.
  acil-cikis   Uygulama bozulduysa: yetkiyi doğrudan sistemden kaldırır.
YARDIM
}

apk_yolu() {
    local apk=${1:-$APK_VARSAYILAN}
    [[ -f $apk ]] || { echo "APK yok: $apk. Önce ./gradlew :app:assembleDenetlenenDebug çalıştır." >&2; exit 1; }
    # Windows'taki adb.exe, Linux yolunu anlamaz.
    if [[ $ADB == *.exe ]]; then wslpath -w "$apk"; else echo "$apk"; fi
}

hesaplar() {
    "$ADB" shell dumpsys account | tr -d '\r' | grep -E '^ *Account \{' | sort -u || true
}

kilitliler() {
    "$ADB" shell dumpsys package packages | tr -d '\r' |
        awk '/^  Package \[/ { gsub(/[][]/, "", $2); paket = $2 } / suspended=true/ { print paket }' | sort -u
}

yetkili_mi() {
    "$ADB" shell dpm list-owners | tr -d '\r' | grep -q "$PAKET"
}

kur() {
    local apk; apk=$(apk_yolu "${1:-}")
    local kalan; kalan=$(hesaplar)
    if [[ -n $kalan ]] && ! yetkili_mi; then
        echo "Telefonda hâlâ hesap var. Ayarlar > Hesaplar bölümünden kaldır, kurulumdan sonra geri ekle:"
        echo "$kalan"
        exit 1
    fi
    "$ADB" install -r -t "$apk"
    if ! yetkili_mi; then "$ADB" shell dpm set-device-owner "$YONETICI"; fi
    # Süre ölçümü için gereken izin; elle açmak gerekmesin.
    "$ADB" shell appops set "$PAKET" android:get_usage_stats allow
    "$ADB" shell am start -n "$PAKET/.ui.MainActivity" >/dev/null
    echo "Kurulum tamam. Telefondaki kodu yöneticinin telefonuna yaz, sonra hesaplarını geri ekle."
}

durum() {
    echo "Device Owner:"; "$ADB" shell dpm list-owners
    echo "Kilitli uygulamalar:"; kilitliler | sed 's/^/  /'
}

cikis() {
    "$ADB" shell am broadcast --receiver-foreground -n "$PAKET/.ReleaseReceiver"
    durum
}

acil_cikis() {
    "$ADB" shell dpm remove-active-admin "$YONETICI"
    durum
}

case ${1:-} in
    hesaplar) hesaplar ;;
    kur) kur "${2:-}" ;;
    guncelle) "$ADB" install -r -t "$(apk_yolu "${2:-}")" ;;
    durum) durum ;;
    cikis) cikis ;;
    acil-cikis) acil_cikis ;;
    *) kullanim; [[ -z ${1:-} ]] || exit 1 ;;
esac
