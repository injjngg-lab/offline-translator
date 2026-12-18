# vi 识别专项（词错误率 WER，%，越低越好）

合成台词 108 句（edge-tts 两个说话人）；stream = 整段对话按 App 方式切段后拼接；real = 真人录音各 40 句。

| 模型 | 单句 | 快25% | 整段对话（删/插/替） | 真人 fleurs | 真人 fpt_fosd | 实时率 |
|---|---|---|---|---|---|---|
| sherpa-onnx-cohere-transcribe-2.0-nano-int8 | 100.0 | 100.0 | 100.0（100.0/0.0/0.0） | 100.0 | 100.0 | 0.032 |
| sherpa-onnx-moonshine-base-vi-quantized-2026-02-27 | 12.8 | 15.4 | 9.3（0.8/0.5/8.0） | 9.3 | 23.1 | 0.063 |
| sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05 | 19.6 | 20.6 | 15.9（0.7/0.7/14.4） | 18.5 | 18.6 | 0.375 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 14.5 | 13.5 | 21.6（9.6/0.5/11.5） | 11.5 | 17.0 | 0.27 |
| sherpa-onnx-whisper-turbo | 12.4 | 14.3 | 11.3（2.4/0.4/8.5） | 10.9 | 24.5 | 0.528 |
| sherpa-onnx-zipformer-vi-30M-int8-2026-02-09 | 5.2 | 5.0 | 5.6（0.0/0.7/4.9） | 8.6 | 9.5 | 0.024 |

## 单句按类别

| 模型 | 日常 | 快语速口语 | 方言 | 旅行 | 亲密 |
|---|---|---|---|---|---|
| sherpa-onnx-cohere-transcribe-2.0-nano-int8 | 100.0 | 100.0 | 100.0 | 100.0 | 100.0 |
| sherpa-onnx-moonshine-base-vi-quantized-2026-02-27 | 6.6 | 15.4 | 10.8 | 15.4 | 14.0 |
| sherpa-onnx-omnilingual-asr-1600-languages-1B-ctc-v2-int8-2026-02-05 | 19.2 | 20.7 | 23.2 | 19.5 | 14.6 |
| sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25 | 16.2 | 18.3 | 18.9 | 10.2 | 9.6 |
| sherpa-onnx-whisper-turbo | 10.8 | 15.9 | 11.4 | 14.2 | 7.6 |
| sherpa-onnx-zipformer-vi-30M-int8-2026-02-09 | 2.4 | 8.7 | 6.5 | 4.1 | 3.8 |

CPU：4 核                               AMD EPYC 9V74 80-Core Processor
