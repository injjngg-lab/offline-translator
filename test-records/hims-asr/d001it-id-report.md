# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 0 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 印尼语（id）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | shunya_id | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|
| **omni1b** | — | 14.9（5.1） | 14.9 | 14.9（5.1） | — | 0.541 | 1032.3 | 73 |
| qwen3-06 | — | 17.8（7.1） | 17.7 | 17.1（7.1） | 18.4（7.2） | 0.547 | 984.2 | 300 |
| dolphin-small | — | 20.8（10.9） | 20.8 | 20.7（10.6） | 20.9（11.1） | 0.065 | 250.2 | 300 |
| **omni300** | — | 25.7（6.6） | 25.7 | 25.7（6.7） | 25.6（6.4） | 0.230 | 365.9 | 601 |
| scicom-tdt | — | 26.6（11.2） | 26.6 | 26.7（11.1） | 26.4（11.2） | 0.035 | 49.9 | 300 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| omni1b | 3.4% | 1.1% | 0 | 0 | 3.22 | App 现用高质量档：Omnilingual 1B CTC v2 int8 |
| qwen3-06 | 3.0% | 2.3% | 1 | 0 | 23.34 | Qwen3-ASR 0.6B int8（App 普通话高质量档已在用；公开成绩印尼 FLEURS 7.9、口语 17.6，菲律宾 36.1） |
| dolphin-small | 9.4% | 1.1% | 0 | 0 | 0.92 | Dolphin small CTC（东方 40 语，含印尼、他加禄；k2 官方 int8） |
| omni300 | 4.7% | 1.6% | 0 | 0 | 1.36 | App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语） |
| scicom-tdt | 5.5% | 1.4% | 1 | 0 | 1.49 | Scicom Tiny Malaysian STT：Zipformer 转写器 42M（马来/英/华/淡米尔，含马来西亚口语、电话音），Apache-2.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Romantisisme memiliki elemen determinisme budaya yang cukup besar, diambil dari penulis seperti Goethe, Fichte, dan Schlegel.
  - omni300（19%）：romantisisme memiliki elemen determinisme budaya yang cukup besar diambil dari penulis seperti, gowese fixte dan skagle
- **fleurs** 参考：Romantisisme memiliki elemen determinisme budaya yang cukup besar, diambil dari penulis seperti Goethe, Fichte, dan Schlegel.
  - omni300（19%）：romantisisme memiliki elemen determinisme budaya yang cukup besar diambil dari penulis seperti cote vice dan slegl
- **shunya_id** 参考：di utara wilayah ini berbatasan dengan sahel dan di selatan serta barat berbatasan dengan samudera atlantik
  - qwen3-06（0%）：Di utara wilayah ini berbatasan dengan Sahel dan di selatan serta barat berbatasan dengan Samudera Atlantik.
  - omni300（19%）：di utara wilayah ini berbatasan dengan sahel dan diselatan serta barat berbatasan dengan samudra atlantik
- **shunya_id** 参考：eropa adalah benua yang relatif kecil tapi memiliki banyak negara merdeka dalam kondisi normal bepergian ke sejumlah negara ini mewajibkan kita mengajukan visa dan melalui proses pemeriksaan paspor lebih dari sekali
  - qwen3-06（23%）：Eropa adalah penuh yang relatif kecil tapi memiliki banyak negara mertika dalam kondisi normal. Pergian kesimpulan negara ini mewajibkan kita mengajukan visa, dan mengalami proses pemeriksaan pasport lebih dari sekali.
  - omni300（35%）：europa adalah benoa yang relatif kecil tapi meliki banyak negara merdika dalam kondisi normalk pepergian keejunulah negara ini menwajibkan kita mengajukan visa, dan memelalui proses pemeriksaan passport lebih dari sekali

</details>

