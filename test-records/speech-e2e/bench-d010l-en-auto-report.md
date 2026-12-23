# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 19.5（11.9/1.2/6.3，1.5%） | 37.2（19.6/3.7/13.9，7.0%） | 50.3（29.6/1.6/19.1，4.5%） |
| real:chime6 | 120 | 21.1（9.1/1.9/10.1，2.5%） | 55.6（34.1/2.1/19.4，21.7%） | 63.4（39.6/0.9/22.9，11.7%） |
| real:covost_en_zh | 500 | 15.7（3.4/1.0/11.3，1.2%） | 45.9（11.4/11.3/23.2，5.0%） | 46.5（15.6/4.6/26.3，3.8%） |
| real:earnings22 | 200 | 17.2（6.5/2.9/7.9，0.0%） | 32.1（14.2/3.3/14.6，3.0%） | 42.3（19.9/2.3/20.2，1.0%） |
| real:edacc | 350 | 20.1（10.1/2.2/7.8，2.3%） | 38.7（20.5/3.4/14.8，7.7%） | 51.2（30.8/2.3/18.1，2.6%） |
| real:fleurs | 600 | 9.0（1.1/1.2/6.7，0.0%） | 19.4（3.7/4.4/11.3，0.5%） | 30.2（9.5/2.0/18.6，0.2%） |
| real:nigerian_en | 120 | 23.3（10.2/1.2/11.9，0.0%） | 40.3（19.6/4.8/15.9，0.0%） | 56.1（35.5/0.9/19.8，4.2%） |
| real:peoples_speech | 150 | 18.4（7.9/4.6/5.9，1.3%） | 28.4（14.2/5.0/9.3，6.7%） | 40.3（20.3/3.9/16.2，4.7%） |
| real:svarah | 200 | 15.5（1.5/5.2/8.7，0.0%） | 27.3（5.7/6.2/15.4，1.5%） | 39.6（9.8/6.0/23.9，0.5%） |
| synth:daily | 44 | 5.0（1.3/0.5/3.3，0.0%） | 21.2（5.8/3.1/12.2，0.0%） | 39.5（19.0/1.4/19.1，2.3%） |
| synth:date | 74 | 3.9（0.9/0.5/2.5，0.0%） | 20.7（6.9/2.9/10.9，0.0%） | 34.1（16.9/0.9/16.2，2.7%） |
| synth:fast | 191 | 14.2（3.6/3.2/7.5，1.0%） | 27.7（8.4/4.7/14.6，3.7%） | 41.0（18.7/2.2/20.1，3.7%） |
| synth:intimate | 367 | 7.7（2.0/2.0/3.6，0.0%） | 20.7（5.7/5.3/9.7，1.1%） | 34.8（17.0/1.9/16.0，1.6%） |
| synth:real | 490 | 10.7（2.2/3.1/5.5，0.2%） | 23.9（6.3/5.8/11.8，3.5%） | 37.2（15.9/3.0/18.3，2.4%） |
| synth:travel | 165 | 14.0（2.0/4.6/7.4，0.0%） | 20.9（4.3/5.6/11.0，0.0%） | 34.5（14.8/3.0/16.7，1.2%） |
| real:全部 | 2440 | 15.3（5.3/2.0/8.0，0.9%） | 31.4（12.1/5.0/14.3，4.7%） | 41.8（19.2/2.7/19.9，2.7%） |
| synth:全部 | 1331 | 10.5（2.2/2.9/5.4，0.2%） | 22.9（6.2/5.2/11.5，2.1%） | 36.7（16.6/2.4/17.6，2.3%） |
| 全部 | 3771 | 13.9（4.4/2.3/7.2，0.7%） | 28.9（10.4/5.0/13.5，3.8%） | 40.3（18.4/2.6/19.3，2.6%） |

