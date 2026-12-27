# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：voxnexus-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 19.7（12.0/1.1/6.6，1.0%） | 37.2（18.7/3.6/14.9，5.0%） | 50.3（36.1/1.6/12.6，16.5%） |
| real:chime6 | 120 | 21.3（8.9/2.7/9.7，2.5%） | 55.3（32.9/2.1/20.2，20.0%） | 62.4（46.4/1.5/14.4，32.5%） |
| real:covost_en_zh | 500 | 15.7（3.5/1.0/11.2，1.2%） | 45.8（12.3/11.1/22.4，6.2%） | 48.0（21.6/3.9/22.5，12.2%） |
| real:earnings22 | 200 | 17.2（6.1/2.9/8.2，0.0%） | 32.9（14.0/3.8/15.1，4.0%） | 43.1（23.2/2.8/17.1，10.0%） |
| real:edacc | 350 | 20.3（10.4/2.3/7.6，1.4%） | 39.2（21.2/3.4/14.6，8.3%） | 50.9（34.0/2.2/14.7，12.9%） |
| real:fleurs | 600 | 9.0（1.1/1.2/6.7，0.0%） | 19.0（3.4/4.3/11.4，0.3%） | 34.2（15.2/2.1/16.9，4.5%） |
| real:nigerian_en | 120 | 23.0（10.7/1.2/11.0，0.0%） | 40.6（19.6/4.8/16.2，0.8%） | 53.9（38.9/0.6/14.4，17.5%） |
| real:peoples_speech | 150 | 18.3（7.6/4.7/6.0，0.0%） | 27.7（12.1/5.3/10.2，5.3%） | 39.5（24.1/3.0/12.4，12.7%） |
| real:svarah | 200 | 15.2（1.4/5.0/8.7，0.0%） | 27.2（5.9/6.1/15.3，1.5%） | 40.8（16.1/6.5/18.2，9.0%） |
| synth:daily | 44 | 4.9（1.3/0.2/3.4，0.0%） | 20.7（6.3/3.3/11.1，0.0%） | 40.1（22.1/2.8/15.2，9.1%） |
| synth:date | 74 | 3.7（0.8/0.5/2.4，0.0%） | 21.5（7.1/3.6/10.8，1.4%） | 33.2（21.9/0.6/10.7，10.8%） |
| synth:fast | 191 | 14.0（3.4/3.2/7.4，0.5%） | 28.0（9.0/4.6/14.4，3.1%） | 39.9（23.2/2.0/14.6，14.7%） |
| synth:intimate | 367 | 7.8（2.2/2.0/3.6，0.0%） | 20.2（5.6/5.2/9.4，0.5%） | 32.7（19.2/1.7/11.8，7.9%） |
| synth:real | 490 | 10.9（2.1/3.2/5.5，0.2%） | 24.0（6.1/5.9/12.0，3.9%） | 37.8（21.4/3.1/13.3，15.1%） |
| synth:travel | 165 | 13.8（2.1/4.6/7.2，0.0%） | 19.7（4.0/5.4/10.3，0.0%） | 34.2（16.8/3.5/13.9，6.1%） |
| real:全部 | 2440 | 15.3（5.3/2.1/7.9，0.7%） | 31.4（11.9/5.0/14.4，4.8%） | 43.2（24.1/2.6/16.5，11.6%） |
| synth:全部 | 1331 | 10.5（2.2/2.9/5.4，0.2%） | 22.7（6.2/5.2/11.3，2.1%） | 36.0（20.4/2.5/13.2，11.5%） |
| 全部 | 3771 | 13.9（4.4/2.3/7.2，0.5%） | 28.8（10.3/5.0/13.5，3.8%） | 41.1（23.0/2.6/15.5，11.6%） |

