#!/bin/bash
# Starts a virtual phone on a Linux machine with KVM and waits until it is ready.
# phone.sh [api level] [width] [height] [density]; the usual one is a Galaxy S21 FE: 1080 x 2340 at 480 dpi.
set -e
API=${1:-35}; W=${2:-1080}; H=${3:-2340}; DPI=${4:-480}
SDK=${ANDROID_HOME:?}; BIN=$SDK/cmdline-tools/latest/bin; IMAGE="system-images;android-$API;google_apis;x86_64"
# The tools look in different places when nobody tells them.
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
yes | "$BIN/sdkmanager" emulator platform-tools "$IMAGE" >/dev/null || true
echo no | "$BIN/avdmanager" create avd -f -n try -k "$IMAGE" >/dev/null
C=$ANDROID_AVD_HOME/try.avd/config.ini
sed -i '/^hw.lcd\|^hw.ramSize\|^disk.dataPartition.size\|^hw.keyboard=\|^hw.mainKeys/d' "$C"
printf 'hw.lcd.width=%s\nhw.lcd.height=%s\nhw.lcd.density=%s\nhw.ramSize=3072\ndisk.dataPartition.size=4G\nhw.keyboard=yes\nhw.mainKeys=no\n' "$W" "$H" "$DPI" >> "$C"
nohup "$SDK/emulator/emulator" -avd try -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -no-snapshot -camera-back none -camera-front none > phone.log 2>&1 &
ADB=$SDK/platform-tools/adb
timeout 240 "$ADB" wait-for-device
for i in $(seq 1 120); do [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
"$ADB" shell settings put global window_animation_scale 0; "$ADB" shell settings put global transition_animation_scale 0
echo "phone is ready: Android $("$ADB" shell getprop ro.build.version.release | tr -d '\r'), $("$ADB" shell wm size | tr -d '\r'), $("$ADB" shell wm density | tr -d '\r')"