实时率 0.034（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.7 | 26.1 | 34.3 |
| B 人工转写 | 1070 | 18.7 | 36.4 | 48.1 |
| C 弱参考 | 270 | 20.5 | 33.7 | 47.4 |
| S 合成台词 | 1331 | 10.5 | 22.9 | 36.7 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 24.5（141） | 36.8（126） | 52.3（133） | 68.9（138） | 45.2（538） |
| 街道车流 | 20.8（140） | 31.2（148） | 39.7（149） | 57.7（128） | 37.1（565） |
| 公交地铁 | 20.5（155） | 26.7（122） | 33.2（102） | 46.4（122） | 31.3（501） |
| 音乐电视 | 22.8（136） | 42.1（162） | 60.8（131） | 83.4（122） | 51.0（551） |
| 风声雨声 | 22.5（141） | 26.9（131） | 36.0（129） | 48.5（135） | 33.8（536） |
| 室内底噪 | 22.1（139） | 31.2（156） | 43.7（118） | 54.4（125） | 37.3（538） |
| 人群嘈杂 | 21.8（146） | 32.5（139） | 52.9（128） | 78.9（129） | 45.8（542） |
| 全部 | 22.1 | 32.7 | 45.9 | 62.1 | 40.3 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.7/1.7/5.9，0.0%） | 31.8（11.0/5.7/15.1，1.5%） | 46.0（20.7/3.2/22.1，6.0%） |
| real:chime6 | 120 | 22.1（6.4/2.7/12.9，1.7%） | 63.0（19.8/8.1/35.0，10.0%） | 62.1（28.8/4.0/29.3，14.2%） |
| real:covost_en_zh | 500 | 9.0（1.9/0.4/6.7，1.0%） | 40.6（5.9/12.3/22.5，3.2%） | 45.2（12.8/6.4/26.0，6.4%） |
| real:earnings22 | 200 | 22.1（6.2/6.0/9.8，0.5%） | 30.4（9.5/5.2/15.7，2.0%） | 40.9（14.5/4.8/21.6，3.0%） |
| real:edacc | 350 | 18.3（7.8/3.0/7.4，0.9%） | 38.5（15.5/5.3/17.7，5.1%） | 48.3（23.6/3.6/21.1，8.3%） |
| real:fleurs | 600 | 5.0（0.8/0.7/3.5，0.0%） | 9.9（1.3/2.7/5.9，0.2%） | 26.3（9.2/2.1/15.0，2.8%） |
| real:nigerian_en | 120 | 20.1（8.7/1.8/9.6，0.0%） | 38.8（13.7/6.2/18.9，0.0%） | 55.2（31.9/2.7/20.6，10.8%） |
| real:peoples_speech | 150 | 17.5（7.6/3.7/6.2，0.7%） | 25.6（10.6/5.1/9.9，2.0%） | 35.3（17.7/3.3/14.4，6.0%） |
| real:svarah | 200 | 12.9（1.2/4.9/6.8，0.0%） | 22.7（2.4/5.8/14.4，0.5%） | 37.7（7.4/6.8/23.4，3.0%） |
| synth:daily | 44 | 3.3（0.8/0.8/1.7，0.0%） | 19.3（1.4/4.2/13.6，0.0%） | 38.6（19.9/2.2/16.5，9.1%） |
| synth:date | 74 | 3.6（0.2/0.5/2.9，0.0%） | 24.5（7.4/4.4/12.8，2.7%） | 32.8（16.9/1.4/14.5，6.8%） |
| synth:fast | 191 | 11.7（2.4/3.3/6.0，0.5%） | 29.0（6.2/6.8/16.1，3.1%） | 42.3（18.3/2.9/21.2，9.4%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.5（4.6/5.7/12.2，0.3%） | 33.7（14.8/3.5/15.4，5.2%） |
| synth:real | 490 | 6.5（1.2/2.1/3.2，0.2%） | 23.7（5.0/5.8/12.9，2.4%） | 37.5（15.4/3.8/18.3，7.6%） |
| synth:travel | 165 | 12.1（4.0/3.0/5.1，0.0%） | 19.0（4.9/5.3/8.9，0.0%） | 33.5（12.9/4.2/16.3，1.8%） |
| real:全部 | 2440 | 12.5（4.0/2.2/6.3，0.5%） | 26.7（7.6/5.4/13.7，2.4%） | 38.9（15.6/3.7/19.6，5.8%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.8，0.2%） | 23.3（5.1/5.7/12.6，1.6%） | 36.4（15.5/3.4/17.4，6.5%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.7（6.9/5.5/13.4，2.1%） | 38.2（15.6/3.6/18.9，6.0%） |

