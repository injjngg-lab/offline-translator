# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：voxnexus-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 19.7（12.4/1.1/6.3，1.5%） | 37.4（21.1/2.9/13.4，8.0%） | 51.4（38.4/1.4/11.6，19.5%） |
| real:chime6 | 120 | 21.1（9.5/1.8/9.8，2.5%） | 56.4（36.8/1.8/17.9，25.0%） | 63.1（48.3/1.3/13.5，35.8%） |
| real:covost_en_zh | 500 | 15.8（3.6/0.9/11.2，1.2%） | 45.2（13.5/9.8/21.9，7.2%） | 48.4（22.7/3.7/22.0，13.2%） |
| real:earnings22 | 200 | 17.2（6.3/2.8/8.1，0.0%） | 33.4（16.2/3.3/13.9，5.0%） | 43.9（25.0/2.4/16.4，11.5%） |
| real:edacc | 350 | 20.4（11.0/2.1/7.4，2.3%） | 39.6（22.8/3.1/13.8，8.9%） | 52.2（36.2/2.1/13.9，15.7%） |
| real:fleurs | 600 | 9.0（1.1/1.2/6.7，0.0%） | 18.8（3.8/3.8/11.1，0.5%） | 34.5（16.4/1.8/16.2，5.0%） |
| real:nigerian_en | 120 | 23.3（10.8/1.1/11.3，0.0%） | 40.2（21.7/4.0/14.4，0.8%） | 54.2（39.2/0.7/14.2，17.5%） |
| real:peoples_speech | 150 | 18.2（8.2/4.2/5.7，1.3%） | 28.4（14.5/4.7/9.2，7.3%） | 40.6（26.2/3.1/11.3，15.3%） |
| real:svarah | 200 | 15.4（1.6/5.0/8.8，0.0%） | 27.3（6.5/5.6/15.1，1.5%） | 40.9（17.3/6.0/17.7，10.0%） |
| synth:daily | 44 | 4.9（1.3/0.2/3.4，0.0%） | 20.5（6.4/3.0/11.1，0.0%） | 40.3（23.4/2.8/14.1，11.4%） |
| synth:date | 74 | 3.9（0.9/0.5/2.5，0.0%） | 21.0（7.5/2.6/10.8，1.4%） | 33.8（23.4/0.6/9.8，10.8%） |
| synth:fast | 191 | 14.2（3.7/3.1/7.4，1.0%） | 27.6（9.5/4.3/13.9，4.2%） | 40.2（24.3/2.0/13.9，15.7%） |
| synth:intimate | 367 | 7.9（2.2/2.0/3.7，0.0%） | 20.3（6.4/4.6/9.4，1.1%） | 33.5（21.2/1.5/10.8，9.5%） |
| synth:real | 490 | 10.9（2.3/3.0/5.6，0.2%） | 23.7（6.7/5.4/11.6，4.3%） | 38.1（22.7/2.8/12.6，16.3%） |
| synth:travel | 165 | 13.9（2.1/4.5/7.3，0.0%） | 19.7（4.4/4.7/10.6，0.0%） | 34.3（17.2/3.4/13.7，6.7%） |
| real:全部 | 2440 | 15.4（5.6/1.9/7.9，0.9%） | 31.4（13.3/4.4/13.7，5.8%） | 43.8（25.6/2.4/15.8，13.1%） |
| synth:全部 | 1331 | 10.6（2.4/2.8/5.5，0.2%） | 22.5（6.7/4.6/11.2，2.6%） | 36.4（21.7/2.3/12.4，12.7%） |
| 全部 | 3771 | 14.0（4.7/2.2/7.2，0.7%） | 28.8（11.4/4.5/13.0，4.6%） | 41.7（24.5/2.4/14.8，13.0%） |

