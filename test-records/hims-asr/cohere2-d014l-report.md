# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 100 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 中文（zh）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | aishell5_dev | covost_zh_en | kespeech | magicdata_ramc | ramc_long | wenetspeech_meeting | wenetspeech_net | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| qwen3-asr | 15.1 | 10.9（10.9） | 11.7 | 7.7（7.7） | 31.9（31.9） | 7.9（7.9） | 10.4（10.4） | 11.5（11.5） | 12.3（12.3） | 7.4（7.4） | 4.6（4.6） | 0.170 | 984.2 | 800 |
| **app-zh** | 16.7 | 12.8（12.8） | 13.9 | 8.1（8.1） | 33.3（33.3） | 13.7（13.7） | 13.7（13.7） | 12.1（12.1） | 13.8（13.8） | 8.5（8.5） | 7.6（7.6） | 0.047 | 239.5 | 800 |
| cohere2 | 20.3 | 15.9（15.9） | 17.7 | 9.2（9.2） | 39.8（39.8） | 9.9（9.9） | 31.1（31.1） | 11.9（11.9） | 17.1（17.1） | 10.2（10.2） | 12.4（12.4） | 0.141 | 2148.2 | 800 |
| cohere2-nano | 26.0 | 20.8（20.8） | 23.1 | 11.1（11.1） | 46.8（46.8） | 14.7（14.7） | 39.7（39.7） | 17.6（17.6） | 22.5（22.5） | 15.6（15.6） | 17.0（17.0） | 0.043 | 518.0 | 800 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| qwen3-asr | 10.9（800） | 25.2（800） | 42.1（800） | 18.1 | 31.8 | 41.2 | 72.6 | 0.160 |
| **app-zh** | 12.8（800） | 29.4（800） | 44.6（800） | 23.2 | 35.2 | 42.6 | 73.1 | 0.046 |
| cohere2 | 15.9（800） | 25.9（800） | 43.6（800） | 22.6 | 32.3 | 41.4 | 73.4 | 0.136 |
| cohere2-nano | 20.8（800） | 35.1（800） | 51.9（800） | 27.8 | 40.5 | 53.0 | 81.7 | 0.041 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| qwen3-asr | 3.5% | 0.9% | 7 | 0 | 2.6 | Qwen3-ASR 0.6B int8（以前韩语整段 8.6%） |
| app-zh | 3.7% | 0.7% | 5 | 0 | 0.93 | App 现用标准档：SenseVoice 2024 |
| cohere2 | 5.1% | 1.1% | 5 | 0 | 8.93 | Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0） |
| cohere2-nano | 5.5% | 1.3% | 5 | 0 | 1.37 | Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：买一张万能卡（Wild Card）也有不少好处。带着这张卡，你可以进入南非的一些公园或全部的国家公园。
  - qwen3-asr（18%）：买一张万能卡也有不少好处。带着这张卡，你可以进入南非的一些公园，或全部的国家公园。
  - app-zh（18%）：买一张万能卡也有不少好处，带着这张卡，你可以进入南非的一些公园或全部的国家公园。
- **fleurs** 参考：国会从 2005 财年开始资助该扫黄倡议，并规定联邦调查局 (FBI) 必须指派 10 名探员专门打击成人色情。
  - qwen3-asr（13%）：国会从二零零五财年开始资助该扫黄倡议，并规定联邦调查局（FBI）必须指派十名探员专门打击成人色情。
  - app-zh（2%）：国会从2005财年开始资助该扫黄倡议，并规定联邦调查局FB必须指派10名探员，专门打击成人色情。
- **aishell5_dev** 参考：等我看一下。
  - qwen3-asr（0%）：等，我看一下。
  - app-zh（20%）：懂我看一下。
- **aishell5_dev** 参考：行行行行行。
  - qwen3-asr（0%）：行行行行行。
  - app-zh（0%）：行行行行行。
- **covost_zh_en** 参考：长治市长城列表列出位于中国山西省长治市的古代长城墙体及附属设施。
  - qwen3-asr（0%）：长治市长城列表列出位于中国山西省长治市的古代长城墙体及附属设施。
  - app-zh（0%）：长治市长城列表列出位于中国山西省长治市的古代长城墙体及附属设施。
- **covost_zh_en** 参考：一个国王和王后生了十二个儿子。
  - qwen3-asr（0%）：一个国王和王后生了十二个儿子。
  - app-zh（14%）：一个国王和王后生了12个儿子。
- **kespeech** 参考：与其说是免疫细胞自己找到时机
  - qwen3-asr（0%）：与其说是免疫细胞，自己找到时机。
  - app-zh（21%）：如其说是免疫细胞，自己找到实剂。
- **kespeech** 参考：就显得太过荒唐和不负责任了
  - qwen3-asr（0%）：就显得太过荒唐和不负责任了。
  - app-zh（0%）：就显得太过荒唐和不负责任了。
