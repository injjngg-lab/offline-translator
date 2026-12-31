# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 900 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 英语（en）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | inen_call | inen_cv | inen_svarah | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|
| cohere2-en-cap | 25.9 | 15.1（11.4） | 13.3 | 27.2（23.9） | 4.8（2.0） | 7.7（4.4） | 0.231 | 2148.2 | 2027（截断 6096） |
| cohere2nano-en-cap | 26.5 | 16.0（12.0） | 14.4 | 27.7（24.2） | 6.7（2.9） | 8.9（5.3） | 0.129 | 518.0 | 2200 |
| voxnexus-en | 29.7 | 20.6（14.8） | 19.5 | 30.3（25.7） | 14.0（6.3） | 14.1（8.9） | 0.018 | 31.1 | 2200 |
| whisper-turbo-en | 32.7 | 21.4（15.5） | 19.8 | 34.7（28.9） | 11.9（6.1） | 12.9（8.1） | 0.295 | 1036.6 | 1661（截断 4979） |
| zip-indian-en | 46.2 | 35.0（24.6） | 34.8 | 48.5（40.0） | 31.6（18.6） | 24.2（14.0） | 0.040 | 70.9 | 2200 |
| pk-unified-en | 失败：sherpa-onnx 2.0.4 加载失败：RuntimeError: External data path validation failed for initializer: pre_encode.out.bias. Error: tensorprotoutils.cc:453 ValidateExternalD | | | | | | | |
| whisper-turbo-inen | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | |
| cohere2 | 失败：没有结果 | | | | | | | |
| cohere2-nano | 失败：没有结果 | | | | | | | |
| whisper-turbo | 失败：没有结果 | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 各种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换；quiet6 / quiet12 = 人声压低 6 / 12 dB、话筒本底噪声不变，不放大）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| cohere2-en-cap | 15.1（2027） | 23.3（2035） | 36.6（2034） | 22.0 | 25.2 | 35.5 | 61.2 | 0.229 |
| cohere2nano-en-cap | 16.0（2200） | 29.8（2200） | 46.2（2200） | 26.1 | 32.6 | 47.7 | 75.2 | 0.132 |
| voxnexus-en | 20.6（2200） | 40.2（2200） | 53.5（2200） | 33.9 | 42.1 | 59.8 | 75.5 | 0.017 |
| whisper-turbo-en | 21.4（1661） | 45.9（1657） | 70.2（1661） | 41.8 | 53.7 | 67.5 | 114.2 | 0.292 |
| zip-indian-en | 35.0（2200） | 75.0（2200） | 81.2（2200） | 66.1 | 76.6 | 87.7 | 92.9 | 0.038 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| cohere2-en-cap | 9.0% | 1.7% | 145 | 0 | 8.7 | Cohere Transcribe 2.0 int8 + App 的补长重解 |
| cohere2nano-en-cap | 8.9% | 2.1% | 155 | 0 | 1.59 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解 |
| voxnexus-en | 9.9% | 2.9% | 156 | 0 | 0.78 | VoxNexus-ASR-en-24M v1 离线 int8（极快） |
| whisper-turbo-en | 9.7% | 4.5% | 41 | 0 | 2.05 | Whisper large-v3-turbo int8（英语） |
| zip-indian-en | 17.5% | 2.3% | 213 | 0 | 1.95 | 流式 Zipformer 66M 印度口音英语微调（NPTEL，chunk-64 int8） |

<details><summary>示例（每个语料前 2 句）</summary>

- **inen_call** 参考：occur indoors or outdoors?
  - cohere2-en-cap（0%）：Occur indoors or outdoors?
  - cohere2nano-en-cap（0%）：Occur indoors or outdoors.
- **inen_call** 参考：Please have your payment method and information ready.
  - cohere2-en-cap（0%）：Please have your payment method and information ready.
  - cohere2nano-en-cap（0%）：Please have your payment method and information ready.
- **inen_cv** 参考：A list of state birds of India is given below.
  - cohere2-en-cap（0%）：A list of state birds of India is given below.
  - cohere2nano-en-cap（0%）：A list of state birds of India is given below.
- **inen_cv** 参考：Later, it was co-designated as an Interstate.
  - cohere2-en-cap（0%）：Later, it was co-designated as an interstate.
  - cohere2nano-en-cap（0%）：Later, it was co-designated as an interstate.
- **inen_svarah** 参考：is my very always go-to, might be called a remedial
  - cohere2-en-cap（9%）：Is my very always a go to, might be called a remedial.
  - cohere2nano-en-cap（9%）：Is my very always a go to, might be called a remedial.
- **inen_svarah** 参考：at least 12 people have died and 32 have been injured because of a human stampede
  - cohere2-en-cap（19%）：At least twelve people have died and thirty-two have been injured because of a human stampede.
  - cohere2nano-en-cap（19%）：At least twelve people have died and thirty-two have been injured because of a human stampede.

</details>


工作流运行：云端运行 52489631243（提交 1a1b0c9）
