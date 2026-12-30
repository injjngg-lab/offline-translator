# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 900 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 英语（en）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | inen_call | inen_cv | inen_svarah | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|
| cohere2-en-cap | 26.2 | 15.6（11.7） | 13.8 | 27.6（24.3） | 5.6（2.3） | 8.3（4.8） | 0.243 | 2148.2 | 1868（截断 5595） |
| cohere2nano-en-cap | 26.6 | 16.4（12.3） | 14.8 | 28.0（24.4） | 7.2（3.0） | 9.2（5.6） | 0.131 | 518.0 | 2200 |
| voxnexus-en | 30.7 | 21.4（15.2） | 20.4 | 31.3（26.4） | 15.0（6.9） | 14.8（9.0） | 0.035 | 31.1 | 2200 |
| whisper-turbo-en | 34.7 | 27.5（25.7） | 26.5 | 36.3（31.2） | 20.6（14.0） | 22.5（25.8） | 0.951 | 1036.6 | 546（截断 1636） |
| zip-indian-en | 48.0 | 37.4（27.5） | 37.3 | 50.3（42.5） | 34.8（22.0） | 26.9（17.2） | 0.062 | 70.9 | 2200 |
| pk-unified-en | 失败：sherpa-onnx 2.0.4 加载失败：RuntimeError: External data path validation failed for initializer: pre_encode.out.bias. Error: tensorprotoutils.cc:453 ValidateExternalD | | | | | | | |
| whisper-turbo-inen | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | |
| cohere2 | 失败：没有结果 | | | | | | | |
| cohere2-nano | 失败：没有结果 | | | | | | | |
| whisper-turbo | 失败：没有结果 | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 各种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换；quiet6 / quiet12 = 人声压低 6 / 12 dB、话筒本底噪声不变，不放大）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| cohere2-en-cap | 15.6（1868） | 24.5（1865） | 37.5（1862） | 20.6 | 25.7 | 38.2 | 63.1 | 0.251 |
| cohere2nano-en-cap | 16.4（2200） | 30.3（2200） | 44.5（2200） | 23.5 | 31.9 | 47.9 | 71.6 | 0.136 |
| voxnexus-en | 21.4（2200） | 40.3（2200） | 53.8（2200） | 33.8 | 42.3 | 60.6 | 75.8 | 0.035 |
| whisper-turbo-en | 27.5（546） | 67.2（546） | 83.2（544） | 44.2 | 79.3 | 68.2 | 136.3 | 0.968 |
| zip-indian-en | 37.4（2200） | 75.5（2200） | 81.7（2200） | 67.1 | 77.2 | 88.0 | 92.8 | 0.062 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| cohere2-en-cap | 9.2% | 1.9% | 132 | 0 | 8.89 | Cohere Transcribe 2.0 int8 + App 的补长重解 |
| cohere2nano-en-cap | 9.0% | 2.3% | 149 | 0 | 1.78 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解 |
| voxnexus-en | 10.4% | 2.9% | 162 | 0 | 0.89 | VoxNexus-ASR-en-24M v1 离线 int8（极快） |
| whisper-turbo-en | 9.4% | 11.0% | 20 | 0 | 4.92 | Whisper large-v3-turbo int8（英语） |
| zip-indian-en | 20.3% | 2.1% | 227 | 0 | 1.7 | 流式 Zipformer 66M 印度口音英语微调（NPTEL，chunk-64 int8） |

<details><summary>示例（每个语料前 2 句）</summary>

- **inen_call** 参考：occur indoors or outdoors?
  - cohere2-en-cap（0%）：Occur indoors or outdoors.
  - cohere2nano-en-cap（0%）：Occur indoors or outdoors.
- **inen_call** 参考：Please have your payment method and information ready.
  - cohere2-en-cap（0%）：Please have your payment method and information ready.
  - cohere2nano-en-cap（0%）：Please have your payment method and information ready.
- **inen_cv** 参考：A list of state birds of India is given below.
  - cohere2-en-cap（0%）：A list of state birds of India is given below.
  - cohere2nano-en-cap（10%）：A list of state births of India is given below.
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


工作流运行：云端运行 52284543248（提交 caabb27）
