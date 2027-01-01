# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 0 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 菲律宾语（tl）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | fsc_read | fsc_spont | magichub_tl | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|
| fc-tl | 21.9 | 15.4（6.5） | 18.6 | 13.7（6.4） | 16.9（6.4） | 21.9（8.7） | 22.1（5.9） | 0.036 | 477.4 | 2022 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| fc-tl | 3.5% | 2.2% | 4 | 0 | 1.57 | NCSpeech FastConformer 混合大号 115M 菲律宾语（约 520 小时，自报 FLEURS 9.3%；第三方 sherpa 转换，fp32），CC BY 4.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Ang Romantisismo ay may malaking elemento ng kultural na determinismo, nagmula sa mga manunulat gaya nina Goethe, Fichte at Schlegel.
  - fc-tl（20%）：ang romantisismo ay may malaking elemento ng kultural na determinisimo, nagmula sa mga manunulat gaya nina goete, html at sklegal
- **fleurs** 参考：Ang Romantisismo ay may malaking elemento ng kultural na determinismo, nagmula sa mga manunulat gaya nina Goethe, Fichte at Schlegel.
  - fc-tl（15%）：ang romantisismo ay may malaking elemento ng kultural na determinismo nagmula sa mga manunulat gaya nina gute, sikta at sligle
- **fsc_read** 参考：labing tatlo ngayon?
  - fc-tl（0%）：labing tatlo ngayon
- **fsc_read** 参考：Jogging ang mabisang exercise.
  - fc-tl（0%）：jogging ang mabisang exercise
- **fsc_spont** 参考：kung paano ka-totoo at tsaka kung
  - fc-tl（29%）：kung paano ka totoo at saka
- **fsc_spont** 参考：ako po si nino de jesus eustaquio
  - fc-tl（43%）：ako po si niño de jesus yes youstayo
- **magichub_tl** 参考：pero sabi nga ni ate Tins wag pilitin ang ayaw
  - fc-tl（10%）：pero sabi nga ni ate tins huwag pilitin ang ayaw
- **magichub_tl** 参考：pero kisap hanga talaga ako sayo
  - fc-tl（17%）：pero kissap hanga talaga ako sayo

</details>

