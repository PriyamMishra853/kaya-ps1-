#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VAD_OUT="$ROOT_DIR/android/app/src/main/assets/models/silero_vad.onnx"
WHISPER_DIR="$ROOT_DIR/android/app/src/main/assets/models/whisper"
AAR_OUT="$ROOT_DIR/android/thirdparty-sherpa/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"

mkdir -p "$(dirname "$VAD_OUT")" "$WHISPER_DIR" "$(dirname "$AAR_OUT")"

if [ ! -f "$VAD_OUT" ]; then
  echo "Downloading Silero VAD v5 ONNX..."
  curl -fsSL -o "$VAD_OUT" "https://github.com/snakers4/silero-vad/raw/master/src/silero_vad/data/silero_vad.onnx"
fi

if [ ! -f "$AAR_OUT" ]; then
  echo "Downloading sherpa-onnx static-link AAR (v2.0.4)..."
  curl -fsSL -o "$AAR_OUT" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"
fi

if [ ! -f "$WHISPER_DIR/tiny-encoder.int8.onnx" ] || [ ! -f "$WHISPER_DIR/tiny-decoder.int8.onnx" ]; then
  echo "Downloading Whisper Tiny INT8 ONNX..."
  TMP_TAR="/tmp/sherpa-onnx-whisper-tiny.tar.bz2"
  curl -fsSL -o "$TMP_TAR" "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2"
  tar -xjf "$TMP_TAR" --strip-components=1 -C "$WHISPER_DIR" \
    sherpa-onnx-whisper-tiny/tiny-encoder.int8.onnx \
    sherpa-onnx-whisper-tiny/tiny-decoder.int8.onnx \
    sherpa-onnx-whisper-tiny/tiny-tokens.txt
fi

echo "All on-device models and AAR dependencies verified."
