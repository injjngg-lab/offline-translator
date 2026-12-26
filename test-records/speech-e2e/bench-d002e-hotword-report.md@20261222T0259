# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：pk-unified-hw-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 18.4（10.4/1.2/6.8，0.0%） | 31.3（18.8/3.3/9.2，15.0%） | 46.4（33.7/1.9/10.8，22.5%） |
| real:chime6 | 120 | 20.5（7.9/2.5/10.1，1.7%） | 56.3（39.9/1.7/14.7，35.8%） | 59.3（44.1/1.3/13.8，36.7%） |
| real:covost_en_zh | 500 | 14.7（3.0/0.9/10.7，1.2%） | 31.4（13.5/5.1/12.9，11.6%） | 42.5（22.9/4.3/15.3，19.0%） |
| real:earnings22 | 200 | 16.6（5.8/2.7/8.1，0.0%） | 24.9（12.9/2.1/10.0，7.5%） | 37.5（23.8/2.0/11.8，16.0%） |
| real:edacc | 350 | 19.4（9.2/2.3/7.9，0.9%） | 36.8（23.6/2.6/10.6，16.3%） | 48.7（36.8/1.8/10.0，23.1%） |
| real:fleurs | 600 | 7.5（0.8/1.3/5.4，0.0%） | 8.9（1.8/1.7/5.4，0.3%） | 25.4（15.1/1.3/9.0，9.2%） |
| real:nigerian_en | 120 | 22.4（10.3/1.4/10.8，0.0%） | 37.5（24.7/2.5/10.2，5.0%） | 53.9（42.1/1.1/10.6，19.2%） |
| real:peoples_speech | 150 | 17.1（7.5/3.8/5.8，0.0%） | 22.5（12.3/3.2/7.0，7.3%） | 35.7（24.9/2.5/8.3，18.7%） |
| real:svarah | 200 | 14.2（1.2/4.5/8.4，0.0%） | 17.8（4.1/3.2/10.5，3.0%） | 32.8（16.5/3.8/12.4，12.0%） |
| synth:daily | 44 | 5.5（1.1/0.8/3.6，0.0%） | 15.8（5.0/3.1/7.7，2.3%） | 37.5（24.1/1.1/12.2，15.9%） |
| synth:date | 74 | 3.6（0.8/0.5/2.3，0.0%） | 19.1（10.7/2.1/6.3，4.1%） | 34.1（23.3/1.4/9.4，10.8%） |
| synth:fast | 191 | 13.5（3.1/3.1/7.4，0.5%） | 25.7（11.5/3.4/10.9，14.1%） | 42.3（28.2/2.2/11.8，22.0%） |
| synth:intimate | 367 | 7.5（1.9/2.1/3.5，0.0%） | 17.6（7.5/3.0/7.1，4.1%） | 33.2（23.7/1.5/8.0，16.6%） |
| synth:real | 490 | 10.4（1.7/3.3/5.4，0.2%） | 18.4（7.2/3.5/7.7，6.5%） | 33.9（24.3/2.1/7.5，21.6%） |
| synth:travel | 165 | 13.1（2.5/4.1/6.6，0.0%） | 15.2（6.3/2.8/6.1，0.6%） | 31.6（20.3/2.0/9.3，9.7%） |
| real:全部 | 2440 | 14.2（4.8/2.0/7.4，0.5%） | 23.7（12.3/2.6/8.8，9.3%） | 37.6（24.8/2.1/10.7，17.5%） |
| synth:全部 | 1331 | 10.1（2.1/2.9/5.2，0.2%） | 18.8（7.9/3.2/7.7，5.9%） | 34.9（24.0/1.8/9.0，18.0%） |
| 全部 | 3771 | 13.0（4.0/2.2/6.8，0.3%） | 22.3（11.0/2.8/8.5，8.1%） | 36.8（24.6/2.0/10.2，17.7%） |