实时率 0.037（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.7 | 25.8 | 37.7 |
| B 人工转写 | 1070 | 18.8 | 36.7 | 48.2 |
| C 弱参考 | 270 | 20.4 | 33.5 | 45.9 |
| S 合成台词 | 1331 | 10.5 | 22.7 | 36.0 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 24.2（141） | 35.9（126） | 54.4（133） | 76.9（138） | 47.5（538） |
| 街道车流 | 21.2（140） | 32.2（148） | 38.8（149） | 62.6（128） | 38.3（565） |
| 公交地铁 | 20.8（155） | 26.1（122） | 33.7（102） | 45.9（122） | 31.2（501） |
| 音乐电视 | 21.9（136） | 39.3（162） | 63.5（131） | 88.1（122） | 51.7（551） |
| 风声雨声 | 21.9（141） | 24.8（131） | 35.8（129） | 46.8（135） | 32.6（536） |
| 室内底噪 | 22.6（139） | 30.1（156） | 43.5（118） | 53.3（125） | 36.8（538） |
| 人群嘈杂 | 22.1（146） | 33.8（139） | 58.6（128） | 84.8（129） | 49.0（542） |
| 全部 | 22.1 | 31.9 | 47.4 | 64.9 | 41.1 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.7/1.5/6.1，0.0%） | 32.2（11.2/5.8/15.2，2.0%） | 46.1（21.2/3.0/21.9，6.0%） |
| real:chime6 | 120 | 22.0（6.8/2.8/12.3，1.7%） | 62.7（19.4/8.1/35.3，9.2%） | 62.1（29.1/3.2/29.8，15.0%） |
| real:covost_en_zh | 500 | 9.3（1.9/0.5/6.9，1.0%） | 41.3（6.1/12.6/22.7，3.4%） | 45.4（12.9/6.7/25.8，6.8%） |
| real:earnings22 | 200 | 22.3（6.6/6.2/9.5，0.5%） | 30.4（9.6/5.0/15.8，2.0%） | 41.1（14.9/4.7/21.5，3.0%） |
| real:edacc | 350 | 18.6（8.1/3.1/7.4，1.1%） | 38.8（15.8/5.4/17.7，4.9%） | 48.3（24.2/3.5/20.6，8.3%） |
| real:fleurs | 600 | 5.0（0.9/0.6/3.5，0.0%） | 9.9（1.2/2.7/6.1，0.2%） | 26.4（9.1/2.3/15.0，2.8%） |
| real:nigerian_en | 120 | 20.3（8.9/1.8/9.6，0.0%） | 38.7（14.2/6.2/18.4，0.8%） | 55.1（32.4/2.5/20.2，11.7%） |
| real:peoples_speech | 150 | 17.3（7.1/3.7/6.4，0.7%） | 26.1（10.6/5.4/10.1，2.0%） | 35.0（17.8/3.1/14.1，6.0%） |
| real:svarah | 200 | 12.7（1.2/4.8/6.7，0.0%） | 22.6（2.3/5.6/14.6，0.5%） | 37.3（7.3/6.8/23.2，3.5%） |
| synth:daily | 44 | 3.4（0.8/0.8/1.9，0.0%） | 19.4（1.6/4.1/13.8，0.0%） | 39.2（20.7/1.9/16.6，9.1%） |
| synth:date | 74 | 3.5（0.2/0.5/2.8，0.0%） | 25.6（7.9/4.8/12.8，2.7%） | 33.2（16.9/1.6/14.6，6.8%） |
| synth:fast | 191 | 11.9（2.4/3.3/6.1，0.5%） | 29.4（6.4/6.7/16.3，3.7%） | 42.6（18.4/2.9/21.2，8.9%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.5（4.7/5.6/12.2，0.3%） | 33.6（14.9/3.4/15.4，4.9%） |
| synth:real | 490 | 6.5（1.2/2.1/3.2，0.2%） | 24.1（5.2/5.9/12.9，2.4%） | 37.6（15.1/4.0/18.5，7.6%） |
| synth:travel | 165 | 12.0（3.8/3.0/5.1，0.0%） | 19.0（4.8/5.4/8.8，0.0%） | 33.5（13.0/3.9/16.6，1.8%） |
| real:全部 | 2440 | 12.6（4.0/2.3/6.3，0.5%） | 26.9（7.7/5.4/13.8，2.4%） | 38.9（15.8/3.7/19.4，6.0%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.8，0.2%） | 23.6（5.2/5.7/12.6，1.7%） | 36.5（15.6/3.4/17.5，6.3%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.9（7.0/5.5/13.5，2.1%） | 38.2（15.7/3.6/18.9，6.1%） |