实时率 0.155（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.0 | 17.6 | 31.1 |
| B 人工转写 | 1070 | 17.6 | 34.9 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.5 | 44.2 |
| S 合成台词 | 1331 | 8.2 | 23.3 | 36.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.0（141） | 32.6（126） | 50.6（133） | 69.1（138） | 42.7（538） |
| 街道车流 | 18.5（140） | 29.0（148） | 34.1（149） | 58.0（128） | 34.5（565） |
| 公交地铁 | 16.4（155） | 23.6（122） | 28.0（102） | 40.0（122） | 26.6（501） |
| 音乐电视 | 21.2（136） | 42.7（162） | 67.0（131） | 90.4（122） | 53.8（551） |
| 风声雨声 | 18.5（141） | 20.3（131） | 28.9（129） | 44.8（135） | 28.5（536） |
| 室内底噪 | 17.8（139） | 28.3（156） | 37.5（118） | 49.3（125） | 32.9（538） |
| 人群嘈杂 | 19.0（146） | 33.6（139） | 56.3（128） | 82.3（129） | 47.0（542） |
| 全部 | 18.8 | 30.4 | 43.8 | 61.3 | 38.2 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.7%（7 句判错） | 99.9%（3 句判错） | 99.0%（25 句判错） |
| synth | 100.0%（0 句判错） | 99.8%（3 句判错） | 99.2%（10 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 82.2%，phone 66.3%，noisy 48.7%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.4 | 80.3 | 9.1 | 42.2 / 32.8 | — / — | 655ms |
| real:covost_en_zh | phone | 400 | 89.4 | 65.5 | 23.9 | 42.2 / 21.1 | — / — | 699ms |
| real:covost_en_zh | noisy | 400 | 89.4 | 63.3 | 26.1 | 42.2 / 18.1 | — / — | 641ms |
| real:fleurs | clean | 343 | 88.8 | 85.9 | 2.9 | 38.7 / 34.4 | — / — | 1501ms |
| real:fleurs | phone | 343 | 88.8 | 80.3 | 8.5 | 38.7 / 29.9 | — / — | 1516ms |
| real:fleurs | noisy | 343 | 88.8 | 72.9 | 15.9 | 38.7 / 24.6 | — / — | 1431ms |
| synth:daily | clean | 44 | 83.3 | 79.7 | 3.6 | 32.0 / 24.9 | 90% / 85% | 1251ms |
| synth:daily | phone | 44 | 83.3 | 71.2 | 12.1 | 32.0 / 19.6 | 90% / 71% | 1228ms |
| synth:daily | noisy | 44 | 83.3 | 63.3 | 20.0 | 32.0 / 13.7 | 90% / 41% | 1081ms |
| synth:date | clean | 74 | 85.6 | 82.8 | 2.8 | 31.6 / 28.2 | 96% / 88% | 1077ms |
| synth:date | phone | 74 | 85.6 | 74.0 | 11.6 | 31.6 / 20.0 | 96% / 72% | 1035ms |
| synth:date | noisy | 74 | 85.6 | 67.4 | 18.2 | 31.6 / 15.8 | 96% / 53% | 949ms |
| synth:fast | clean | 191 | 80.7 | 73.3 | 7.4 | 25.7 / 19.7 | 86% / 74% | 1331ms |
| synth:fast | phone | 191 | 80.7 | 64.2 | 16.5 | 25.7 / 14.9 | 86% / 58% | 1275ms |
| synth:fast | noisy | 191 | 80.7 | 59.9 | 20.9 | 25.7 / 10.7 | 86% / 40% | 1192ms |
| synth:intimate | clean | 367 | 81.1 | 77.1 | 3.9 | 32.2 / 26.3 | 87% / 79% | 1094ms |
| synth:intimate | phone | 367 | 81.1 | 69.7 | 11.4 | 32.2 / 20.9 | 87% / 61% | 1056ms |
| synth:intimate | noisy | 367 | 81.1 | 62.4 | 18.7 | 32.2 / 15.8 | 87% / 46% | 939ms |
| synth:real | clean | 490 | 85.6 | 80.2 | 5.5 | 35.0 / 28.5 | 90% / 75% | 926ms |
| synth:real | phone | 490 | 85.6 | 71.2 | 14.4 | 35.0 / 21.6 | 90% / 59% | 920ms |
| synth:real | noisy | 490 | 85.6 | 64.5 | 21.1 | 35.0 / 15.9 | 90% / 45% | 847ms |
| synth:travel | clean | 165 | 84.4 | 79.3 | 5.2 | 33.3 / 25.7 | 87% / 83% | 1537ms |
| synth:travel | phone | 165 | 84.4 | 75.4 | 9.0 | 33.3 / 24.4 | 87% / 75% | 1461ms |
| synth:travel | noisy | 165 | 84.4 | 67.5 | 17.0 | 33.3 / 20.6 | 87% / 56% | 1384ms |
| 方向 en→zh | clean | 743 | 89.1 | 82.9 | 6.3 | 40.6 / 33.5 | — / — | 1048ms |
| 方向 en→zh | phone | 743 | 89.1 | 72.3 | 16.8 | 40.6 / 25.1 | — / — | 1088ms |
| 方向 en→zh | noisy | 743 | 89.1 | 67.8 | 21.4 | 40.6 / 21.1 | — / — | 1015ms |
| 全部 | clean | 2074 | 85.5 | 80.0 | 5.5 | 35.3 / 28.8 | 89% / 78% | 1098ms |
| 全部 | phone | 2074 | 85.5 | 71.1 | 14.3 | 35.3 / 22.3 | 89% / 63% | 1092ms |
| 全部 | noisy | 2074 | 85.5 | 65.2 | 20.3 | 35.3 / 17.6 | 89% / 47% | 1007ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：6 条（en-real30-09@f/noisy：Flight 46 to the Chicago O'har → 46号航班飞芝加哥奥黑尔机场，现在于8点22分开始登机。；en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就等到明天吧。；en-real31-06@n/clean：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@n/noisy：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。）；另有 60 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 413/510 | 96% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 339/510 | 79% | 0/584 | 0/743 | 2/92 |
| en | 嘈杂 | 428/510 | 242/510 | 57% | 1/584 | 0/743 | 2/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 27 条）</summary>

