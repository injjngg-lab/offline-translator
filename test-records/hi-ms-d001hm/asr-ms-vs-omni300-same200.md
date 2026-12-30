# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 100 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 马来语（ms）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | malay_conv | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|
| scicom-tdt | 20.8 | 17.9（8.1） | 20.1 | 14.1（6.1） | 26.0（14.1） | 0.036 | 49.9 | 200 |
| **omni300** | 70.0 | 45.1（13.9） | 52.4 | 32.5（8.5） | 72.2（29.6） | 0.218 | 365.9 | 200 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 各种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换；quiet6 / quiet12 = 人声压低 6 / 12 dB、话筒本底噪声不变，不放大）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| scicom-tdt | 17.9（200） | 38.2（200） | 54.0（200） | 34.1 | 37.8 | 64.0 | 77.1 | 0.036 |
| **omni300** | 45.1（200） | 75.4（200） | 81.9（200） | 73.5 | 76.3 | 85.7 | 91.2 | 0.218 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| scicom-tdt | 5.7% | 0.7% | 3 | 16.1（fleurs 14.1、malay_conv 20.8） | 1.19 | Scicom Tiny Malaysian STT：Zipformer 转写器 42M（马来/英/华/淡米尔，含马来西亚口语、电话音），Apache-2.0 |
| omni300 | 6.6% | 2.9% | 2 | 43.9（fleurs 32.5、malay_conv 70.0） | 1.1 | App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语） |

宽松 WER：两边都去语气词（ah/eh/em…）、把口语缩写统一成标准写法（tu→itu、tak→tidak、je→sahaja…）后再算，只作参考。

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Lembah Cochamó - Destinasi pendakian utama Chile, dikenali sebagai Yosemite Amerika Selatan, dengan pelbagai tembok besar dan cenuram granit.
  - scicom-tdt（22%）：Lembah Kulchamo, destinasi pendidikan utama Chile dikenali sebagai Usmy Amerika Selatan dengan pelbagai tembok besar dan cenderang granit.
  - omni300（67%）：Lembah kolshamo destinasi pemendakian utama cile dikenali sebagai ju semait dan mereka selatan dikenperbagai tembuk besar dan cenurang kranit
- **fleurs** 参考：Tolong berhati-hati untuk tidak membiarkan kain menjadi terlalu panas (yang dapat menyebabkan pengecutan, atau dalam kes ekstrim, kebakaran).
  - scicom-tdt（16%）：Tolong berhati-hati untuk tidak membiarkan kain menjadi color panas yang dapat menyebabkan pengajutan, Dalam kes ekstrim kebakaran.
  - omni300（37%）：Tolong behati-hati untuk tidak membiarkan kain menjadi telalu panas yang dapat menyebadkan pengajutan, Ata dalam kisa strim kebakaran
- **malay_conv** 参考：em best lah kalau macam tu
  - scicom-tdt（33%）：Herm, best la kalau macam tu.
  - omni300（67%）：M beksla kalau macem tu
- **malay_conv** 参考：kau pernah pergi macam
  - scicom-tdt（0%）：Kau pernah pergi macam,
  - omni300（100%）：A

</details>