实时率 0.211（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.1 | 17.8 | 31.2 |
| B 人工转写 | 1070 | 17.8 | 35.1 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.7 | 44.0 |
| S 合成台词 | 1331 | 8.2 | 23.6 | 36.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.0（141） | 33.2（126） | 50.6（133） | 68.4（138） | 42.6（538） |
| 街道车流 | 18.3（140） | 29.3（148） | 34.6（149） | 58.4（128） | 34.7（565） |
| 公交地铁 | 16.4（155） | 23.7（122） | 27.9（102） | 40.4（122） | 26.7（501） |
| 音乐电视 | 21.6（136） | 43.6（162） | 67.0（131） | 90.0（122） | 54.1（551） |
| 风声雨声 | 18.5（141） | 19.9（131） | 29.0（129） | 44.7（135） | 28.4（536） |
| 室内底噪 | 17.6（139） | 28.9（156） | 37.0（118） | 48.5（125） | 32.7（538） |
| 人群嘈杂 | 19.2（146） | 32.7（139） | 56.6（128） | 82.7（129） | 47.0（542） |
| 全部 | 18.8 | 30.6 | 43.9 | 61.2 | 38.2 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.7%（7 句判错） | 99.8%（4 句判错） | 99.0%（24 句判错） |
| synth | 100.0%（0 句判错） | 99.7%（4 句判错） | 99.2%（11 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 82.2%，phone 66.5%，noisy 51.5%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.5 | 80.8 | 8.7 | 42.4 / 33.6 | — / — | 553ms |
| real:covost_en_zh | phone | 400 | 89.5 | 64.9 | 24.6 | 42.4 / 20.6 | — / — | 602ms |
| real:covost_en_zh | noisy | 400 | 89.5 | 62.1 | 27.4 | 42.4 / 17.9 | — / — | 552ms |
| real:fleurs | clean | 343 | 88.8 | 86.3 | 2.5 | 38.7 / 34.6 | — / — | 1280ms |
| real:fleurs | phone | 343 | 88.8 | 80.5 | 8.3 | 38.7 / 30.0 | — / — | 1279ms |
| real:fleurs | noisy | 343 | 88.8 | 70.6 | 18.2 | 38.7 / 23.5 | — / — | 1216ms |
| synth:daily | clean | 44 | 83.3 | 80.0 | 3.3 | 31.3 / 24.8 | 89% / 84% | 1311ms |
| synth:daily | phone | 44 | 83.3 | 72.7 | 10.6 | 31.3 / 20.4 | 89% / 72% | 1330ms |
| synth:daily | noisy | 44 | 83.3 | 62.9 | 20.4 | 31.3 / 14.3 | 89% / 42% | 1229ms |
| synth:date | clean | 74 | 85.5 | 82.6 | 2.9 | 31.0 / 27.6 | 96% / 88% | 1135ms |
| synth:date | phone | 74 | 85.5 | 74.4 | 11.1 | 31.0 / 20.9 | 96% / 69% | 1126ms |
| synth:date | noisy | 74 | 85.5 | 68.9 | 16.6 | 31.0 / 18.1 | 96% / 55% | 1003ms |
| synth:fast | clean | 191 | 80.7 | 73.5 | 7.2 | 26.1 / 20.1 | 86% / 74% | 1427ms |
| synth:fast | phone | 191 | 80.7 | 64.9 | 15.8 | 26.1 / 14.9 | 86% / 59% | 1357ms |
| synth:fast | noisy | 191 | 80.7 | 60.6 | 20.1 | 26.1 / 12.2 | 86% / 46% | 1282ms |
| synth:intimate | clean | 367 | 81.1 | 77.1 | 4.0 | 32.1 / 25.7 | 88% / 79% | 1269ms |
| synth:intimate | phone | 367 | 81.1 | 70.9 | 10.1 | 32.1 / 21.3 | 88% / 63% | 1211ms |
| synth:intimate | noisy | 367 | 81.1 | 64.0 | 17.1 | 32.1 / 16.7 | 88% / 49% | 1097ms |
| synth:real | clean | 490 | 84.8 | 79.4 | 5.4 | 34.1 / 27.7 | 90% / 75% | 1064ms |
| synth:real | phone | 490 | 84.8 | 71.2 | 13.6 | 34.1 / 21.9 | 90% / 60% | 1052ms |
| synth:real | noisy | 490 | 84.8 | 65.2 | 19.6 | 34.1 / 16.2 | 90% / 45% | 987ms |
| synth:travel | clean | 165 | 84.5 | 80.1 | 4.4 | 33.4 / 26.7 | 87% / 84% | 1611ms |
| synth:travel | phone | 165 | 84.5 | 75.6 | 8.9 | 33.4 / 23.6 | 87% / 77% | 1540ms |
| synth:travel | noisy | 165 | 84.5 | 66.4 | 18.0 | 33.4 / 19.7 | 87% / 56% | 1431ms |
| 方向 en→zh | clean | 743 | 89.2 | 83.3 | 5.8 | 40.7 / 34.0 | — / — | 891ms |
| 方向 en→zh | phone | 743 | 89.2 | 72.1 | 17.1 | 40.7 / 24.9 | — / — | 926ms |
| 方向 en→zh | noisy | 743 | 89.2 | 66.0 | 23.1 | 40.7 / 20.5 | — / — | 873ms |
| 全部 | clean | 2074 | 85.3 | 80.0 | 5.3 | 35.1 / 28.8 | 89% / 79% | 1123ms |
| 全部 | phone | 2074 | 85.3 | 71.4 | 13.9 | 35.1 / 22.3 | 89% / 64% | 1113ms |
| 全部 | noisy | 2074 | 85.3 | 65.0 | 20.3 | 35.1 / 17.8 | 89% / 48% | 1034ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：2 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点不太确定。我觉得咱们或许就先放到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就等到明天吧。）；另有 57 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 417/510 | 352/510 | 84% | 0/584 | 0/743 | 1/92 |
| en | 外放 | 417/510 | 261/510 | 63% | 0/584 | 1/743 | 1/92 |
| en | 嘈杂 | 417/510 | 204/510 | 49% | 0/584 | 0/743 | 1/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 70 条）</summary>

