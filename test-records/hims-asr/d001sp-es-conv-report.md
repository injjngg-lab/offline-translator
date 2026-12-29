# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 300 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 西班牙语（es）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | callhome_es | yodas_es | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|
| es-cohere2nano-cap | 21.7 | 22.6（14.9） | 21.7 | 26.9（18.6） | 16.6（10.8） | 0.118 | 518.0 | 408 |
| es-psy2-06b | 25.6 | 27.0（18.6） | 25.6 | 33.8（25.3） | 17.5（11.0） | 0.107 | 670.6 | 408 |
| es-parakeet3 | 27.1 | 28.2（20.1） | 27.1 | 33.9（25.1） | 20.2（14.3） | 0.114 | 671.6 | 408 |
| es-fastconf | 31.8 | 33.4（22.1） | 31.8 | 41.4（29.9） | 22.2（13.1） | 0.044 | 136.5 | 408 |
| es-psy250 | 35.9 | 37.5（25.1） | 35.9 | 45.9（32.6） | 25.9（16.4） | 0.065 | 282.7 | 408 |
| es-canary180m | 40.4 | 41.8（25.4） | 40.4 | 48.9（32.1） | 31.9（17.7） | 0.179 | 207.2 | 408 |
| es-parakeet11b-cv | 59.5 | 63.3（51.9） | 59.5 | 82.6（74.6） | 36.5（25.8） | 0.189 | 1117.0 | 408 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| es-cohere2nano-cap | 8.1% | 5.2% | 1 | 0 | 16.27 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解（App 英、韩已在用） |
| es-psy2-06b | 14.0% | 3.7% | 4 | 0 | 2.07 | Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8），Apache-2.0 |
| es-parakeet3 | 14.9% | 4.6% | 19 | 0 | 12.41 | NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含西班牙语，int8，带标点），CC-BY-4.0 |
| es-fastconf | 16.5% | 3.9% | 1 | 0 | 0.97 | NVIDIA FastConformer 西语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0 |
| es-psy250 | 17.8% | 6.3% | 5 | 0 | 1.7 | Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8），Apache-2.0 |
| es-canary180m | 11.4% | 15.3% | 0 | 0 | 1.21 | NVIDIA Canary 180M Flash（英西德法，int8），CC-BY-4.0 |
| es-parakeet11b-cv | 47.5% | 6.2% | 43 | 0 | 5.52 | projecte-aina Parakeet RNN-T 1.1B 西语（Common Voice 17 训 1270 小时，第三方 onnx int8，1.1 GB），CC-BY-4.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **callhome_es** 参考：Sí, yo estaba pensando que cuando yo vuelva probablemente me voy a meter al
  - es-cohere2nano-cap（21%）：Y estaba pensando que cuando yo vuelva probablemente me voy a meter al dolor.
  - es-psy2-06b（7%）：Sí, estaba pensando que cuando yo vuelva probablemente me voy a meter al
- **callhome_es** 参考：no ? ah puro mirar todavía
  - es-cohere2nano-cap（100%）：
  - es-psy2-06b（100%）：
- **yodas_es** 参考：quién es la que lo tiene. Hoy fui a pedírselo para tenerlo acá con nosotros y me dijo, "Terminado.
  - es-cohere2nano-cap（11%）：¿Quién es la que lo tiene? Hoy fui a pedir eso para tenerlo acá con nosotros y me dijo: ¿terminado?
  - es-psy2-06b（11%）：¿Quién es la que lo tiene? Hoy voy a pedirlo para tenerlo acá con nosotros y me dijo, terminado.
- **yodas_es** 参考：Vamos a la pauta y ya regresamos.
  - es-cohere2nano-cap（0%）：Vamos a la pauta y ya regresamos.
  - es-psy2-06b（0%）：Vamos a la pauta y ya regresamos.

</details>

