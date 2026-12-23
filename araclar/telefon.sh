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
  acil-cikis   Uygulama bozulduysa: kilitleri ayrı bir süreçten açar, yetkiyi kaldırır.
YARDIM
}

apk_yolu() {
    local apk=${1:-$APK_VARSAYILAN}
    [[ -f $apk ]] || { echo "APK yok: $apk. GitHub'dan indirip yerini komutun sonuna yaz (README.md, 2. bölüm)." >&2; exit 1; }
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

# Android hesap listesini gecikmeli günceller: hesaplar yeni silindiyse veya telefon yeni açıldıysa
# hesap kalmadığı halde "hesap var" diyebilir. Bir süre yeniden denenir.
yetki_ver() {
    local cikti deneme
    for deneme in $(seq 12); do
        if cikti=$("$ADB" shell dpm set-device-owner "$YONETICI" 2>&1); then echo "$cikti"; return; fi
        [[ $cikti == *"already some accounts"* ]] || break
        if [[ $deneme == 1 ]]; then echo "Android hesapların silindiğini henüz görmedi, bekleniyor…"; fi
        sleep 5
    done
    echo "$cikti" >&2
    if [[ $cikti == *"already some accounts"* ]]; then
        echo "Telefonu yeniden başlat, bir dakika bekle ve komutu yeniden çalıştır." >&2
    fi
    return 1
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
    if ! yetkili_mi; then yetki_ver; fi
    # Süre ölçümü için gereken izin; elle açmak gerekmesin.
    "$ADB" shell appops set "$PAKET" android:get_usage_stats allow
    modlara_izin_ver
    # Kilit ve mesajlar telefon boştayken de gecikmeden gelsin.
    "$ADB" shell dumpsys deviceidle whitelist "+$PAKET" >/dev/null
    "$ADB" shell am start -n "$PAKET/.ui.MainActivity" >/dev/null
    echo "Kurulum tamam. Telefondaki kodu yöneticinin telefonuna yaz, sonra hesaplarını geri ekle."
}

# Bildirim sessizliği ve renksiz ekran "Rahatsız Etme" erişimi ister; Device Owner'a kendiliğinden verilmez.
modlara_izin_ver() {
    "$ADB" shell cmd notification allow_dnd "$PAKET" >/dev/null
}

# Yönetici uygulama yüklemeyi kapattıysa adb install da reddedilir; uygulamadan kısa süreliğine izin istenir.
guncelle() {
    local apk; apk=$(apk_yolu "${1:-}")
    if yetkili_mi; then "$ADB" shell am broadcast -n "$PAKET/.AllowUpdateReceiver" >/dev/null || true; fi
    "$ADB" install -r -t "$apk"
    if yetkili_mi; then modlara_izin_ver; fi
}

durum() {
    echo "Device Owner:"; "$ADB" shell dpm list-owners
    echo "Kilitli uygulamalar:"; kilitliler | sed 's/^/  /'
}

cikis() {
    "$ADB" shell am broadcast -n "$PAKET/.ReleaseReceiver"
    durum
    if yetkili_mi; then
        echo "Normal çıkış tamamlanmadı, uygulama bozuk olabilir. Şunu çalıştır: $0 acil-cikis" >&2
        exit 1
    fi
}

# Sıra önemli: "dpm remove-active-admin" kilitli uygulamaları açmaz ve ondan sonra açacak yetki kalmaz.
acil_cikis() {
    "$ADB" shell am broadcast -n "$PAKET/.RescueReceiver" || true
    if yetkili_mi; then
        local kalan; kalan=$(kilitliler)
        if [[ -n $kalan && ${1:-} != --zorla ]]; then
            echo "Kurtarma cevap vermedi ve şu uygulamalar hâlâ kilitli:"
            echo "$kalan" | sed 's/^/  /'
            echo "Yetki şimdi kaldırılırsa bunlar kilitli kalır. Önce çalışan bir sürüm yükleyip yeniden dene:"
            echo "  $0 guncelle calisan-surum.apk && $0 acil-cikis"
            echo "Yine de yetkiyi kaldırmak için: $0 acil-cikis --zorla"
            exit 1
        fi
        "$ADB" shell dpm remove-active-admin "$YONETICI"
    fi
    durum
}

case ${1:-} in
    hesaplar) hesaplar ;;
    kur) kur "${2:-}" ;;
    guncelle) guncelle "${2:-}" ;;
    durum) durum ;;
    cikis) cikis ;;
    acil-cikis) acil_cikis "${2:-}" ;;
    *) kullanim; [[ -z ${1:-} ]] || exit 1 ;;
esac
