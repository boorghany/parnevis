#!/usr/bin/env bash
# Offline edition: builds Telegram's tinyasr (Rust, Apache-2.0) for Android, links the JNI bridge
# (ondevice/src/main/cpp/tinyasr_jni.c) into ondevice/src/main/jniLibs/<abi>/libtinyasr_jni.so, and puts the Persian model
# and Silero VAD into ondevice/src/main/assets/tinyasr/. Outputs are git-ignored; run before building the APK.
# Needs: rustup (targets aarch64-linux-android, x86_64-linux-android), the Android NDK (ANDROID_NDK or the newest
# under $ANDROID_HOME/ndk).
set -euo pipefail

TINYASR_REPO="https://github.com/dkaraush/tinyasr.git"
TINYASR_COMMIT="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
MODEL="fa"
API=28

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="${TINYASR_CACHE:-$HOME/.cache/tinyasr-android}"
SRC="$CACHE/tinyasr"
ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
NDK="${ANDROID_NDK:-$(ls -d "$ANDROID_HOME"/ndk/* | sort -V | tail -1)}"
HOST_TAG="$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64"
CLANG_DIR="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
[ -f "$HOME/.cargo/env" ] && . "$HOME/.cargo/env"

mkdir -p "$CACHE"
if [ ! -d "$SRC/.git" ]; then git clone -q "$TINYASR_REPO" "$SRC"; fi
if [ "$(git -C "$SRC" rev-parse HEAD)" != "$TINYASR_COMMIT" ]; then
  git -C "$SRC" fetch -q origin && git -C "$SRC" checkout -q "$TINYASR_COMMIT"
fi

for pair in arm64-v8a:aarch64-linux-android x86_64:x86_64-linux-android; do
  abi="${pair%%:*}"; triple="${pair#*:}"
  rustup target add "$triple" >/dev/null 2>&1 || true
  (cd "$SRC" && CARGO_TARGET_DIR="$CACHE/target" cargo build -q --release --features c-api --target "$triple")
  out="$ROOT/ondevice/src/main/jniLibs/$abi"
  mkdir -p "$out"
  "$CLANG_DIR/$triple$API-clang" -shared -fPIC -O2 -Wl,-z,max-page-size=16384 -Wl,--gc-sections -s \
    -I "$SRC/include" "$ROOT/ondevice/src/main/cpp/tinyasr_jni.c" "$CACHE/target/$triple/release/libtinyasr.a" \
    -llog -lm -ldl -o "$out/libtinyasr_jni.so"
  echo "built $out/libtinyasr_jni.so ($(du -h "$out/libtinyasr_jni.so" | cut -f1))"
done

assets="$ROOT/ondevice/src/main/assets/tinyasr"
mkdir -p "$assets"
gunzip -c "$SRC/models/$MODEL.tzf.gz" > "$assets/$MODEL.tzf"
gunzip -c "$SRC/models/silero_vad.onnx.gz" > "$assets/silero_vad.onnx"
echo "models: $(ls -la "$assets" | tail -n +4 | awk '{print $NF" "$5}' | tr '\n' ' ')"