- **magicdata_ramc** 参考：是那种什么类型，动漫还是真人的
  - qwen3-asr（14%）：是那种什么类型？动漫的还是真人？
  - app-zh（0%）：是那种什么类型动漫还是真人的？
- **magicdata_ramc** 参考：那个小夫和那个胖虎老是
  - qwen3-asr（18%）：那个小福和那个胖虎老师。
  - app-zh（27%）：那个小福和那个潘虎老师。
- **ramc_long** 参考：第一次看的这种去电影院看的，就是这样子
  - qwen3-asr（11%）：第一次看这种，去电影院看的，就这样子。
  - app-zh（28%）：第一次看过这种去店员看的就这样子。
- **ramc_long** 参考：就是现在的电影，不光是有二D的嘛，还有三D的，你有没有去电影院
  - qwen3-asr（7%）：就现在的电影，不管是有二D的嘛，还有三D的，你有没有去电影院？
  - app-zh（11%）：就现在的电影不光是有2D的嘛，还有3D的，你有没有去电影院？
- **wenetspeech_meeting** 参考：然后提高了咱们自身的操作技术和水平嗯然后努力的将这些数据准确无误的展现出来然后及时的完成每一学期全校学生的费用核算录入工作
  - qwen3-asr（2%）：然后提高咱们自身的操作技术和水平，嗯，然后努力的将这些数据准确无误的展现出来，然后及时的完成每一学期全校学生的费用核算录入工作。
  - app-zh（2%）：然后提高咱们自身的操作技术和水平。嗯，然后努力的将这些数据准确无误的展现出来，然后及时的完成每一学期全校学生的费用核算录入工作。
- **wenetspeech_meeting** 参考：还有一种就是积分儿返利就是咱在超市买东西就可以获得相应积分儿他达到那积分儿就可以换一些相应礼品什么的
  - qwen3-asr（18%）：还有一种就是积分返利，就是咱在超市买东西，就可以获得相应积分，达到积分就可以换一些相应的礼品，是吧？
  - app-zh（16%）：还有一种就是积分返利，就是咱在超市买东西就可以获得相应积分，达了积分就可以换一些相应的礼品什么。
- **wenetspeech_net** 参考：林婷有种莫名的心动感
  - qwen3-asr（0%）：林婷有种莫名的心动感。
  - app-zh（10%）：林亭有种莫名的心动感。
- **wenetspeech_net** 参考：房子买在这里想读好的学校就必须要去交这八万块钱一年的学费否则
  - qwen3-asr（0%）：房子买在这里，想读好的学校，就必须要去交这八万块钱一年的学费，否则。
  - app-zh（3%）：房子买在这里，想读好的学校就必须要去交这8万块钱一年的学费，否则。

</details>

## 英语（en）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | ami_ihm | chime6 | covost_en_zh | earnings22 | edacc | nigerian_en | peoples_speech | sbcsae | svarah | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| cohere2 | 14.3 | 13.9（8.8） | 13.6 | 3.4（1.6） | 15.6（9.0） | 15.8（12.1） | 7.2（4.7） | 14.9（9.3） | 20.9（16.1） | 18.6（11.5） | 15.7（10.6） | 13.6（8.9） | 10.4（5.6） | 0.128 | 2148.2 | 1000 |
| cohere2-nano | 16.4 | 14.9（9.5） | 14.8 | 4.7（2.6） | 16.6（9.1） | 18.0（13.5） | 7.7（5.0） | 15.2（9.7） | 21.9（17.0） | 20.4（12.7） | 15.6（10.6） | 16.8（11.0） | 10.6（5.7） | 0.125 | 518.0 | 1000 |
| pk-unified-en | 17.9 | 15.8（10.6） | 15.6 | 5.7（2.9） | 13.0（8.2） | 18.5（14.6） | 9.5（5.6） | 19.3（14.8） | 22.5（17.5） | 21.5（13.7） | 14.3（9.8） | 19.9（14.8） | 11.9（6.4） | 0.108 | 663.0 | 1000 |
| voxnexus-en | 21.4 | 18.0（11.5） | 18.6 | 7.1（3.2） | 19.8（11.6） | 20.5（16.8） | 14.1（8.7） | 15.9（10.5） | 23.6（17.7） | 24.3（14.4） | 16.9（11.5） | 25.8（18.2） | 18.2（11.7） | 0.017 | 31.1 | 1000 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| cohere2 | 13.9（1000） | 20.6（1000） | 32.7（1000） | 15.6 | 28.2 | 33.5 | 54.9 | 0.124 |
| cohere2-nano | 14.9（1000） | 25.6（1000） | 38.3（1000） | 19.1 | 31.9 | 40.9 | 62.9 | 0.121 |
| pk-unified-en | 15.8（1000） | 27.5（1000） | 41.2（1000） | 20.4 | 35.5 | 45.4 | 65.2 | 0.105 |
| voxnexus-en | 18.0（1000） | 34.5（1000） | 46.9（1000） | 26.8 | 40.6 | 51.1 | 70.8 | 0.017 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| cohere2 | 5.8% | 2.9% | 2 | 0 | 10.82 | Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0） |
| cohere2-nano | 6.0% | 3.0% | 2 | 0 | 1.68 | Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包） |
| pk-unified-en | 6.9% | 2.7% | 14 | 0 | 2.56 | NVIDIA Parakeet Unified 英语 0.6B（非流式用法，int8；参照） |
| voxnexus-en | 7.5% | 2.7% | 15 | 0 | 1.1 | VoxNexus-ASR-en-24M v1 离线 int8（极快） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Cochamó Valley - Chile's premier climbing destination, known as the Yosemite of South America, with a variety of granite big walls and crags.
  - cohere2（9%）：Cochamo Valley, Chile's premier climbing destination, known as the Yosemite of South America, with a variety of granite brick, big walls, and crags.
  - cohere2-nano（9%）：Cochimo Valley, Chile's premier climbing destination, known as the Yosemite of South America, with a variety of granite brick, big walls, and crags.
