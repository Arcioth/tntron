#!/usr/bin/env bash
# Builds tntron for Android with everything in it and names the file after the version.
# build.sh [FOLDER] [more words for Gradle...]; the file goes to dist/ if no folder is named.
# Needs Rust (rustup), the Android SDK with its NDK in ANDROID_HOME, and Java 17 to 24.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=${1:-dist}; [ $# -eq 0 ] || shift
APK=tntron-$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -n1)-android.apk

android-app/engine.sh
bash android-app/gradlew -p android-app assembleRelease --no-daemon "$@"

mkdir -p "$OUT"
cp android-app/app/build/outputs/apk/release/*.apk "$OUT/$APK"
(cd "$OUT" && sha256sum "$APK" > "$APK.sha256" && ls -lh "$APK")
SIGNER=$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -n1)
"$SIGNER" verify --print-certs "$OUT/$APK" | sed -n 's/^Signer #1 certificate \(DN\|SHA-256 digest\): /signed by: /p'
