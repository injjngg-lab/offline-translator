# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 250 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 西班牙语（es）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | ciempiess | commonvoice | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|
| es-cohere2nano-cap | 9.9 | 5.8（2.4） | 5.4 | 2.6（1.0） | 9.9（4.7） | 3.7（1.3） | 0.204 | 518.0 | 750 |
| es-psy2-06b | 9.3 | 6.2（2.5） | 6.0 | 3.5（1.4） | 9.3（4.0） | 5.1（1.7） | 0.114 | 670.6 | 750 |
| es-parakeet3 | 18.7 | 8.3（4.4） | 9.5 | 4.7（2.4） | 18.7（11.4） | 5.2（2.0） | 0.195 | 671.6 | 1146 |
| es-fastconf | 14.6 | 9.5（4.4） | 8.5 | 6.4（3.3） | 14.6（6.8） | 4.7（1.7） | 0.035 | 136.5 | 750 |
| es-psy250 | 15.4 | 10.9（5.3） | 10.4 | 7.3（3.4） | 15.4（8.2） | 8.6（3.6） | 0.062 | 282.7 | 750 |
| es-canary180m | 18.0 | 11.2（4.8） | 10.7 | 5.6（2.2） | 18.0（8.1） | 8.3（3.9） | 0.190 | 207.2 | 750 |
| es-parakeet11b-cv | 36.4 | 18.5（10.7） | 15.7 | 6.5（2.5） | 36.4（24.4） | 4.2（1.5） | 0.184 | 1117.0 | 750 |
| es-cohere2-cap | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| es-cohere2nano-cap | 2.1% | 0.4% | 1 | 0 | 3.5 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解（App 英、韩已在用） |
| es-psy2-06b | 2.2% | 0.5% | 0 | 0 | 2.33 | Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8），Apache-2.0 |
| es-parakeet3 | 3.6% | 1.1% | 0 | 0 | 3.48 | NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含西班牙语，int8，带标点），CC-BY-4.0 |
| es-fastconf | 4.3% | 0.5% | 0 | 0 | 3.22 | NVIDIA FastConformer 西语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0 |
| es-psy250 | 3.4% | 2.2% | 0 | 0 | 1.77 | Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8），Apache-2.0 |
| es-canary180m | 2.0% | 4.6% | 0 | 0 | 4.49 | NVIDIA Canary 180M Flash（英西德法，int8），CC-BY-4.0 |
| es-parakeet11b-cv | 12.9% | 0.3% | 2 | 0 | 22.02 | projecte-aina Parakeet RNN-T 1.1B 西语（Common Voice 17 训 1270 小时，第三方 onnx int8，1.1 GB），CC-BY-4.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：El elemento del determinismo cultural se encontraba muy presente en el romanticismo, según estudiosos como Goether, Fichte y Schlegel.
- **fleurs** 参考：No mencionó una cifra para los recortes y manifestó que se harán en base a la producción económica de China.
- **ciempiess** 参考：como textos en prosa en el caso de las rondas que ella escribía pensando en sus en sus propias alumnas digo alumnas porque sobre todo trabajó en liceos para niñas
  - es-cohere2nano-cap（0%）：Como textos en prosa en el caso de las rondas que ella escribía pensando en sus en sus propias alumnas digo alumnas porque sobre todo trabajó en liceos para niñas
  - es-psy2-06b（0%）：como textos en prosa. En el caso de las rondas, que ella escribía pensando en sus en sus propias alumnas, digo alumnas porque sobre todo trabajó en liceos para niñas.
- **ciempiess** 参考：que que podamos seguirle no sé si si se dediquen a al derecho
  - es-cohere2nano-cap（15%）：Que que podamos seguirle, no sé si si se dedican al derecho.
  - es-psy2-06b（15%）：que que podamos seguirle, no sé si si se dedican al derecho.
- **commonvoice** 参考：La arquitectura republicana, al igual que la colonial, siguió las corrientes europeas.
- **commonvoice** 参考：Sus laderas orientales son más secas y suaves que las occidentales.
  - es-cohere2nano-cap（0%）：Sus laderas orientales son más secas y suaves que las occidentales.
  - es-psy2-06b（0%）：Sus laderas orientales son más secas y suaves que las occidentales.

</details>

