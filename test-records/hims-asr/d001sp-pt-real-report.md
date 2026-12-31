# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 250 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 葡萄牙语（pt）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | commonvoice | coraa_mupe | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|
| pt-cohere2nano-cap | 15.7 | 7.2（3.3） | 8.2 | 3.4（1.4） | 5.5（2.1） | 15.7（8.7） | 0.199 | 518.0 | 750 |
| pt-parakeet3 | 19.7 | 8.2（4.0） | 11.5 | 5.6（2.5） | 9.3（4.1） | 19.7（12.3） | 0.197 | 671.6 | 1121 |
| pt-parakeet3-br | 14.4 | 8.3（4.6） | 9.2 | 5.3（2.8） | 7.8（3.8） | 14.4（9.2） | 0.148 | 670.6 | 750 |
| pt-parakeet3-br30 | 15.1 | 8.3（4.5） | 9.2 | 5.1（2.7） | 7.4（4.0） | 15.1（9.1） | 0.174 | 672.7 | 750 |
| pt-psy2-06b | 18.6 | 9.3（4.4） | 10.8 | 4.5（1.9） | 9.3（3.8） | 18.6（10.9） | 0.116 | 670.6 | 750 |
| pt-parakeet06-yv | 19.7 | 9.4（4.5） | 10.4 | 5.0（2.0） | 6.5（2.5） | 19.7（11.8） | 0.060 | 899.9 | 750 |
| pt-fastconf | 24.4 | 12.2（5.1） | 13.3 | 7.2（3.0） | 8.4（2.9） | 24.4（11.5） | 0.065 | 135.4 | 750 |
| pt-psy250 | 32.4 | 17.4（8.4） | 18.9 | 11.0（4.5） | 13.4（6.1） | 32.4（19.4） | 0.065 | 282.7 | 750 |
| pt-cohere2-cap | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| pt-cohere2nano-cap | 2.1% | 0.9% | 0 | 0 | 3.62 | Cohere Transcribe 2.0 Nano int8 + App 的补长重解（App 英、韩已在用） |
| pt-parakeet3 | 2.1% | 1.5% | 4 | 0 | 3.25 | NVIDIA Parakeet TDT 0.6B v3（欧洲 25 语含葡萄牙语，int8，带标点），CC-BY-4.0 |
| pt-parakeet3-br | 2.0% | 2.0% | 1 | 0 | 3.1 | Parakeet TDT 0.6B v3 巴西葡语微调（TAGARELA 播客口语，第三方 sherpa int8），CC-BY-4.0 |
| pt-parakeet3-br30 | 1.9% | 1.9% | 1 | 0 | 15.24 | Parakeet TDT 0.6B v3 巴西葡语微调 30 秒版（自报 11 个巴西葡语集平均词错 10.8%、口语 12.9%，onnx int8），CC-BY-4.0 |
| pt-psy2-06b | 2.7% | 1.1% | 6 | 0 | 10.93 | Tether TranscribePsy2 0.6B（2026-12，25 语，第三方 sherpa int8），Apache-2.0 |
| pt-parakeet06-yv | 3.3% | 1.0% | 1 | 0 | 17.45 | Parakeet TDT 0.6B 葡语微调（yuriyvnv，第三方 onnx int8），CC-BY-4.0 |
| pt-fastconf | 2.9% | 1.2% | 1 | 0 | 1.88 | NVIDIA FastConformer 葡语 RNN-T（115M，带标点，sherpa 官方转换），CC-BY-4.0 |
| pt-psy250 | 3.9% | 3.4% | 3 | 0 | 6.71 | Tether TranscribePsy 250M EU-sub（Parakeet v3 剪枝蒸馏，8 种欧洲语言，第三方 sherpa int8），Apache-2.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：O romantismo tinha um grande elemento de determinismo cultural, extraído de escritores como Goethe, Fichte e Schlegel.
  - pt-parakeet3（24%）：O romantismo tinha um grande elemento de determinismo cultural, extraído de escritores como Gothe, Fish, Esquelajo.
- **fleurs** 参考：Ele não definiu um valor para os cortes, falando que eles serão feitos de acordo com a produção econômica da China.
  - pt-parakeet3（0%）：Ele não definiu um valor para os cortes, falando que eles serão feitos de acordo com a produção econômica da China.
- **commonvoice** 参考：Facebook é uma das maiores redes sociais.
  - pt-parakeet3（0%）：Facebook é uma das maiores redes sociais.
- **commonvoice** 参考：VC (Venture Capital) é capital de risco.
  - pt-cohere2nano-cap（0%）：VC (Venture Capital) é capital de risco.
  - pt-parakeet3（0%）：Vc Venture Capital é capital de risco.
- **coraa_mupe** 参考：Não terminou o jogo.
  - pt-cohere2nano-cap（0%）：Não terminou o jogo.
  - pt-parakeet3（50%）：Não terminou em jogo, Yeah.
- **coraa_mupe** 参考：Tinha uma menina que tinha uma unha de um tamanho, ( ) um esmalte assim.
  - pt-cohere2nano-cap（23%）：Tinha uma menina que tinha uma unha de um tamanho e já tinha um esmalte assim.
  - pt-parakeet3（38%）：Tinha menino que tinha uma unha de um tamanho, já tinha meio um esmalte assim.

</details>

