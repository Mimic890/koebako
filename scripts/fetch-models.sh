#!/usr/bin/env bash
# Downloads the bundled model files into app/src/main/assets (tinyasr @ pinned commit).
set -euo pipefail
cd "$(dirname "$0")/.."
D=app/src/main/assets
mkdir -p "$D"
C=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
get() { [ -s "$D/$1" ] || curl -fsSL -o "$D/$1" "https://raw.githubusercontent.com/dkaraush/tinyasr/$C/models/$1"; }
get en-ru-uk.tzf.gz
get silero_vad.onnx.gz
echo "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53  $D/en-ru-uk.tzf.gz
4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13  $D/silero_vad.onnx.gz" | sha256sum -c