- **fleurs** 参考：Be careful not to allow fabric to become too hot (which can cause shrinkage, or in extreme cases, scorch).
  - cohere2（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or, in extreme cases, scorch.
  - cohere2-nano（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or, in extreme cases, scorch.
- **ami_ihm** 参考：It's probably best and do as you said
  - cohere2（33%）：It's probably the best thing to do, as you said,
  - cohere2-nano（11%）：It's probably best than do, as you said.
- **ami_ihm** 参考：So so the remote control have to um lay in your hand
  - cohere2（17%）：So, so the remote control have to, lay in your hands,
  - cohere2-nano（25%）：So, so the remote control I have to, lay in your hands.
- **chime6** 参考：I have a bag going.
  - cohere2（80%）：How's everybody going?
  - cohere2-nano（100%）：Another bad coin.
- **chime6** 参考：Yeah I guess this is, yeah sure.
  - cohere2（71%）：Yeah, if you can open it. Yeah, sure.
  - cohere2-nano（29%）：Yeah, I guess you can. Yeah, sure.
- **covost_en_zh** 参考：And I'm certain you'll find it,"" the alchemist said.
  - cohere2（0%）："And I'm certain you'll find it," the Alchemist said.
  - cohere2-nano（0%）："And I'm certain you'll find it," the alchemist said.
- **covost_en_zh** 参考：The weight of the package was seen on the high scale.
  - cohere2（0%）：The weight of the package was seen on the high scale.
  - cohere2-nano（0%）：The weight of the package was seen on the high scale.
- **earnings22** 参考：At this time, we'll pause momentarily to assemble our roster.
  - cohere2（9%）：At this time, we will pause momentarily to assemble our roster.
  - cohere2-nano（0%）：At this time, we'll pause momentarily to assemble our roster.
- **earnings22** 参考：When can we expect next milestone there?
  - cohere2（14%）：What can we expect next milestone there?
  - cohere2-nano（43%）：Where can we expect the next milestone then?
- **edacc** 参考：Mm hmm I think pottery is more like my thing working with soil earth and a spinning that's very it looks very magnificent too
  - cohere2（28%）：I think pottery is more like my thing. Working with soil, earth, And the spinning, I think it looks very meditative, too.
  - cohere2-nano（20%）：Mm-hmm, I think pottery is more like my thing. Working with soil, earth, And the spinning, I think. It looks very manipulative, too.
- **edacc** 参考：To my children or or you know listen to what my husband is saying or just say you know goodbye to everybody and just start shopping
  - cohere2（31%）：To my children, or, listen to what my husband's saying, or just saying, goodbye to everybody, and just start.
  - cohere2-nano（31%）：To my children, or, listen to what my husband's saying, or just saying, goodbye to everybody, and just start.
- **nigerian_en** 参考：Calls to emergency services are not available.
  - cohere2（29%）：Coast emergency services are not available.
  - cohere2-nano（29%）：Cost emergency services are not available.
- **nigerian_en** 参考：Ndidi Dike first became interested in art as a very young child taking art classes in primary school.
  - cohere2（11%）：Indidike first became interested in art as a very young child, taking art classes in primary school.
  - cohere2-nano（11%）：Indididike first became interested in art as a very young child, taking art classes in primary school.
- **peoples_speech** 参考：if i moved what out of the track moved the pole vaulting and that on the other side of that track that would be an independent system out there which would not then in the future potentially affect the football field
  - cohere2（24%）：Move the pole vaulting in that on the other side of that track. That would be an independent system out there, which would not then in the future potentially affect the football field.
  - cohere2-nano（24%）：Move the pole vaulting in that on the other side of that track. That would be an independent system out there, which would not then in the future potentially affect the football field.
- **peoples_speech** 参考：in due time we will respond appropriately
  - cohere2（0%）：In due time, we will respond appropriately.
  - cohere2-nano（0%）：In due time, we will respond appropriately.