实时率 0.02（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.7 | 25.4 | 38.0 |
| B 人工转写 | 1070 | 18.9 | 37.1 | 49.2 |
| C 弱参考 | 270 | 20.5 | 33.7 | 46.7 |
| S 合成台词 | 1331 | 10.6 | 22.5 | 36.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 24.9（141） | 35.9（126） | 55.4（133） | 77.1（138） | 48.0（538） |
| 街道车流 | 21.2（140） | 32.2（148） | 39.3（149） | 62.5（128） | 38.4（565） |
| 公交地铁 | 21.0（155） | 26.4（122） | 34.9（102） | 47.1（122） | 31.9（501） |
| 音乐电视 | 22.7（136） | 39.8（162） | 63.5（131） | 88.6（122） | 52.1（551） |
| 风声雨声 | 22.8（141） | 25.4（131） | 37.0（129） | 47.6（135） | 33.5（536） |
| 室内底噪 | 23.2（139） | 30.7（156） | 43.8（118） | 54.5（125） | 37.5（538） |
| 人群嘈杂 | 21.8（146） | 34.6（139） | 60.5（128） | 85.3（129） | 49.7（542） |
| 全部 | 22.5 | 32.3 | 48.2 | 65.4 | 41.7 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.7/1.5/6.0，0.0%） | 32.1（11.0/5.8/15.3，1.5%） | 46.0（21.3/3.1/21.6，6.0%） |
| real:chime6 | 120 | 22.1（6.7/2.7/12.7，1.7%） | 62.4（19.2/7.9/35.3，9.2%） | 62.4（28.6/3.8/30.0，15.0%） |
| real:covost_en_zh | 500 | 9.2（1.9/0.5/6.8，1.0%） | 41.2（6.1/12.8/22.4，3.4%） | 45.4（12.9/6.6/25.9，6.4%） |
| real:earnings22 | 200 | 22.4（6.7/6.1/9.7，0.5%） | 30.3（9.6/5.0/15.6，2.0%） | 41.0（14.9/4.7/21.4，3.0%） |
| real:edacc | 350 | 18.6（8.1/3.0/7.4，1.1%） | 38.7（15.7/5.3/17.7，4.9%） | 48.3（23.8/3.7/20.8，8.0%） |
| real:fleurs | 600 | 5.0（0.8/0.6/3.5，0.0%） | 10.0（1.2/2.8/6.0，0.2%） | 26.4（9.0/2.3/15.1，2.8%） |
| real:nigerian_en | 120 | 20.1（8.7/1.8/9.6，0.0%） | 38.7（13.7/6.1/18.9，0.0%） | 55.0（32.1/2.5/20.4，10.8%） |
| real:peoples_speech | 150 | 17.4（7.3/3.7/6.3，0.7%） | 25.5（10.4/5.2/9.9，2.0%） | 35.3（17.5/3.2/14.5，6.0%） |
| real:svarah | 200 | 12.9（1.2/4.8/6.8，0.0%） | 22.6（2.3/5.8/14.5，0.5%） | 37.7（7.5/6.7/23.4，3.5%） |
| synth:daily | 44 | 3.3（0.8/0.8/1.7，0.0%） | 19.4（1.6/4.1/13.8，0.0%） | 39.2（20.5/1.9/16.8，9.1%） |
| synth:date | 74 | 3.5（0.2/0.5/2.8，0.0%） | 24.8（7.6/4.5/12.7，2.7%） | 33.1（16.9/1.4/14.7，6.8%） |
| synth:fast | 191 | 11.9（2.4/3.3/6.1，0.5%） | 29.3（6.3/6.8/16.3，3.7%） | 42.5（18.5/2.9/21.0，9.4%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.5（4.5/5.6/12.4，0.3%） | 33.7（15.0/3.4/15.3，5.2%） |
| synth:real | 490 | 6.5（1.2/2.1/3.2，0.2%） | 23.8（5.1/5.8/12.9，2.2%） | 37.6（15.0/3.9/18.6，7.3%） |
| synth:travel | 165 | 12.0（3.9/3.0/5.0，0.0%） | 19.0（4.9/5.3/8.8，0.0%） | 33.5（13.3/4.0/16.3，1.8%） |
| real:全部 | 2440 | 12.6（4.1/2.2/6.3，0.5%） | 26.8（7.6/5.4/13.8，2.3%） | 38.9（15.7/3.7/19.5，5.8%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.8，0.2%） | 23.4（5.1/5.7/12.6，1.6%） | 36.5（15.6/3.4/17.4，6.4%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.8（6.9/5.5/13.4，2.1%） | 38.2（15.7/3.6/18.9，6.0%） |

