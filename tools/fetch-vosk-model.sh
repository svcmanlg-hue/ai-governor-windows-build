#!/usr/bin/env bash
# v0.7.0-voiceos: 내려받아 무결성을 확인한 뒤 model/vosk-model-small-ko-0.22.zip 으로 둡니다.
# APK 안에는 이 zip을 풀어 넣으므로(vosk-ko assets) 폰에서는 아무것도 내려받지 않습니다.
set -euo pipefail

cd "$(dirname "$0")/.."

MODEL_DIR="model"
ZIP="$MODEL_DIR/vosk-model-small-ko-0.22.zip"
URL="https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip"
SHA256="eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989"

mkdir -p "$MODEL_DIR"

if [ -f "$ZIP" ] && [ "$(sha256sum "$ZIP" | cut -d' ' -f1)" = "$SHA256" ]; then
    echo "이미 있습니다: $ZIP (sha256 일치)"
    exit 0
fi

echo "내려받는 중: $URL"
curl -L --fail --progress-bar -o "$ZIP.part" "$URL"
echo "$SHA256  $ZIP.part" | sha256sum -c -
mv "$ZIP.part" "$ZIP"
echo "완료: $ZIP ($(stat -c%s "$ZIP") bytes)"