- **sbcsae** 参考：what made the interested in this case,
  - cohere2（29%）：What made it interesting in this case?
  - cohere2-nano（14%）：What made the interest in this case?
- **sbcsae** 参考：maybe the gate will open.
  - cohere2（0%）：Maybe the gate will open.
  - cohere2-nano（0%）：Maybe the gate will open.
- **svarah** 参考：disable autopay for my broadband
  - cohere2（40%）：Disable auto pay for my broadband.
  - cohere2-nano（0%）：Disable autopay for my broadband.
- **svarah** 参考：and as a means of emphasis on the issues
  - cohere2（11%）：As a means of emphasis on the issues.
  - cohere2-nano（11%）：As a means of emphasis on the issues.

</details>

## 日语（ja）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | anime_sfw | callhome_ja | commonvoice | hth_casual | jsut_jvs_cv | magichub_ja | reazonspeech | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| haas15-ja | 20.2 | 18.3（18.3） | 13.8 | 4.3（4.3） | 19.3（19.3） | 38.6（38.6） | 2.6（2.6） | 10.5（10.5） | 2.3（2.3） | 14.5（14.5） | 18.1（18.1） | 0.064 | 907.7 | 749 |
| cohere2 | 21.7 | 19.5（19.5） | 15.3 | 3.9（3.9） | 23.5（23.5） | 40.4（40.4） | 4.3（4.3） | 15.3（15.3） | 5.4（5.4） | 16.0（16.0） | 13.4（13.4） | 0.196 | 2148.2 | 749 |
| cohere2-nano | 22.8 | 20.8（20.8） | 16.8 | 5.9（5.9） | 25.1（25.1） | 40.4（40.4） | 7.4（7.4） | 16.5（16.5） | 6.8（6.8） | 16.9（16.9） | 15.3（15.3） | 0.088 | 518.0 | 749 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| haas15-ja | 18.3（749） | 25.5（749） | 37.1（749） | 27.2 | 33.3 | 41.5 | 50.1 | 0.062 |
| cohere2 | 19.5（749） | 25.3（749） | 36.1（749） | 25.4 | 31.6 | 40.9 | 51.0 | 0.189 |
| cohere2-nano | 20.8（749） | 30.1（749） | 41.1（749） | 28.4 | 36.1 | 46.4 | 58.7 | 0.086 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| haas15-ja | 8.1% | 4.8% | 10 | 0 | 1.96 | HAAS 日语 v1.5（第三方 sherpa int8 转换，对照 App 现用 v1.0） |
| cohere2 | 9.2% | 4.2% | 10 | 0 | 8.62 | Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0） |
| cohere2-nano | 9.2% | 4.6% | 11 | 0 | 2.08 | Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：自国以外の政府からの助言を参考にしてもかいまいませんが、そのような助言はその国の国民向けのものです。
  - haas15-ja（6%）：自国以外の政府からの助言を参考にしても構いませんが、そのような助言はその国の国民向けのものです。
  - cohere2（2%）：自国以外の政府からの助言を参考にしてもかまいませんが、そのような助言はその国の国民向けのものです。
- **fleurs** 参考：すべての名詞は、「あなた」を指す単語Sieと同様に、文の途中であっても常に大文字で始まります。
  - haas15-ja（7%）：すべての名詞は、あなたを指す単語cと同様に、文の途中であっても、常に大文字で始まります。
  - cohere2（7%）：すべての名詞は、あなたを指す単語Cと同様に、文の途中であっても常に大文字で始まります
- **anime_sfw** 参考：ふぁあッ、ああッ、あッ、あッ、あッ、ああああッッ！！も、ダメッ、あああッ、ダメぇ―！
  - haas15-ja（90%）：もうダメ
  - cohere2（97%）：もうそれ。
- **anime_sfw** 参考：わ、私達だけでも決められないですよ
  - haas15-ja（38%）：あ、あたしたちだけでも決められないですよ。
  - cohere2（19%）：あ私たちだけでも決められないですよ。
- **callhome_ja** 参考：うん そう だ よね
  - haas15-ja（0%）：うん、そうだよね。
  - cohere2（0%）：うんそうだよね。
- **callhome_ja** 参考：うん 七 十 一 ドル へえ な なんか ね うん ほら カナダ の ほら 小切手 アメリカ の 小切手 に 変え る 時 に 手数料 かかる でしょう うん ああ
  - haas15-ja（27%）：うーん、71ドル。なんかね、ほら、カナダのほら、小切手をアメリカの小切手に変える時に、手数料かかるでしょ。それ
  - cohere2（33%）：71ドルなんかね、ほら、カナダのほら、小切手をアメリカの小切手に変えるときに、手数料かかるでしょそれ
- **commonvoice** 参考：別にいいじゃんかよ。
  - haas15-ja（0%）：別にいいじゃんかよ。
  - cohere2（0%）：別にいいじゃんかよ。
