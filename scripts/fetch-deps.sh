#!/usr/bin/env bash
# 下载编译所需的第三方原生代码/库：
#   1. sherpa-onnx 预编译的安卓原生库（语音识别、说话检测、朗读）
#   2. llama.cpp 源码（离线翻译模型推理），随 App 一起编译
set -euo pipefail
cd "$(dirname "$0")/.."

SHERPA_VERSION="${SHERPA_VERSION:-v2.0.4}"
# D-004E：安卓库用自己编的 sherpa-onnx 2.0.4 + onnxruntime 1.32.0（.github/workflows/build-sherpa-ort.yml 编好放 release model-mirror）。
# 官方包自带 onnxruntime 1.28.2，在 arm64 手机上预打包 MatMulNBits 4 位权重会崩（大 Cohere 2B 一加载就闪退）。
# SHERPA_ORT=1.28.2 可退回官方包。
SHERPA_ORT="${SHERPA_ORT:-1.32.0}"
# D-010E：自编库另打补丁，Cohere 解码上限每秒 12 个词元（tests/ci/patch_sherpa_cohere_cap.py），包名带 -cap12。
# App 的 asr/CohereCap.kt 按这个上限判断“被截”；退回不带补丁的库（SHERPA_SUFFIX= ）要把 CohereCap 改回每秒 6 个。
SHERPA_SUFFIX="${SHERPA_SUFFIX--cap12}"
LLAMA_TAG="${LLAMA_TAG:-b13002}"

# 需要的 CPU 架构：真机 arm64-v8a；模拟器测试再加 x86_64
ABIS="${ABIS:-arm64-v8a x86_64}"
JNI_DIR=app/src/main/jniLibs
need=0
for abi in $ABIS; do [ -f "$JNI_DIR/$abi/libsherpa-onnx-jni.so" ] || need=1; done
if [ $need = 1 ]; then
  tmp=$(mktemp -d)
  if [ "$SHERPA_ORT" = "1.28.2" ]; then
    url="https://github.com/k2-fsa/sherpa-onnx/releases/download/${SHERPA_VERSION}/sherpa-onnx-${SHERPA_VERSION}-android.tar.bz2"
  else
    url="https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror/sherpa-onnx-${SHERPA_VERSION}-ort${SHERPA_ORT}${SHERPA_SUFFIX}-android.tar.bz2"
  fi
  curl -fSL --retry 5 --retry-delay 10 --retry-all-errors -o "$tmp/sherpa.tar.bz2" "$url"
  tar xjf "$tmp/sherpa.tar.bz2" -C "$tmp"
  for abi in $ABIS; do
    mkdir -p "$JNI_DIR/$abi"
    cp "$tmp"/jniLibs/$abi/*.so "$JNI_DIR/$abi/"
  done
  rm -rf "$tmp"
fi
for abi in $ABIS; do ls -lh "$JNI_DIR/$abi/"; done

LLAMA_DIR=app/src/main/cpp/llama.cpp
if [ ! -f "$LLAMA_DIR/CMakeLists.txt" ]; then
  git clone --depth 1 --branch "$LLAMA_TAG" https://github.com/ggml-org/llama.cpp.git "$LLAMA_DIR"
fi
# D-010L：VoxNexus-MT 运行库（llama.cpp 分叉，固定提交；静态编进 libvnx_jni.so，见 app/src/main/cpp/CMakeLists.txt）
VNX_SHA="${VNX_SHA:-8531fe2f33e425767f623457c1559dd0903e9e1c}"
VNX_DIR=app/src/main/cpp/voxnexus-mt.cpp
if [ ! -f "$VNX_DIR/CMakeLists.txt" ]; then
  git init -q "$VNX_DIR"
  git -C "$VNX_DIR" fetch -q --depth 1 https://github.com/VoxNexusAI/voxnexus-mt.cpp.git "$VNX_SHA"
  git -C "$VNX_DIR" checkout -q FETCH_HEAD
fi
# D-002N：给译文开头（前两句对话的译文）直接喂进解码器，本句带着前文翻，不用把前文再译一遍
if ! grep -q voxnexus_mt_translate_prefix "$VNX_DIR/tools/voxnexus-mt/voxnexus-mt.h"; then
  git -C "$VNX_DIR" apply "$PWD/scripts/patches/voxnexus-mt-prefix.patch"
fi
# I2（D-038L）：边说边出时按解码器注意力只出原文已经撑得住的那截译文（AlignAtt），见 voxnexus_mt_translate_aligned
if ! grep -q voxnexus_mt_translate_aligned "$VNX_DIR/tools/voxnexus-mt/voxnexus-mt.h"; then
  git -C "$VNX_DIR" apply "$PWD/scripts/patches/voxnexus-mt-alignatt.patch"
fi
# D-001P 拍照翻译：onnxruntime C API 头文件（和上面 jniLibs 里的 libonnxruntime.so 同版本）
ORT_VER="${ORT_VER:-$SHERPA_ORT}"
ORT_INC=app/src/main/cpp/ort
mkdir -p "$ORT_INC"
for f in onnxruntime_c_api.h onnxruntime_error_code.h onnxruntime_ep_c_api.h; do
  # raw.githubusercontent.com 在云端偶尔连着回 503（12-26 两次整轮失败）：先重试，再改走 GitHub 接口取同一文件
  [ -f "$ORT_INC/$f" ] || curl -fsSL --retry 5 --retry-delay 10 --retry-all-errors -o "$ORT_INC/$f" \
    "https://raw.githubusercontent.com/microsoft/onnxruntime/v${ORT_VER}/include/onnxruntime/core/session/$f" \
    || curl -fsSL --retry 5 --retry-delay 10 --retry-all-errors -H "Accept: application/vnd.github.raw" -o "$ORT_INC/$f" \
    "https://api.github.com/repos/microsoft/onnxruntime/contents/include/onnxruntime/core/session/$f?ref=v${ORT_VER}"
done
# D-001Y 韩语、老挝语识别 TinyASR 的静态库（.github/workflows/mirror-tinyasr.yml 从固定提交编好）
TINY_SHA="${TINY_SHA:-39021c5}"
TINY_DIR=app/src/main/cpp/tinyasr
if [ -n "$ABIS" ] && [ ! -f "$TINY_DIR/tinyasr.h" ]; then
  tmp=$(mktemp -d)
  curl -fSL --retry 5 --retry-delay 10 --retry-all-errors -o "$tmp/t.tar.bz2" "https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror/tinyasr-${TINY_SHA}-android.tar.bz2"
  tar xjf "$tmp/t.tar.bz2" -C "$tmp"
  mkdir -p "$TINY_DIR" && cp -r "$tmp"/tinyasr-android/* "$TINY_DIR/"
  rm -rf "$tmp"
fi
echo "依赖准备完成"
