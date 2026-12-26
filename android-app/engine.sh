#!/bin/bash
# Builds the PC's Lua engine for phones and puts it where the app's build finds it. Without it the app still
# works, but only with the designs that come with it.
# engine.sh [abi...], for all three by default. Needs Rust (rustup) and the Android NDK.
set -euo pipefail
cd "$(dirname "$0")/.."
NDK=${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$(ls -d "${ANDROID_HOME:?}"/ndk/* | sort -V | tail -n1)}}}
BIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -n1)
OUT=android-app/app/src/main/jniLibs; TARGET=${CARGO_TARGET_DIR:-target}
for ABI in "${@:-arm64-v8a}" $([ $# -gt 0 ] || echo armeabi-v7a x86_64); do
  case $ABI in
    arm64-v8a) T=aarch64-linux-android; C=$T ;;
    armeabi-v7a) T=armv7-linux-androideabi; C=armv7a-linux-androideabi ;;
    x86_64) T=x86_64-linux-android; C=$T ;;
    *) echo "unknown: $ABI" >&2; exit 1 ;;
  esac
  LOW=${T//-/_}; UP=$(echo "$LOW" | tr a-z A-Z); CLANG=$BIN/${C}26-clang
  rustup target add "$T" >/dev/null 2>&1
  # New phones load code in pages of 16 KB.
  env "CC_$LOW=$CLANG" "AR_$LOW=$BIN/llvm-ar" "CARGO_TARGET_${UP}_LINKER=$CLANG" \
    "CARGO_TARGET_${UP}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384" \
    cargo build --release -p tntron-android --target "$T"
  mkdir -p "$OUT/$ABI"
  cp "$TARGET/$T/release/libtntron_phone.so" "$OUT/$ABI/"
  echo "$ABI: $(du -k "$OUT/$ABI/libtntron_phone.so" | cut -f1) KB, $("$BIN/llvm-readelf" -lW "$OUT/$ABI/libtntron_phone.so" | awk '$1 == "LOAD" { print $NF }' | sort -u | tr '\n' ' ')"
done