- **commonvoice** 参考：チルドにすることで賞味期限が長くなる.
  - haas15-ja（0%）：チルドにすることで賞味期限が長くなる。
  - cohere2（0%）：チルドにすることで賞味期限が長くなる
- **hth_casual** 参考：昨日ね、体調が悪くて会社を休んだんだけど、
  - haas15-ja（0%）：昨日ね、体調が悪くて会社を休んだんだけど。
  - cohere2（0%）：昨日ね、体調が悪くて会社を休んだんだけど。
- **hth_casual** 参考：ぶー。ふふっ、うーん、武家諸法度。
  - haas15-ja（54%）：グー、武家諸法度
  - cohere2（85%）：グー、武家書ハット。
- **jsut_jvs_cv** 参考：和歌山県橋本市
  - haas15-ja（0%）：和歌山県橋本市
  - cohere2（0%）：和歌山県橋本市
- **jsut_jvs_cv** 参考：ディオニューソスの、寵愛を受ける、オイネウス王と、妃、アルタイアーの間に、カリュドーンの王女として、生を受けた。
  - haas15-ja（0%）：ディオニューソスの寵愛を受けるオイネウス王と妃アルタイアーの間に、カリュドーンの王女として生を受けた。
  - cohere2（2%）：ディオニューソスの寵愛を受けるオイネウス王と妃アルタイヤーの間にカリュドーンの王女として生を受けた。
- **magichub_ja** 参考：ああそうやな。
  - haas15-ja（0%）：ああ、そうやな。
  - cohere2（0%）：ああ、そうやな。
- **magichub_ja** 参考：オッケーお願いします。
  - haas15-ja（0%）：オッケーお願いします。
  - cohere2（40%）：OKお願いします。
- **reazonspeech** 参考：ゲーム用パソコンがずらり。
  - haas15-ja（0%）：ゲーム用パソコンがずらり。
  - cohere2（0%）：ゲーム用パソコンがずらり。
- **reazonspeech** 参考：エピソードの中にあった言葉を取り入れたいと思います。
  - haas15-ja（32%）：エピソードの中にあった言葉を取り入れたいと思います。はい、やってみると。
  - cohere2（0%）：エピソードの中にあった言葉を取り入れたいと思います。

</details>

## 韩语（ko）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | commonvoice | ksponspeech_clean | ksponspeech_other | magichub_ko | zeroth | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| cohere2 | 7.8 | 5.5（5.5） | 6.0 | 3.4（3.4） | 4.7（4.7） | 7.2（7.2） | 8.9（8.9） | 7.3（7.3） | 4.3（4.3） | 0.233 | 2148.2 | 600 |
| cohere2-nano | 9.6 | 6.7（6.7） | 7.4 | 4.2（4.2） | 6.5（6.5） | 8.7（8.7） | 10.7（10.7） | 9.3（9.3） | 5.0（5.0） | 0.062 | 518.0 | 600 |
| sv2024-ko | 13.5 | 8.9（8.9） | 10.0 | 7.1（7.1） | 9.9（9.9） | 13.4（13.4） | 15.3（15.3） | 11.9（11.9） | 2.2（2.2） | 0.034 | 239.5 | 600 |
| qwen3-asr | 12.1 | 8.9（8.9） | 9.9 | 5.9（5.9） | 11.1（11.1） | 12.1（12.1） | 12.3（12.3） | 11.8（11.8） | 5.9（5.9） | 0.207 | 984.2 | 600 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| cohere2 | 5.5（600） | 10.8（600） | 23.4（600） | 7.4 | 15.0 | 27.4 | 45.5 | 0.217 |
| cohere2-nano | 6.7（600） | 16.3（600） | 30.4（600） | 12.3 | 20.2 | 38.5 | 52.0 | 0.059 |
| sv2024-ko | 8.9（600） | 21.3（600） | 34.3（600） | 16.6 | 24.3 | 41.5 | 56.4 | 0.034 |
| qwen3-asr | 8.9（600） | 27.4（600） | 43.1（600） | 18.0 | 30.4 | 58.2 | 67.8 | 0.193 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| cohere2 | 1.9% | 0.5% | 0 | 0 | 8.42 | Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0） |
| cohere2-nano | 1.9% | 0.5% | 0 | 0 | 1.56 | Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包） |
| sv2024-ko | 3.7% | 1.0% | 0 | 0 | 0.84 | SenseVoice 2024 int8（App 中文用的那个）认韩语 |
| qwen3-asr | 1.9% | 0.6% | 0 | 0 | 2.31 | Qwen3-ASR 0.6B int8（以前韩语整段 8.6%） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：합금은 기본적으로 금속 두 개 이상의 혼합물이다. 주기율표 상에 원소가 많이 있다는 것을 잊지 마라.
  - cohere2（2%）：합금은 기본적으로 금속 두 개 이상의 혼합물이다. 주기율표상의 원소가 많이 있다는 것을 잊지 마라.
  - cohere2-nano（2%）：합금은 기본적으로 금속 두 개 이상의 혼합물이다. 주기율표상의 원소가 많이 있다는 것을 잊지 마라.
