#!/usr/bin/env bash
# Telefon testleri için Android 15 emülatörü kurar ve açar. İçinde Telefon, Mesajlar, Haritalar, Ayarlar ve Chrome vardır.
# ANDROID_HOME ayarlı olmalı. İlk seferde yaklaşık 2 GB indirir.
set -euo pipefail

: "${ANDROID_HOME:?ANDROID_HOME ayarlı değil}"
IMAJ='system-images;android-35;google_apis;x86_64'
AD=dijital-saglik
ARACLAR=$(ls -d "$ANDROID_HOME"/cmdline-tools/*/bin | sort | tail -1)
export PATH=$PATH:$ARACLAR:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator
GUNLUK=${TMPDIR:-/tmp}/dijital-saglik-emulator.log

(yes || true) | sdkmanager --install platform-tools emulator "$IMAJ" >/dev/null
if ! avdmanager list avd -c | grep -qx "$AD"; then
    echo no | avdmanager create avd -n "$AD" -k "$IMAJ" -d pixel_6 >/dev/null
fi

nohup emulator -avd "$AD" -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect \
    -memory 4096 -cores 4 >"$GUNLUK" 2>&1 &
echo "Açılıyor, günlük: $GUNLUK"
for _ in $(seq 150); do
    if [[ $(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then echo "Telefon hazır."; exit 0; fi
    sleep 2
done
echo "Emülatör açılmadı:" >&2
tail -20 "$GUNLUK" >&2
exit 1
