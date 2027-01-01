# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 300 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 葡萄牙语（pt）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | yodas_pt | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|
| pt-cohere2nano-cap | 19.6 | 19.6（12.1） | 19.6 | 19.6（12.1） | 0.170 | 518.0 | 300 |
| pt-parakeet3 | 22.2 | 22.2（13.8） | 22.2 | 22.2（13.8） | 0.161 | 671.6 | 300 |
| pt-psy2-06b | 22.2 | 22.2（13.8） | 22.2 | 22.2（13.8） | 0.127 | 670.6 | 300 |
| pt-parakeet3-br | 22.4 | 22.4（15.0） | 22.4 | 22.4（15.0） | 0.178 | 670.6 | 300 |
| pt-parakeet3-br30 | 22.5 | 22.5（13.8） | 22.5 | 22.5（13.8） | 0.157 | 672.7 | 300 |
| pt-parakeet06-yv | 25.0 | 25.0（15.6） | 25.0 | 25.0（15.6） | 0.074 | 899.9 | 300 |
| pt-fastconf | 30.2 | 30.2（15.5） | 30.2 | 30.2（15.5） | 0.057 | 135.4 | 300 |
| pt-psy250 | 32.3 | 32.3（19.9） | 32.3 | 32.3（19.9） | 0.071 | 282.7 | 300 |
| pt-cohere2-cap | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| pt-cohere2nano-cap | 4.5% | 5.2% | 0 | 0 | 2.63 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解（App 英、韩已在用） |
| pt-parakeet3 | 6.3% | 5.4% | 6 | 0 | 2.6 | NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含葡萄牙语，int8，带标点），CC-BY-4.0 |
| pt-psy2-06b | 7.3% | 4.3% | 9 | 0 | 2.2 | Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8），Apache-2.0 |
| pt-parakeet3-br | 6.2% | 5.9% | 2 | 0 | 2.72 | Parakeet TDT 0.6B v3 巴西葡语微调（TAGARELA 播客口语，第三方 sherpa int8），CC-BY-4.0 |
| pt-parakeet3-br30 | 6.1% | 5.9% | 0 | 0 | 3.1 | Parakeet TDT 0.6B v3 巴西葡语微调 30 秒版（自报 11 个巴西葡语集平均词错 10.8%、口语 12.9%，onnx int8），CC-BY-4.0 |
| pt-parakeet06-yv | 8.2% | 5.5% | 5 | 0 | 2.6 | Parakeet TDT 0.6B 葡语微调（yuriyvnv，第三方 onnx int8），CC-BY-4.0 |
| pt-fastconf | 8.1% | 4.9% | 0 | 0 | 1.23 | NVIDIA FastConformer 葡语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0 |
| pt-psy250 | 7.1% | 9.1% | 2 | 0 | 2.01 | Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8），Apache-2.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **yodas_pt** 参考：de ser dividido
  - pt-cohere2nano-cap（100%）：Dividido é...
  - pt-parakeet3（100%）：Dividido é.
- **yodas_pt** 参考：parte dos povos originarios então a cidade
  - pt-cohere2nano-cap（29%）：Dos povos originários. Então, a cidade...
  - pt-parakeet3（29%）：Dos povos originários. Então a cidade.

</details>