- **fleurs** 参考：남아프리카 공화국의 특정 공원 또는 남아프리카 공화국 국립공원 전체에 입장할 수 있는 와일드 카드를 구매하는 것이 이득일 수 있습니다.
  - cohere2（0%）：남아프리카 공화국의 특정 공원 또는 남아프리카 공화국 국립공원 전체에 입장할 수 있는 와일드 카드를 구매하는 것이 이득일 수 있습니다.
  - cohere2-nano（0%）：남아프리카 공화국의 특정 공원 또는 남아프리카 공화국 국립 공원 전체에 입장할 수 있는 와일드 카드를 구매하는 것이 이득일 수 있습니다.
- **commonvoice** 参考：그때도 김첨지가 오래간만에 돈을 얻어서 좁쌀 한 되와
  - cohere2（9%）：그때도 김첨치가 오래간만에 돈을 얻어서 좁쌀 한 대와.
  - cohere2-nano（14%）：그때 그 김첨치가 오래 간만에 돈을 얻어서 좁쌀 한 대와.
- **commonvoice** 参考：여호와 경외하기를 깨달으며 하나님을 알게 되리니
  - cohere2（0%）：여호와 경외하기를 깨달으며 하나님을 알게 되리니.
  - cohere2-nano（0%）：여호와 경외하기를 깨달으며 하나님을 알게 되리니.
- **ksponspeech_clean** 参考：어. 다시 봐도 돼. 그런 사람 많어.
  - cohere2（8%）：어 다시 봐도 돼 그런 사람 많아.
  - cohere2-nano（8%）：어 다시 봐도 돼 그런 사람 많아.
- **ksponspeech_clean** 参考：너 뭐 사야 되는지 알아?
  - cohere2（0%）：너 뭐 사야 되는지 알아?
  - cohere2-nano（11%）：또 뭐 사야 되는지 알아?
- **ksponspeech_other** 参考：뭐 업체에서 아마 지금은 단종된 빼빼로인데 두꺼운 빼빼로 알아? 초콜렛 되게 많이 묻혀져있는? 그런 거였어.
  - cohere2（2%）：뭐 업체에서 아마 지금은 단종된 빼빼로인데, 두꺼운 빼빼로 알아? 초콜릿 되게 많이 묻혀져 있는, 그런 거였어.
  - cohere2-nano（2%）：뭐 업체에서 아마 지금은 단종된 빼빼로인데, 두꺼운 빼빼로 알아? 초콜릿 되게 많이 묻혀져 있는, 그런 거였어.
- **ksponspeech_other** 参考：2학기에 복학을 해야 알맞는데 이번에 복학하면은 강좌를 몇 개 못들어 그래가지고 그냥 1년 휴학하는 게 깔끔해.
  - cohere2（4%）：이 학기에 복학을 해야 알맞는데 이번에 복학하면은 강좌를 몇 개 못 들어 그래가지고 그냥 일 년 휴학하는 게 깔끔해.
  - cohere2-nano（7%）：이 학기에 복학을 해야 알맞는데 이번에 복학하면은 강좌를 몇 개 못 들어. 그래가지고 그냥 일 년 추학하는 게 깔끔해.
- **magichub_ko** 参考：음 그치. 그런
  - cohere2（40%）：음 그렇지 그런.
  - cohere2-nano（40%）：음, 그렇지 그런.
- **magichub_ko** 参考：어 그치. 여가는 하면 할수록 난 좋- 그렇게 하나씩 배워가면은 삶의 질이 올라가는 것 같애.
  - cohere2（17%）：여가는 하면 할수록 난 좋고 그렇게 하나씩 배워가면 삶의 질이 올라가는 것 같아.
  - cohere2-nano（17%）：역시 여가는 하면 할수록 단초 그렇게 하나씩 배워가면은 삶의 질이 올라가는 것 같아.
- **zeroth** 参考：한 중견법조인은 성추행을 한 대학교수를 구속하면 그게 반 대학정서를 확산시키는 것이냐 고 반문하면서 사안을 있는 그대로 보면 된다
  - cohere2（0%）：한 중견 법조인은 성추행을 한 대학 교수를 구속하면 그게 반대학 정서를 확산시키는 것이냐고 반문하면서 사안을 있는 그대로 보면 된다.
  - cohere2-nano（5%）：한 중견 법조인은 성추행을 한 대학 교수를 구속하면 그게 반대학 정서를 확산시키는 것이냐고 반문하면서 사안을 잇는 구제로 보면 된다.
- **zeroth** 参考：이날 박창진 사무장은 내 지인으로부터 메신저 연락이 왔는데 나에 대한 찌라시가 돌고 있다고 한다고 전했다
  - cohere2（0%）：이날 박창진 사무장은 내 지인으로부터 메신저 연락이 왔는데 나에 대한 찌라시가 돌고 있다고 한다고 전했다.
  - cohere2-nano（0%）：이날 박창진 사무장은 내 지인으로부터 메신저 연락이 왔는데 나에 대한 찌라시가 돌고 있다고 한다고 전했다.

