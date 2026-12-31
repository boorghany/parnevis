#!/usr/bin/env bash
# Builds Telegram's tinyasr (Rust, Apache-2.0) for Windows x64 with MinGW-w64, links it into the helper process
# windows/build/native/tinyasr/tinyasr-host.exe (windows/native/tinyasr_host.c) and puts the Persian model and
# Silero VAD beside it. The folder is copied into the app by windows/build.sh. Runs on Linux (the hub).
# Needs: rustup with target x86_64-pc-windows-gnu and x86_64-w64-mingw32-gcc (apt mingw-w64).
set -euo pipefail

TINYASR_REPO="https://github.com/dkaraush/tinyasr.git"
TINYASR_COMMIT="c2e03f26442ab2e4b9e14c3919a85eede2f86d84" # same as scripts/build-tinyasr.sh and android/offline/build-native.sh
MODEL="fa"
TRIPLE=x86_64-pc-windows-gnu

WIN="$(cd "$(dirname "$0")" && pwd)"
CACHE="${PARNEVIS_WINDOWS_CACHE:-$HOME/.cache/parnevis-windows}"
SRC="${TINYASR_SRC:-$CACHE/tinyasr}"
OUT="$WIN/build/native/tinyasr"
[ -f "$HOME/.cargo/env" ] && . "$HOME/.cargo/env"

mkdir -p "$CACHE"
# No full clone: the repo's history is ~3 GB.
if [ ! -d "$SRC/.git" ]; then git clone -q --filter=blob:none "$TINYASR_REPO" "$SRC"; fi
if [ "$(git -C "$SRC" rev-parse HEAD)" != "$TINYASR_COMMIT" ]; then
  git -C "$SRC" fetch -q origin && git -C "$SRC" checkout -q "$TINYASR_COMMIT"
fi

rustup target add "$TRIPLE" >/dev/null 2>&1 || true
(cd "$SRC" && CARGO_TARGET_X86_64_PC_WINDOWS_GNU_LINKER=x86_64-w64-mingw32-gcc CARGO_TARGET_DIR="$CACHE/target" \
  cargo build -q --release --features c-api --target "$TRIPLE")

mkdir -p "$OUT"
rm -f "$OUT/tinyasr_jni.dll"
# A GUI-subsystem exe (-mwindows): started by the app, it must not open a console window. Static, so it needs
# nothing beyond Windows' own system DLLs.
x86_64-w64-mingw32-gcc -O2 -s -mwindows -I "$SRC/include" "$WIN/native/tinyasr_host.c" \
  "$CACHE/target/$TRIPLE/release/libtinyasr.a" -static -lws2_32 -luserenv -lntdll -lbcrypt -lsynchronization \
  -o "$OUT/tinyasr-host.exe"
gunzip -c "$SRC/models/$MODEL.tzf.gz" > "$OUT/$MODEL.tzf"
gunzip -c "$SRC/models/silero_vad.onnx.gz" > "$OUT/silero_vad.onnx"
cp "$SRC/LICENSE" "$OUT/LICENSE-tinyasr.txt"
echo "tinyasr ready: $(ls -la "$OUT" | tail -n +4 | awk '{print $NF" "$5}' | tr '\n' ' ')"
