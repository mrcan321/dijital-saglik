#!/usr/bin/env bash
# Telefon testleri için Android emülatörü kurar ve açar. İçinde Telefon, Mesajlar, Haritalar, Ayarlar ve Chrome vardır.
#   ./araclar/emulator.sh [API] [KAPI]    varsayılan 35 (Android 15) ve 5554. İkinci telefon için ayrı bir kapı ver.
# ANDROID_HOME ayarlı olmalı. İlk seferde yaklaşık 2 GB indirir.
set -euo pipefail

: "${ANDROID_HOME:?ANDROID_HOME ayarlı değil}"
API=${1:-35}
KAPI=${2:-5554}
export ANDROID_SERIAL=emulator-$KAPI
IMAJ="system-images;android-$API;google_apis;x86_64"
AD=dijital-saglik-$API
[[ $KAPI == 5554 ]] || AD+=-$KAPI
ARACLAR=$(ls -d "$ANDROID_HOME"/cmdline-tools/*/bin | sort | tail -1)
export PATH=$PATH:$ARACLAR:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator
GUNLUK=${TMPDIR:-/tmp}/dijital-saglik-emulator-$KAPI.log

(yes || true) | sdkmanager --install platform-tools emulator "$IMAJ" >/dev/null
if ! avdmanager list avd -c | grep -qx "$AD"; then
    echo no | avdmanager create avd -n "$AD" -k "$IMAJ" -d pixel_6 >/dev/null
fi

acildi() { [[ $(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; }
# Telefon bilgisayara 10.0.2.2 adresinden ulaşır. ADB sunucusu orada hep dinlediği için onunla sınanır.
baglandi() { timeout 10 adb shell 'nc -w 3 10.0.2.2 5037 </dev/null' >/dev/null 2>&1; }
bekle() {
    local kez=$1; shift
    for _ in $(seq "$kez"); do "$@" && return; sleep 2; done
    return 1
}

# Emülatör ara sıra ağsız açılıyor ve kendiliğinden düzelmiyor, o zaman bir kez daha açılır.
for deneme in 1 2; do
    nohup emulator -avd "$AD" -port "$KAPI" -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect \
        -camera-back emulated -camera-front emulated \
        -memory 4096 -cores 4 >"$GUNLUK" 2>&1 &
    emulator=$!
    echo "Açılıyor, günlük: $GUNLUK"
    if ! bekle 150 acildi; then sorun="Emülatör açılmadı"
    elif ! bekle 30 baglandi; then sorun="Telefon bilgisayara bağlanamadı"
    else echo "Telefon hazır."; exit 0; fi
    echo "$sorun ($deneme. deneme):" >&2
    tail -20 "$GUNLUK" >&2
    kill "$emulator" 2>/dev/null || true
    wait "$emulator" || true
done
exit 1