</details>

## 越南语（vi）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | bud500 | fpt_fosd | gigaspeech2 | lsvsc | vietmed | vimd | vivos | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **app-vi** | 10.8 | 10.3（8.2） | 9.5 | 9.4（7.4） | 3.2（2.7） | 9.4（7.1） | 10.5（7.4） | 9.4（7.3） | 20.0（17.6） | 9.7（8.0） | 4.3（2.4） | 0.031 | 34.2 | 800 |
| cohere2 | 12.9 | 10.8（8.9） | 10.5 | 4.7（3.9） | 5.2（4.2） | 13.6（10.8） | 11.7（9.7） | 11.3（9.2） | 21.2（19.1） | 10.7（8.7） | 5.8（3.4） | 0.134 | 2148.2 | 800 |
| cohere2-nano | 14.1 | 12.2（9.7） | 11.8 | 7.0（4.7） | 5.9（5.1） | 15.1（11.9） | 13.2（10.4） | 11.6（9.2） | 22.1（19.6） | 12.4（9.9） | 7.2（4.1） | 0.085 | 518.0 | 800 |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| **app-vi** | 10.3（800） | 21.4（800） | 34.8（800） | 16.7 | 28.6 | 35.6 | 55.8 | 0.031 |
| cohere2 | 10.8（800） | 13.1（800） | 26.0（800） | 11.7 | 18.8 | 25.3 | 46.0 | 0.131 |
| cohere2-nano | 12.2（800） | 18.7（800） | 33.4（800） | 15.8 | 25.9 | 34.2 | 55.2 | 0.084 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| app-vi | 4.2% | 2.4% | 2 | 0 | 0.7 | App 现用标准档：Zipformer 越南语 |
| cohere2 | 4.2% | 2.6% | 2 | 0 | 8.26 | Cohere Transcribe 2.0（2B int8，sakurasui v1 接口包，Apache-2.0） |
| cohere2-nano | 4.1% | 2.8% | 2 | 0 | 2.05 | Cohere Transcribe 2.0 Nano（450M int8，Sporer v1 接口包） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Về cơ bản, hợp kim là hỗn hợp của hai kim loại trở lên. Đừng quên rằng có nhiều nguyên tố trên bảng tuần hoàn.
  - app-vi（4%）：Về cơ bản hợp kim là hỗn hợp của hai kim loại cháy lên đừng quên rằng có nhiều nguyên tố trên bảng tuần hoàn
  - cohere2（4%）：Về cơ bản, hợp kim là hỗn hợp của 2 kim loại trở lên. Đừng quên rằng có nhiều nguyên tố trên bảng tuần hoàn.
- **fleurs** 参考：Chỉ huy cảnh sát Chandra Shekhar Solanki nói rằng những bị cáo đã xuất hiện tại tòa với khuôn mặt bị che kín.
  - app-vi（13%）：Chỉ huy cảnh sát janra seka solaki nói rằng những bị cáo đã xuất hiện tại tòa với khuôn mặt bị che kín
  - cohere2（4%）：Chỉ huy cảnh sát Chandra Shekhar-sulaki nói rằng những bị cáo đã xuất hiện tại tòa với khuôn mặt bị che kín.
- **bud500** 参考：nhưng cậu thay tôi chọn một phần quà đi
  - app-vi（0%）：Nhưng cậu thay tôi chọn một phần quà đi
  - cohere2（44%）：Nhưng cậu thay tôi chọn
- **bud500** 参考：thăm con nhưng ăn không cho anh vào nhà
  - app-vi（11%）：Thăm con nhưng an không cho anh vào nhà
  - cohere2（11%）：Thăm con nhưng An không cho anh vào nhà
- **fpt_fosd** 参考：vâng anh ấy có thể yêu cầu phục vụ phòng bây giờ không
  - app-vi（0%）：Vâng anh ấy có thể yêu cầu phục vụ phòng bây giờ không
  - cohere2（0%）：Vâng anh ấy có thể yêu cầu phục vụ phòng bây giờ không?
- **fpt_fosd** 参考：buổi tiệc của bạn như thế nào
  - app-vi（0%）：Buổi tiệc của bạn như thế nào
  - cohere2（0%）：Buổi tiệc của bạn như thế nào?
- **gigaspeech2** 参考：số hóa để nhà đầu tư có thể mở tài khoản online hay là thuận tiện cho việc rút hoặc là nộp tiền á thì nó cũng sẽ là những cái yếu tố mà nên cân nhắc
  - app-vi（3%）：Số hóa để nhà đầu tư có thể mở tài khoản online hay là thuận tiện cho việc rút hoặc là nộp tiền thì nó cũng sẽ là những cái yếu tố mà nên cân nhắc
  - cohere2（5%）：Số hóa để nhà đầu tư có thể mở tài khoản online hay là thuận tiện cho việc rút hoặc là nộp tiền thì nó cũng sẽ là những cái yếu tố mình nên cân nhắc
