# ko 识别专项（字错误率 CER，%，越低越好）

合成台词 110 句（edge-tts 两个说话人）；stream = 整段对话按 App 方式切段后拼接；real = 真人录音各 40 句。

| 模型 | 单句 | 快25% | 整段对话（删/插/替） | 真人 fleurs | 真人 zeroth | 实时率 |
|---|---|---|---|---|---|---|
| sherpa-onnx-cohere-transcribe-2.0-nano-int8 | 100.0 | 100.0 | 100.0（100.0/0.0/0.0） | 100.0 | 100.0 | 0.015 |
| sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27 | 4.5 | 4.6 | 6.9（1.5/0.8/4.6） | 7.8 | 6.4 | 0.024 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 7.3 | 6.9 | 8.6（1.5/0.3/6.8） | 4.4 | 10.4 | 0.168 |
| sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17 | 8.5 | 7.8 | 21.8（16.7/0.5/4.6） | 8.5 | 3.4 | 0.018 |
| sherpa-onnx-whisper-turbo | 4.4 | 5.0 | 4.7（0.2/0.8/3.6） | 4.0 | 8.6 | 0.243 |

## 单句按类别

| 模型 | 日常 | 快语速口语 | 方言 | 旅行 | 亲密 |
|---|---|---|---|---|---|
| sherpa-onnx-cohere-transcribe-2.0-nano-int8 | 100.0 | 100.0 | 100.0 | 100.0 | 100.0 |
| sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27 | 1.6 | 4.9 | 9.0 | 4.0 | 2.3 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 3.3 | 8.4 | 13.8 | 6.3 | 3.3 |
| sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17 | 5.7 | 8.4 | 13.5 | 9.3 | 3.7 |
| sherpa-onnx-whisper-turbo | 3.3 | 5.3 | 8.7 | 3.0 | 1.4 |

CPU：4 核                               AMD EPYC 9V45 96-Core Processor
