#!/usr/bin/env bash
# v0.8.0-localai — downloads the on-device LLM (one GGUF file) into model/.
#
# The file is NOT committed: 368 MB is over GitHub's 100 MB file limit and this
# environment's push is capped at 50 MB. The APK carries it inside
# assets/llm/model.gguf (stored, not deflated), so the phone downloads nothing
# and the app keeps zero INTERNET permission.
#
#   model:   HyperCLOVA X SEED Text Instruct 0.5B, Q4_K_M — NAVER's Korean-first
#            small instruct model (ChatML chat template)
#   source:  https://huggingface.co/mradermacher/HyperCLOVAX-SEED-Text-Instruct-0.5B-GGUF
#            (quantized from naver-hyperclovax/HyperCLOVAX-SEED-Text-Instruct-0.5B)
#   license: HyperCLOVA X SEED Model License Agreement — model/HYPERCLOVAX-LICENSE.txt
#   size:    368,182,560 bytes
#   sha256:  a3c309d7d17621bb3d2d2bc91f76521db568f6249c61638e035b8c09e2b2ddbe
set -euo pipefail

cd "$(dirname "$0")/.."
mkdir -p model

URL="https://huggingface.co/mradermacher/HyperCLOVAX-SEED-Text-Instruct-0.5B-GGUF/resolve/main/HyperCLOVAX-SEED-Text-Instruct-0.5B.Q4_K_M.gguf"
OUT="model/hyperclovax-seed-0.5b-instruct-q4_k_m.gguf"
SHA="a3c309d7d17621bb3d2d2bc91f76521db568f6249c61638e035b8c09e2b2ddbe"

if [ -f "$OUT" ] && echo "$SHA  $OUT" | sha256sum -c - >/dev/null 2>&1; then
    echo "already present: $OUT"
    exit 0
fi

echo "downloading $URL"
curl -L --fail -o "$OUT.part" "$URL"
echo "$SHA  $OUT.part" | sha256sum -c -
mv "$OUT.part" "$OUT"
echo "ready: $OUT ($(stat -c%s "$OUT") bytes)"
