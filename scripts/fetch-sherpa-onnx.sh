#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/app/libs/sherpa-onnx-2.0.4.aar"
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
SHA256="1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"

mkdir -p "$(dirname "$DEST")"
if [[ -f "$DEST" ]] && echo "$SHA256  $DEST" | sha256sum --check --status; then
  echo "Verified cached sherpa-onnx 2.0.4 Android AAR."
  exit 0
fi

TEMP="$DEST.download"
rm -f "$TEMP"
curl --fail --location --retry 3 --retry-delay 2 "$URL" --output "$TEMP"
echo "$SHA256  $TEMP" | sha256sum --check
mv "$TEMP" "$DEST"
echo "Fetched and verified sherpa-onnx 2.0.4 Android AAR."
