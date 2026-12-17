# th 识别专项（字错误率 CER，%，越低越好）

合成台词 101 句（edge-tts 两个说话人）；stream = 整段对话按 App 方式切段后拼接；real = 真人录音各 40 句。

| 模型 | 单句 | 快25% | 整段对话（删/插/替） | 真人 fleurs | 实时率 |
|---|---|---|---|---|---|
| sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02 | 17.1 | 20.1 | 72.8（72.0/0.1/0.7） | 13.3 | 0.028 |
| sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05 | 20.8 | 21.6 | 17.6（4.9/5.1/7.6） | 19.2 | 0.177 |
| sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05 | 23.0 | 25.2 | 21.4（5.1/5.9/10.4） | 24.8 | 0.073 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 25.1 | 24.4 | 18.1（5.8/3.6/8.6） | 13.9 | 0.271 |
| sherpa-onnx-whisper-turbo | 43.6 | 54.1 | 48.2（41.9/2.0/4.3） | 46.2 | 0.358 |
| sherpa-onnx-zipformer-thai-2024-06-20 | 11.0 | 13.8 | 10.3（1.5/3.9/5.0） | 10.3 | 0.023 |

## 单句按类别

| 模型 | 日常 | 快语速口语 | 方言 | 旅行 | 亲密 |
|---|---|---|---|---|---|
| sherpa-onnx-dolphin-small-ctc-multi-lang-int8-2025-04-02 | 16.3 | 18.8 | 19.7 | 17.2 | 12.7 |
| sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05 | 25.3 | 21.5 | 18.9 | 20.1 | 18.7 |
| sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05 | 25.1 | 23.0 | 20.6 | 24.9 | 20.7 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 16.6 | 18.4 | 17.6 | 40.3 | 24.6 |
| sherpa-onnx-whisper-turbo | 42.9 | 43.0 | 45.8 | 46.9 | 37.2 |
| sherpa-onnx-zipformer-thai-2024-06-20 | 10.2 | 14.0 | 10.9 | 12.1 | 6.8 |

CPU：4 核                               AMD EPYC 9V45 96-Core Processor
