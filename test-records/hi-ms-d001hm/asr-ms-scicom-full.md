# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 800 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 马来语（ms）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | malay_conv | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|
| scicom-tdt | 20.4 | 15.3（6.0） | 17.7 | 10.8（3.9） | 24.7（12.0） | 0.036 | 49.9 | 1549 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 各种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换；quiet6 / quiet12 = 人声压低 6 / 12 dB、话筒本底噪声不变，不放大）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| scicom-tdt | 15.3（1549） | 35.5（1549） | 51.5（1549） | 33.2 | 43.1 | 56.3 | 72.8 | 0.036 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| scicom-tdt | 4.2% | 1.2% | 16 | 13.8（fleurs 10.8、malay_conv 20.4） | 1.19 | Scicom Tiny Malaysian STT：Zipformer 转写器 42M（马来/英/华/淡米尔，含马来西亚口语、电话音），Apache-2.0 |

宽松 WER：两边都去语气词（ah/eh/em…）、把口语缩写统一成标准写法（tu→itu、tak→tidak、je→sahaja…）后再算，只作参考。

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
  - scicom-tdt（57%）：Romantism mempunyai unsur besar determinism budaya dan inspirasi oleh penulis seperti kuih, Fico.
- **fleurs** 参考：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
  - scicom-tdt（36%）：Romantism mempunyai unsur besar determinism budaya, terinspirasi oleh penulis seperti kota, Fitzter dan Schlago.
- **malay_conv** 参考：ah kenapa dengan berenang
  - scicom-tdt（50%）：Kenapa dengar berenang?
- **malay_conv** 参考：aku just pening je
  - scicom-tdt（0%）：Aku just pening je.

</details>