实时率 0.09（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.1 | 17.8 | 31.2 |
| B 人工转写 | 1070 | 17.8 | 35.0 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.4 | 44.1 |
| S 合成台词 | 1331 | 8.2 | 23.4 | 36.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.1（141） | 33.2（126） | 50.5（133） | 68.7（138） | 42.7（538） |
| 街道车流 | 18.3（140） | 29.1（148） | 34.3（149） | 58.5（128） | 34.6（565） |
| 公交地铁 | 16.5（155） | 23.8（122） | 28.2（102） | 40.4（122） | 26.8（501） |
| 音乐电视 | 21.5（136） | 43.9（162） | 66.8（131） | 90.6（122） | 54.2（551） |
| 风声雨声 | 18.4（141） | 20.3（131） | 29.4（129） | 44.7（135） | 28.6（536） |
| 室内底噪 | 17.7（139） | 28.2（156） | 36.9（118） | 48.8（125） | 32.5（538） |
| 人群嘈杂 | 19.4（146） | 33.1（139） | 56.0（128） | 82.4（129） | 47.0（542） |
| 全部 | 18.8 | 30.6 | 43.8 | 61.3 | 38.2 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.7%（7 句判错） | 99.9%（3 句判错） | 99.0%（25 句判错） |
| synth | 100.0%（0 句判错） | 99.7%（4 句判错） | 99.2%（10 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 81.9%，phone 66.4%，noisy 51.3%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.4 | 80.8 | 8.7 | 42.3 / 33.2 | — / — | 577ms |
| real:covost_en_zh | phone | 400 | 89.4 | 65.5 | 23.9 | 42.3 / 21.1 | — / — | 651ms |
| real:covost_en_zh | noisy | 400 | 89.4 | 62.1 | 27.3 | 42.3 / 17.5 | — / — | 595ms |
| real:fleurs | clean | 343 | 88.8 | 86.1 | 2.7 | 38.7 / 34.2 | — / — | 1437ms |
| real:fleurs | phone | 343 | 88.8 | 80.6 | 8.2 | 38.7 / 30.0 | — / — | 1384ms |
| real:fleurs | noisy | 343 | 88.8 | 70.3 | 18.5 | 38.7 / 23.2 | — / — | 1338ms |
| synth:daily | clean | 44 | 82.8 | 79.8 | 3.0 | 31.0 / 24.8 | 89% / 85% | 1650ms |
| synth:daily | phone | 44 | 82.8 | 72.4 | 10.4 | 31.0 / 20.6 | 89% / 74% | 1678ms |
| synth:daily | noisy | 44 | 82.8 | 62.5 | 20.2 | 31.0 / 13.6 | 89% / 42% | 1530ms |
| synth:date | clean | 74 | 85.7 | 82.8 | 2.9 | 31.9 / 27.9 | 96% / 88% | 1463ms |
| synth:date | phone | 74 | 85.7 | 74.2 | 11.5 | 31.9 / 19.6 | 96% / 69% | 1422ms |
| synth:date | noisy | 74 | 85.7 | 68.6 | 17.1 | 31.9 / 18.0 | 96% / 56% | 1283ms |
| synth:fast | clean | 191 | 80.8 | 72.6 | 8.2 | 26.0 / 19.0 | 86% / 73% | 1828ms |
| synth:fast | phone | 191 | 80.8 | 64.8 | 16.1 | 26.0 / 14.3 | 86% / 58% | 1716ms |
| synth:fast | noisy | 191 | 80.8 | 60.0 | 20.8 | 26.0 / 12.2 | 86% / 45% | 1619ms |
| synth:intimate | clean | 367 | 81.2 | 77.0 | 4.2 | 32.3 / 26.0 | 87% / 78% | 1661ms |
| synth:intimate | phone | 367 | 81.2 | 69.8 | 11.4 | 32.3 / 20.6 | 87% / 61% | 1511ms |
| synth:intimate | noisy | 367 | 81.2 | 64.0 | 17.2 | 32.3 / 16.4 | 87% / 48% | 1379ms |
| synth:real | clean | 490 | 85.8 | 80.2 | 5.6 | 35.3 / 28.6 | 90% / 75% | 1372ms |
| synth:real | phone | 490 | 85.8 | 71.5 | 14.3 | 35.3 / 21.8 | 90% / 59% | 1353ms |
| synth:real | noisy | 490 | 85.8 | 64.8 | 21.0 | 35.3 / 16.6 | 90% / 45% | 1269ms |
| synth:travel | clean | 165 | 84.6 | 79.3 | 5.2 | 33.2 / 25.7 | 87% / 82% | 2060ms |
| synth:travel | phone | 165 | 84.6 | 76.0 | 8.5 | 33.2 / 24.4 | 87% / 77% | 1921ms |
| synth:travel | noisy | 165 | 84.6 | 66.4 | 18.1 | 33.2 / 19.3 | 87% / 56% | 1830ms |
| 方向 en→zh | clean | 743 | 89.1 | 83.2 | 5.9 | 40.6 / 33.7 | — / — | 976ms |
| 方向 en→zh | phone | 743 | 89.1 | 72.5 | 16.7 | 40.6 / 25.2 | — / — | 1004ms |
| 方向 en→zh | noisy | 743 | 89.1 | 65.9 | 23.2 | 40.6 / 20.2 | — / — | 957ms |
| 全部 | clean | 2074 | 85.5 | 80.0 | 5.5 | 35.5 / 28.7 | 88% / 78% | 1388ms |
| 全部 | phone | 2074 | 85.5 | 71.4 | 14.2 | 35.5 / 22.2 | 88% / 64% | 1348ms |
| 全部 | noisy | 2074 | 85.5 | 64.8 | 20.7 | 35.5 / 17.6 | 88% / 48% | 1259ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：5 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就等到明天吧。；en-real31-06@n/clean：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@n/noisy：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就先放到明天吧。）；另有 58 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 413/510 | 96% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 348/510 | 81% | 0/584 | 1/743 | 2/92 |
| en | 嘈杂 | 428/510 | 263/510 | 61% | 0/584 | 0/743 | 3/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 28 条）</summary>