- **gigaspeech2** 参考：hệ thống nuôi trồng thủy sản tuần hoàn trong nuôi tôm gồm nhiều bể nuôi lót bạc và có mái che
  - app-vi（0%）：Hệ thống nuôi trồng thủy sản tuần hoàn trong nuôi tôm gồm nhiều bể nuôi lót bạc và có mái che
  - cohere2（5%）：Hệ thống nuôi trồng thủy sản tuần hoàn trong nuôi tôm gồm nhiều bể nuôi lót bạc và có mái
- **lsvsc** 参考：Với chủ đề vì một thế hệ trẻ em cao lớn chuẩn BMI đồng hành dinh dưỡng cùng con trong mùa dịch
  - app-vi（0%）：Với chủ đề vì một thế hệ trẻ em cao lớn chuẩn bmi đồng hành dinh dưỡng cùng con trong mùa dịch
  - cohere2（0%）：Với chủ đề vì một thế hệ trẻ em cao lớn chuẩn BMI đồng hành dinh dưỡng cùng con trong mùa dịch
- **lsvsc** 参考：Đừng tưởng kì kèo vài thứ lặt vặt là bần tiện nghe chẳng qua là đánh lạc hướng để bà chủ không chú ý tới pho tượng mà Tâm An thích.
  - app-vi（3%）：Đừng tưởng kỳ kèo vài thứ lặt vặt là bần tiện nghe chẳng qua là đánh lạc hướng để bà chủ không chú ý tới pho tượng mà tâm an thích
  - cohere2（16%）：Đừng tưởng kỳ kèo vài thứ lặt vặt là bần tiện nghe chẳng qua là đánh lạc hướng để bà chủ không chú ý tới pho tượng
- **vietmed** 参考：đối với trẻ mười lăm tháng tuổi thì nó nằm trong cái độ tuổi cho phép cấy ốc tai
  - app-vi（21%）：Thì đối với trẻ mười lăm tháng tuổi thì nó nằm trong cái độ tuổi cho phép
  - cohere2（42%）：Thì ờ đối với trẻ 15 tháng tuổi thì ờ nó nằm trong cái độ tuổi cho phép
- **vietmed** 参考：một vùng lãnh thổ một quốc gia nào đó để có thể được trải nghiệm những dịch vụ chăm sóc sức khỏe nhất định và hiện tại
  - app-vi（19%）：Đến với một vùng lãnh thổ một quốc gia nào đó để có thể được trải nghiệm những dịch vụ chăm sóc sức khỏe nhất định
  - cohere2（19%）：Đến với một vùng lãnh thổ một quốc gia nào đó để có thể được trải nghiệm những dịch vụ chăm sóc sức khỏe nhất định
- **vimd** 参考：Theo bản thân tôi, thì trong quá trình diễn tập này rất ý nghĩa và quan trọng đối với tôi và xã Mường Khiêng.
  - app-vi（17%）：Theo bản thân tôi trong quá trình diễn tập này rất ý nghĩa và quan trọng đối với tôi và trong xã mượng
  - cohere2（12%）：Theo bản thân tôi thì trong quá trình diễn tập này rất ý nghĩa và quan trọng đối với tôi và trong xã mông khiêng ạ
- **vimd** 参考：Em cảm thấy bản thân em học hỏi được thêm rất nhiều điều mới cũng như là luật giao thông. Để từ đó em cùng các bạn của em tuyên truyền thêm và nâng cao vì một xã hội an toàn.
  - app-vi（0%）：Em cảm thấy bản thân em học hỏi được thêm rất nhiều điều mới cũng như là luật giao thông để từ đó em cùng các bạn của em tuyên truyền thêm và nâng cao vì một xã hội an toàn
  - cohere2（5%）：Em cảm thấy bản thân em học hỏi được thêm rất nhiều điều mới cũng như là luật giao thông ờ để từ đó em cùng các bạn của em ờ tuyên truyền thêm và nâng cao vì một xã hội an toàn
- **vivos** 参考：cả đời chưa bao giờ tôi có cảm giác sung sướng như vậy
  - app-vi（0%）：Cả đời chưa bao giờ tôi có cảm giác sung sướng như vậy
  - cohere2（0%）：Cả đời chưa bao giờ tôi có cảm giác sung sướng như vậy.
- **vivos** 参考：tôi đã nhiều lần phản đối quyết liệt việc nước thải tuồn ra ngoài
  - app-vi（0%）：Tôi đã nhiều lần phản đối quyết liệt việc nước thải tuồn ra ngoài
  - cohere2（0%）：Tôi đã nhiều lần phản đối quyết liệt việc nước thải tuồn ra ngoài

</details>

