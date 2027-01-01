"""D-010E：sherpa-onnx 2.0.4 的 Cohere 解码一句最多出“音频秒数 × 6”个词元，说得密/短句会被截掉后半句，
App 只好补长重解（asr/CohereCap.kt，被截的句子要整段重跑一遍、编码器输入还翻倍）。
上游后来给 Cohere Transcribe 2.0（v2）放到“每秒 12 个、至少 32 个”（sherpa-onnx master 同一文件 IsV2 分支），
我们用的两个包就是 Cohere Transcribe 2.0，只是按 v1 接口导出。这里把 2.0.4 源码改成同样的上限。
用法：python3 patch_sherpa_cohere_cap.py <sherpa-onnx 源码目录>"""
import sys
from pathlib import Path

p = Path(sys.argv[1]) / "sherpa-onnx/csrc/offline-cohere-transcribe-greedy-search-decoder.cc"
s = p.read_text()
old = """  // assume at most 6 tokens per second
  int32_t num_possible_tokens = num_feature_frames / 100.0 * 6;
  num_possible_tokens = std::min<int32_t>(num_possible_tokens, max_seq_len);"""
new = """  // D-010E（本项目改）：照上游 v2 分支，每秒最多 12 个词元、短句至少 32 个
  int32_t num_possible_tokens = std::max<int32_t>(
      32, static_cast<int32_t>(num_feature_frames / 100.0 * 12));
  num_possible_tokens = std::min<int32_t>(
      num_possible_tokens, max_seq_len - static_cast<int32_t>(prompt.size()));"""
if new in s:
    print("已改过")
    sys.exit(0)
assert s.count(old) == 1, "没找到 2.0.4 的 6 词元上限，源码变了要重看"
p.write_text(s.replace(old, new))
print("已改：Cohere 每秒 12 个词元、至少 32 个")