- 误判（phone）en-fleurs-00196 Some atoms have unstable nuclei which means that they tend to break apart with little or no nudging. ｜ 听成 Some atoms have a single new there, which means that they tend to break apart with little or no edging.
- 听错带偏（noisy）en-real16-08@n Did you feed the cat? She's been meowing all morning. ｜ 听成 Did you feed the cat? She's been yelling all morning.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 没进 en-h2after1-05@n You squirted all over me. Honestly, hottest thing I've ever seen. ｜ 听成 You squirted all over me, honestly, hottest thing I've ever seen.
- 没进 en-h2climax2-05@n Oh... oh my god. My legs are shaking. I can't feel my toes. ｜ 听成 Oh my God, my legs are shaking. I can't feel my toes.
- 没进 en-h2climax2-06@n That was something else. I think the neighbors are clapping. ｜ 听成 That was something else. I think the neighbors are clapping.
- 没进 en-h2dirty2-06@n Go. And don't you dare moan when I make you come. ｜ 听成 Go and don't you dare moan when I make you come?
- 没进 en-h2foreplay1-02@n Sorry. You just look so good in that dress, I can't keep my hands off you. ｜ 听成 Sorry. You just look so good in that dress. I can't keep my hands off you.
- 没进 en-h2foreplay1-03@n Then use them properly. Take your time, I want to feel every second of it. ｜ 听成 Then use them properly. Take your time. I want to feel every second of it.
- 没进 en-h2meetup1-04@n Cute. You vers? I wanna get fucked tonight, not just blow you. ｜ 听成 Uverse. I want to get fuck tonight. Not just blow you.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 An hour's fine. What's your rate and what's included?
- 没进 en-i01-04@n Yes, daddy. Should I wear the black lace thing, or nothing at all? ｜ 听成 Or idiot. Yes. Should I wear the black lace thing or nothing at all?
- 没进 en-i01-05@n Nothing. I'm gonna take my time with you tonight. ｜ 听成 I'm gonna take my time with you tonight.
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Lie back, baby. I want to grow down on you.
- 没进 en-i02-02@n Oh god, yes. Use your tongue, right on my clit. ｜ 听成 Oh God, yes, use your tongue right on my clip.
- 没进 en-i06-03@f Put me on speaker and take your panties off. ｜ 听成 Put me on speaker and take your plannings off.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of it
- 没进 en-i10-04@f No, I loved it. My ass is gonna be red tomorrow, though. ｜ 听成 No, I loved it. My ass is going to be red tomorrow, though.
- 没进 en-i10-07@f You're insatiable. Give me ten minutes to recover. ｜ 听成 You're insatiable. Give me ten minutes to recover.
- 没进 en-i10-08@f Fine. But next time I get to be on top. ｜ 听成 Fine, but next time I get to be on top.
- 没进 en-i10-03@n Did I go too hard when I spanked you? ｜ 听成 Did I go too hard when I spanked you?
- 没进 en-i10-04@n No, I loved it. My ass is gonna be red tomorrow, though. ｜ 听成 No, I loved it. My ass is going to be red tomorrow, though.
- 没进 en-i10-07@n You're insatiable. Give me ten minutes to recover. ｜ 听成 You are insatiable. Give me ten minutes to recover.
- 没进 en-i10-08@n Fine. But next time I get to be on top. ｜ 听成 Fine, but next time I get to be on top.
- 没进 en-real07-01@f Are you daddy's little slut? ｜ 听成 Are you Daddy's little slug?
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little slum?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little horr.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, eighty-eight. You're making me so honey.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm gonna read the passage out loud. So please call Stella, ask her to bri | 1640% |
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPID seven six eight nine nine two three three seven five th | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to. | 140% |
| en-earnings22-00112 | Also good question. | That was a good question, Wait | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they were. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-edacc-00157 | I watched the spongebob |  | 100% |
| en-ami_ihm-00054 | When it needs to be loaded |  | 100% |
| en-ami_ihm-00168 | I think is but what whatever |  | 100% |
| en-peoples_speech-00085 | so nine hundred am david knows | Nine a.m. Nine a.m. | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Tee or tearing teeth are only men. | 100% |
| en-chime6-00042 | Just, can you add a little bit? |  | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.03 | +0.1 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.04 | +0.1 |
| 英语 | COMET 从录音 phone | 70.32 | 71.37 | +1.1 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 1 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 1 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 1 | +1.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 84.4 | -2.8 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 48.9 | -0.8 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 62.6 | +4.3 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.5 | +1.6 |
| 英语 | 关键信息命中 noisy | 44.4 | 48.4 | +4.0 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 64.3 | +8.7 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 2 | -1.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.6 | +0.0 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.9 | -0.1 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.9 | +0.0 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.5 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.6 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 15.3 | -1.3 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 43.2 | +1.1 ⚠️ 退步 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 31.4 | +0.4 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.5 | -2.4 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 36.0 | -3.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 22.7 | -5.1 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.7 | -0.1 |
| 英语 | 语种判断 real noisy | 99.0 | 99.0 | +0.0 |
| 英语 | 语种判断 real phone | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.7 | -0.1 |

退步 2 项：en 普通台词被判成人话（纯普通对话+真人单句）phone；en 识别错误率 standard real:全部 noisy
