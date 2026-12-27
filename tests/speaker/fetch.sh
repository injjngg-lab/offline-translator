#!/bin/bash
# 说话人评估（12-20）用的数据和模型，全部放到 /tmp/spk 下（脚本里写死这个目录）。
# 数据：本仓库 release speech-e2e 的真人对话录音 conv-{en,zh,ja,ko,hi}（带 dlg/speaker/t0）。
# 模型：声纹 6 个（huggingface csukuangfj/speaker-embedding-models）、SenseVoice、VoxLock、pyannote 分段 3.0（k2-fsa/sherpa-onnx release）。
set -e
mkdir -p /tmp/spk/data /tmp/spk/models
cd /tmp/spk/data
for l in en zh ja ko hi; do
  u=$(gh api repos/injjngg-lab/offline-translator/releases/tags/speech-e2e --jq ".assets[]|select(.name==\"conv-$l.tar.gz\")|.url")
  curl -sL -H "Accept: application/octet-stream" -H "Authorization: token $(gh auth token)" "$u" | tar xz
done
cd /tmp/spk/models
for m in 3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced 3dspeaker_speech_eres2netv2_sv_zh-cn_16k-common \
         wespeaker_en_voxceleb_resnet34_LM nemo_en_titanet_small 3dspeaker_speech_campplus_sv_en_voxceleb_16k wespeaker_zh_cnceleb_resnet34_LM; do
  curl -sfL -o $m.onnx https://huggingface.co/csukuangfj/speaker-embedding-models/resolve/main/$m.onnx
done
R=https://github.com/k2-fsa/sherpa-onnx/releases/download
curl -fsSL $R/speech-enhancement-models/sherpa-onnx-voxlock-int8.tar.bz2 | tar xj
curl -fsSL $R/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2 | tar xj
curl -fsSL $R/speaker-segmentation-models/sherpa-onnx-pyannote-segmentation-3-0.tar.bz2 | tar xj
# 运行（pip install sherpa-onnx==2.0.4 numpy scipy soundfile）：
#   python3 tests/speaker/spk_a.py <模型名...>      # A 逐句分人，6 模型
#   python3 tests/speaker/spk_a2.py <模型名...>     # A2 加“最多 3 人 / 已知人数”规则（先跑会缓存声纹）
#   python3 tests/speaker/spk_a3.py <模型名...>     # A3 模拟一台手机放中间、同一房间
#   N=50 python3 tests/speaker/spk_b.py             # B 两人同时说 × VoxLock
#   python3 tests/speaker/spk_c.py                  # C 发现“两人同时说”