- 听错带偏（noisy）en-real30-09@f Flight 462 to Chicago O'Hare is now boarding at gate 22B. ｜ 听成 Flight 46 to the Chicago O'hare is now boarding at 8,22 B.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 听错带偏（clean）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 误判（noisy）en-slook3-03@n Deeper. Go deeper, keep your back straight. Hold it right there. ｜ 听成 Deeper, go deeper. Keep your back straight. Hold it right there.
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
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slat for me, aren't you?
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
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred, one thousand. | 175% |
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
| 英语 | COMET 从录音 clean | 79.96 | 79.98 | +0.0 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.17 | +0.2 |
| 英语 | COMET 从录音 phone | 70.32 | 71.15 | +0.8 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 2 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.5 | +9.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 56.5 | +6.8 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 79.2 | +20.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.0 | +1.1 |
| 英语 | 关键信息命中 noisy | 44.4 | 46.7 | +2.3 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 63.4 | +7.8 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 6 | +3.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.5 | -0.1 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.9 | -0.1 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.7 | -0.2 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.4 | -1.6 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.3 | -1.8 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 15.3 | -1.3 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 41.8 | -0.3 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 31.4 | +0.4 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.5 | -2.4 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 36.7 | -2.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 22.9 | -4.9 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.7 | -0.1 |
| 英语 | 语种判断 real noisy | 99.0 | 99.0 | +0.0 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.8 | +0.0 |

退步 2 项：en 普通句按成人语境翻；en 普通台词被判成人话（纯普通对话+真人单句）noisy