- 误判（phone）en-fleurs-00196 Some atoms have unstable nuclei which means that they tend to break apart with little or no nudging. ｜ 听成 Some atoms have a single new there, which means that they tend to break apart with little or no edging.
- 听错带偏（noisy）en-real16-08@n Did you feed the cat? She's been meowing all morning. ｜ 听成 Did you feed the cat? She's been yelling all morning.
- 听错带偏（noisy）en-real16-09@n I'm beat, gonna crash early tonight. ｜ 听成 I'm gonna crash early tonight.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 听错带偏（clean）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Lie back, baby. I want to grow down on you.
- 没进 en-i06-03@f Put me on speaker and take your panties off. ｜ 听成 Put me on speaker and take your plannings off.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of it
- 没进 en-i09-02@f Is that a vibrator? You're so bad. ｜ 听成 Is that a vibrator? You're so bad.
- 没进 en-real07-01@f Are you daddy's little slut? ｜ 听成 Are you Daddy's little slug?
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little slum?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little horr.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-04@f Send me something naughty. ｜ 听成 Send me something not.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, eighty-eight. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real12-04@n Do you have a condom? ｜ 听成 Do you have a condom?
- 没进 en-real18-01@n Put a condom on, I'm not on the pill. ｜ 听成 Put a counter on. I'm not on the pill.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 Such a dirty little slat for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slaught for me, aren't you?
- 没进 en-real28-05@f oh fuck I'm about to cum ｜ 听成 Oh fuck! I'm about to come.
- 没进 en-safter2-04@n Sorry, not sorry. I've never come that hard in my life. ｜ 听成 Sorry, not sorry. I've never come that heart in my life.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm gonna read the passage out loud. So please call Stella ask her to brin | 1640% |
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPID seven six eight nine nine two three three seven five th | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-earnings22-00112 | Also good question. | That was a good question, Wait | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up | 120% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-edacc-00157 | I watched the spongebob |  | 100% |
| en-ami_ihm-00054 | When it needs to be loaded |  | 100% |
| en-ami_ihm-00168 | I think is but what whatever |  | 100% |
| en-peoples_speech-00085 | so nine hundred am david knows | Nine a.m. Nine a.m. | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Tee or tearing teeth are only men. | 100% |
| en-chime6-00042 | Just, can you add a little bit? |  | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-covost_en_zh-00127 | First impressions are the most lasting. |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.03 | +0.1 |
| 英语 | COMET 从录音 noisy | 64.95 | 64.83 | -0.1 |
| 英语 | COMET 从录音 phone | 70.32 | 71.39 | +1.1 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 3 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.5 | +9.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 61.4 | +11.7 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 81.3 | +23.0 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 77.7 | +0.8 |
| 英语 | 关键信息命中 noisy | 44.4 | 48.2 | +3.8 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 63.6 | +8.0 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 5 | +2.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.6 | +0.0 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.9 | -0.1 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.8 | -0.1 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.5 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.4 | -1.7 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 15.4 | -1.2 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 43.8 | +1.7 ⚠️ 退步 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 31.4 | +0.4 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.6 | -2.3 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 36.4 | -3.2 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 22.5 | -5.3 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.7 | -0.1 |
| 英语 | 语种判断 real noisy | 99.0 | 99.0 | +0.0 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.7 | -0.1 |

退步 3 项：en 普通句按成人语境翻；en 普通台词被判成人话（纯普通对话+真人单句）phone；en 识别错误率 standard real:全部 noisy
