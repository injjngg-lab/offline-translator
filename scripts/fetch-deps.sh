#!/usr/bin/env bash
# 下载编译所需的第三方原生代码/库：
#   1. sherpa-onnx 预编译的安卓原生库（语音识别、说话检测、朗读）
#   2. llama.cpp 源码（离线翻译模型推理），随 App 一起编译
set -euo pipefail
cd "$(dirname "$0")/.."

SHERPA_VERSION="${SHERPA_VERSION:-v1.13.7}"
LLAMA_TAG="${LLAMA_TAG:-b13002}"

JNI_DIR=app/src/main/jniLibs
if [ ! -f "$JNI_DIR/arm64-v8a/libsherpa-onnx-jni.so" ]; then
  tmp=$(mktemp -d)
  curl -fSL -o "$tmp/sherpa.tar.bz2" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/${SHERPA_VERSION}/sherpa-onnx-${SHERPA_VERSION}-android.tar.bz2"
  tar xjf "$tmp/sherpa.tar.bz2" -C "$tmp"
  mkdir -p "$JNI_DIR/arm64-v8a"
  cp "$tmp"/jniLibs/arm64-v8a/*.so "$JNI_DIR/arm64-v8a/"
  rm -rf "$tmp"
fi
ls -lh "$JNI_DIR/arm64-v8a/"

LLAMA_DIR=app/src/main/cpp/llama.cpp
if [ ! -f "$LLAMA_DIR/CMakeLists.txt" ]; then
  git clone --depth 1 --branch "$LLAMA_TAG" https://github.com/ggml-org/llama.cpp.git "$LLAMA_DIR"
fi
echo "依赖准备完成"