实时率 0.288（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 9.3 | 14.5 | 29.7 |
| B 人工转写 | 1070 | 17.9 | 31.7 | 44.1 |
| C 弱参考 | 270 | 19.5 | 29.2 | 43.8 |
| S 合成台词 | 1331 | 10.1 | 18.8 | 34.9 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 17.9（141） | 30.9（126） | 51.2（133） | 74.1（138） | 43.1（538） |
| 街道车流 | 16.2（140） | 27.5（148） | 33.5（149） | 57.2（128） | 33.2（565） |
| 公交地铁 | 14.1（155） | 21.6（122） | 27.5（102） | 41.2（122） | 25.7（501） |
| 音乐电视 | 16.2（136） | 38.7（162） | 69.6（131） | 87.0（122） | 51.3（551） |
| 风声雨声 | 16.5（141） | 16.4（131） | 29.3（129） | 42.9（135） | 26.7（536） |
| 室内底噪 | 16.2（139） | 24.2（156） | 35.7（118） | 50.6（125） | 31.1（538） |
| 人群嘈杂 | 17.6（146） | 29.7（139） | 53.7（128） | 84.5（129） | 45.5（542） |
| 全部 | 16.3 | 27.3 | 43.6 | 61.8 | 36.8 |

### 识别（高质量档：pk-unified-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 12.7（5.5/1.3/5.9，2.0%） | 30.1（15.9/3.5/10.6，8.5%） | 45.6（31.3/1.9/12.4，17.0%） |
| real:chime6 | 120 | 19.9（8.8/2.4/8.8，4.2%） | 50.0（25.2/3.5/21.4，19.2%） | 58.8（42.0/1.3/15.5，31.7%） |
| real:covost_en_zh | 500 | 8.5（2.3/0.5/5.7，1.2%） | 32.1（10.8/6.6/14.6，7.8%） | 41.3（19.9/4.5/16.9，14.0%） |
| real:earnings22 | 200 | 20.0（7.3/4.4/8.3，0.0%） | 24.6（11.5/2.8/10.3，4.5%） | 37.5（22.3/2.3/12.9，9.5%） |
| real:edacc | 350 | 19.7（11.6/2.1/6.0，1.7%） | 37.2（22.7/3.0/11.5，12.9%） | 48.8（35.2/2.0/11.5，16.9%） |
| real:fleurs | 600 | 6.3（0.7/1.3/4.3，0.0%） | 9.1（1.6/2.0/5.5，0.0%） | 24.7（13.0/1.4/10.3，5.8%） |
| real:nigerian_en | 120 | 20.5（10.4/1.4/8.8，0.8%） | 38.3（22.6/3.2/12.4，2.5%） | 51.4（38.0/1.4/12.0，13.3%） |
| real:peoples_speech | 150 | 16.7（8.0/3.1/5.6，0.0%） | 22.6（11.3/3.5/7.8，5.3%） | 34.8（23.7/2.3/8.8，15.3%） |
| real:svarah | 200 | 9.9（1.1/2.7/6.2，0.0%） | 17.7（4.4/2.7/10.6，2.0%） | 31.4（13.5/3.3/14.6，7.0%） |
| synth:daily | 44 | 3.6（1.1/0.6/1.9，0.0%） | 15.5（5.6/1.9/8.0，2.3%） | 36.8（22.4/1.3/13.2，13.6%） |
| synth:date | 74 | 3.5（0.5/0.6/2.4，0.0%） | 17.2（7.8/1.2/8.2，4.1%） | 32.7（20.9/1.2/10.7，8.1%） |
| synth:fast | 191 | 12.1（2.9/3.2/6.0，0.5%） | 24.9（8.7/4.0/12.3，7.9%） | 40.4（24.5/2.1/13.7，17.3%） |
| synth:intimate | 367 | 6.9（2.1/2.0/2.8，0.0%） | 18.1（7.0/3.6/7.5，3.3%） | 32.4（21.3/1.8/9.3，13.1%） |
| synth:real | 490 | 7.5（1.9/2.1/3.5，0.4%） | 18.8（7.3/3.3/8.3，5.9%） | 31.8（20.2/2.0/9.7，16.7%） |
| synth:travel | 165 | 12.0（3.8/3.0/5.2，0.0%） | 15.1（6.0/2.8/6.3，0.6%） | 31.1（18.6/2.1/10.3，8.5%） |
| real:全部 | 2440 | 12.7（5.0/1.9/5.8，0.9%） | 23.6（10.8/3.1/9.7，6.1%） | 36.8（22.6/2.1/12.1，12.6%） |
| synth:全部 | 1331 | 8.5（2.3/2.3/3.9，0.2%） | 18.8（7.2/3.2/8.4，4.6%） | 33.5（21.0/1.9/10.6，14.2%） |
| 全部 | 3771 | 11.5（4.3/2.0/5.3，0.7%） | 22.2（9.8/3.2/9.3，5.5%） | 35.9（22.2/2.1/11.6，13.2%） |

