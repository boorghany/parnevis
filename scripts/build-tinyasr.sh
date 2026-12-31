#!/bin/zsh
# Builds Telegram's tinyasr (https://github.com/dkaraush/tinyasr, Apache-2.0) for this Mac into
# vendor/tinyasr/lib/libtinyasr.a and puts the Persian model and Silero VAD into vendor/tinyasr/models/.
# Git-ignored outputs; build-app.sh runs this when they are missing. Needs rustup (or cargo).
set -euo pipefail

TINYASR_REPO="https://github.com/dkaraush/tinyasr.git"
TINYASR_COMMIT="c2e03f26442ab2e4b9e14c3919a85eede2f86d84" # same as android/offline/build-native.sh on branch offline-tinyasr
MODEL="fa"

ROOT="${0:A:h:h}"
CACHE="${TINYASR_CACHE:-$HOME/Library/Caches/tinyasr-mac}"
SRC="$CACHE/tinyasr"
[[ -f "$HOME/.cargo/env" ]] && source "$HOME/.cargo/env"
export PATH="/opt/homebrew/opt/rustup/bin:/opt/homebrew/bin:$HOME/.cargo/bin:$PATH" # Homebrew's rustup keeps cargo here

mkdir -p "$CACHE"
# A source copy with .tinyasr-commit holding the pinned commit (no .git: the repo's history is ~3 GB) is used as is.
if [[ "$(cat "$SRC/.tinyasr-commit" 2>/dev/null)" != "$TINYASR_COMMIT" ]]; then
  [[ -d "$SRC/.git" ]] || { rm -rf "$SRC"; git clone -q --filter=blob:none "$TINYASR_REPO" "$SRC"; }
  if [[ "$(git -C "$SRC" rev-parse HEAD)" != "$TINYASR_COMMIT" ]]; then
    git -C "$SRC" fetch -q origin && git -C "$SRC" checkout -q "$TINYASR_COMMIT"
  fi
fi

TRIPLE=aarch64-apple-darwin
rustup target add "$TRIPLE" >/dev/null 2>&1 || true
(cd "$SRC" && MACOSX_DEPLOYMENT_TARGET=13.0 CARGO_TARGET_DIR="$CACHE/target" cargo build -q --release --features c-api --target "$TRIPLE")
mkdir -p "$ROOT/vendor/tinyasr/lib" "$ROOT/vendor/tinyasr/models"
cp "$CACHE/target/$TRIPLE/release/libtinyasr.a" "$ROOT/vendor/tinyasr/lib/"
gunzip -c "$SRC/models/$MODEL.tzf.gz" > "$ROOT/vendor/tinyasr/models/$MODEL.tzf"
gunzip -c "$SRC/models/silero_vad.onnx.gz" > "$ROOT/vendor/tinyasr/models/silero_vad.onnx"
echo "tinyasr ready: $ROOT/vendor/tinyasr"