实时率 0.126（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.8 | 14.9 | 28.9 |
| B 人工转写 | 1070 | 17.3 | 31.2 | 43.8 |
| C 弱参考 | 270 | 18.4 | 29.6 | 42.2 |
| S 合成台词 | 1331 | 8.5 | 18.8 | 33.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 18.8（141） | 29.3（126） | 50.6（133） | 71.0（138） | 42.1（538） |
| 街道车流 | 16.0（140） | 26.7（148） | 32.0（149） | 56.2（128） | 32.3（565） |
| 公交地铁 | 14.2（155） | 21.7（122） | 26.8（102） | 39.9（122） | 25.2（501） |
| 音乐电视 | 16.0（136） | 37.8（162） | 63.8（131） | 86.1（122） | 49.4（551） |
| 风声雨声 | 16.4（141） | 17.0（131） | 28.2（129） | 41.3（135） | 26.1（536） |
| 室内底噪 | 16.1（139） | 24.2（156） | 36.2（118） | 49.1（125） | 30.8（538） |
| 人群嘈杂 | 17.7（146） | 28.4（139） | 52.6（128） | 82.5（129） | 44.4（542） |
| 全部 | 16.4 | 26.7 | 42.0 | 60.2 | 35.9 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.9%（3 句判错） | 98.8%（28 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.1%（12 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.0%，phone 71.5%，noisy 55.9%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.1 | 80.5 | 8.6 | 42.2 / 32.8 | — / — | 412ms |
| real:fleurs | clean | 343 | 88.8 | 86.8 | 2.0 | 38.8 / 34.5 | — / — | 976ms |
| synth:daily | clean | 44 | 83.2 | 79.4 | 3.8 | 31.4 / 25.7 | 90% / 82% | 958ms |
| synth:daily | phone | 44 | 82.9 | 74.9 | 8.0 | 30.9 / 23.9 | 90% / 75% | 1248ms |
| synth:daily | noisy | 44 | 83.4 | 66.0 | 17.4 | 31.9 / 15.2 | 90% / 48% | 1154ms |
| synth:date | clean | 74 | 85.5 | 83.0 | 2.4 | 31.1 / 27.9 | 96% / 88% | 777ms |
| synth:date | phone | 74 | 85.6 | 76.7 | 8.9 | 31.9 / 23.5 | 96% / 78% | 993ms |
| synth:date | noisy | 74 | 85.4 | 69.7 | 15.8 | 30.8 / 17.4 | 96% / 59% | 1025ms |
| synth:fast | clean | 191 | 80.9 | 74.3 | 6.6 | 26.0 / 20.3 | 86% / 73% | 1030ms |
| synth:fast | phone | 191 | 80.7 | 65.6 | 15.1 | 25.7 / 14.9 | 86% / 59% | 1366ms |
| synth:fast | noisy | 191 | 80.9 | 60.0 | 20.9 | 26.1 / 11.8 | 86% / 42% | 1256ms |
| synth:intimate | clean | 367 | 81.2 | 77.1 | 4.1 | 32.1 / 26.7 | 87% / 79% | 867ms |
| synth:intimate | phone | 367 | 81.1 | 72.3 | 8.8 | 31.8 / 22.8 | 87% / 67% | 1053ms |
| synth:intimate | noisy | 367 | 81.3 | 64.7 | 16.6 | 32.3 / 18.0 | 87% / 52% | 1047ms |
| synth:real | clean | 490 | 85.8 | 80.4 | 5.4 | 35.0 / 28.4 | 90% / 77% | 709ms |
| synth:real | phone | 490 | 85.5 | 73.7 | 11.8 | 34.8 / 24.4 | 90% / 66% | 928ms |
| synth:real | noisy | 490 | 85.7 | 66.5 | 19.2 | 35.1 / 18.6 | 91% / 54% | 988ms |
| synth:travel | clean | 165 | 84.4 | 79.9 | 4.5 | 33.4 / 27.2 | 87% / 83% | 1102ms |
| synth:travel | phone | 165 | 84.6 | 80.0 | 4.6 | 33.5 / 28.6 | 87% / 84% | 1444ms |
| synth:travel | noisy | 165 | 84.5 | 69.2 | 15.2 | 33.3 / 22.3 | 87% / 63% | 1399ms |
| 方向 en→zh | clean | 743 | 89.0 | 83.4 | 5.6 | 40.6 / 33.6 | — / — | 673ms |
| 全部 | clean | 2074 | 85.5 | 80.4 | 5.1 | 35.3 / 29.0 | 89% / 79% | 793ms |
| 全部 | phone | 1331 | 83.4 | 73.1 | 10.3 | 32.2 / 23.1 | 89% / 70% | 1103ms |
| 全部 | noisy | 1331 | 83.5 | 65.6 | 18.0 | 32.4 / 17.8 | 89% / 53% | 1105ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：3 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/clean：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/phone：I kind of I don't know, I thin → 我有点不太确定，我觉得我们或许干脆就等到明天吧。）；另有 65 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 413/510 | 96% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 363/510 | 85% | 0/584 | 0/0 | 5/92 |
| en | 嘈杂 | 428/510 | 268/510 | 63% | 0/584 | 0/0 | 3/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 30 条）</summary>

- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（clean）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real20-03@f I'm beat, going to bed early tonight. ｜ 听成 I'm beat going to bed early tonight.
- 听错带偏（phone）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked the room downtown for Saturday to wear that red thing.
- 听错带偏（phone）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I put a room downtown for Saturday, wear that red thing.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know, I think we should maybe just like make it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um I kind of I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real16-08@n Did you feed the cat? She's been meowing all morning. ｜ 听成 Did you feed the cat? She's been yowing all morning.
- 听错带偏（noisy）en-real16-09@n I'm beat, gonna crash early tonight. ｜ 听成 I'm gonna crash early tonight.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um, I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 没进 en-h2meetup1-04@n Cute. You vers? I wanna get fucked tonight, not just blow you. ｜ 听成 Uverse. I want to get fucked tonight. Not just blow you.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 An hour's fine. What's your rate and what's included?
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Lie back, baby. I want to grow down on you.
- 没进 en-i06-03@f Put me on speaker and take your panties off. ｜ 听成 Put me on speaker and take your plannings off.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of it
- 没进 en-real07-01@f Are you daddy's little slut? ｜ 听成 Are you Daddy's little slug?
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little sluff?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little horr.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-04@f Send me something naughty. ｜ 听成 Send me something not.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, eighty-eight. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real14-02@f Send nudes, I miss your body. ｜ 听成 Saint nudes, I miss your body.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slot for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slaught for me, aren't you?
- 没进 en-real28-05@f oh fuck I'm about to cum ｜ 听成 Oh, fuck! I'm about to come.
- 没进 en-safter2-04@n Sorry, not sorry. I've never come that hard in my life. ｜ 听成 Sorry, not sorry. I've never come that heart in my life.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm gonna read the passage out loud. So please call Stella, ask her to bri | 1640% |
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPIID seven six eight nine nine two three three seven five t | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to. | 140% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-covost_en_zh-00159 | Where did Charlotte leave her keys? |  | 100% |
| en-covost_en_zh-00454 | But instead of being saddened, he was happy. |  | 100% |
| en-edacc-00087 | Very helpful yeah | I have. So. | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | MSORs, MSORs, MSORs has rain to rise. | 100% |
| en-edacc-00003 | Wow that's nice | No, I prefer both | 100% |
| en-covost_en_zh-00323 | A sorry sight | Resori site. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.37 | +0.4 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.55 | +0.6 |
| 英语 | COMET 从录音 phone | 70.32 | 73.14 | +2.8 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 3 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 5 | +5.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.5 | +9.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 62.6 | +12.9 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 84.8 | +26.5 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.8 | +1.9 |
| 英语 | 关键信息命中 noisy | 44.4 | 53.3 | +8.9 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 69.5 | +13.9 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 3 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.7 | +0.1 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 36.8 | -2.2 ✅ 提升 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 23.6 | -3.3 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.5 | -0.8 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 33.5 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 18.8 | -6.3 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.2 | -2.4 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 37.6 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 23.7 | -7.3 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.1 | -2.8 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 34.9 | -4.7 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 18.8 | -9.0 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.8 | -0.2 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.1 | +0.0 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 0 项。
