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
| real:ami_ihm | 200 | 19.3（10.5/1.4/7.4，0.0%） | 31.1（17.3/4.3/9.5，12.0%） | 45.9（32.9/2.1/11.0，21.5%） |
| real:chime6 | 120 | 20.7（7.4/2.7/10.6，1.7%） | 54.9（36.9/2.6/15.4，31.7%） | 60.7（46.1/1.2/13.3，36.7%） |
| real:covost_en_zh | 500 | 15.0（3.2/1.0/10.9，1.2%） | 33.1（13.1/7.1/12.9，10.4%） | 43.0（22.7/4.7/15.7，17.6%） |
| real:earnings22 | 200 | 17.8（5.9/3.5/8.5，0.0%） | 27.7（13.4/3.6/10.7，6.5%） | 38.7（23.2/3.0/12.5，14.5%） |
| real:edacc | 350 | 20.4（9.4/2.7/8.3，0.6%） | 38.3（23.6/3.4/11.3，13.7%） | 50.4（37.8/2.0/10.6，22.0%） |
| real:fleurs | 600 | 8.1（0.8/1.7/5.6，0.0%） | 10.2（1.9/2.9/5.5，0.5%） | 26.1（15.0/1.7/9.4，8.0%） |
| real:nigerian_en | 120 | 23.4（10.5/1.9/11.0，0.0%） | 39.5（23.5/4.6/11.5，1.7%） | 54.9（42.1/1.2/11.6，16.7%） |
| real:peoples_speech | 150 | 17.0（7.0/4.1/5.9，0.0%） | 26.4（12.2/7.0/7.2，6.7%） | 34.7（23.6/2.7/8.4，16.7%） |
| real:svarah | 200 | 16.7（1.2/7.0/8.5，0.0%） | 20.3（4.3/5.3/10.7，2.5%） | 35.4（18.2/4.3/12.8，11.0%） |
| synth:daily | 44 | 5.8（1.4/0.8/3.6，0.0%） | 15.8（5.0/3.6/7.2，2.3%） | 38.2（24.5/1.7/12.1，15.9%） |
| synth:date | 74 | 3.8（1.0/0.6/2.2，0.0%） | 20.5（9.4/3.6/7.5，2.7%） | 34.2（23.4/1.7/9.1，9.5%） |
| synth:fast | 191 | 14.2（3.3/3.3/7.6，0.5%） | 25.5（11.4/3.7/10.5，13.6%） | 42.7（28.5/2.5/11.7，21.5%） |
| synth:intimate | 367 | 7.5（1.9/2.1/3.5，0.0%） | 18.7（6.8/4.8/7.1，3.0%） | 33.3（23.5/1.8/8.0，15.3%） |
| synth:real | 490 | 10.4（1.8/3.1/5.5，0.2%） | 19.8（7.4/4.6/7.9，6.3%） | 34.1（23.5/2.4/8.3，21.0%） |
| synth:travel | 165 | 12.6（2.1/4.3/6.1，0.0%） | 16.6（6.1/4.2/6.2，0.6%） | 31.9（20.4/2.1/9.3，9.1%） |
| real:全部 | 2440 | 15.0（4.8/2.5/7.7，0.4%） | 25.4（12.0/4.1/9.2，8.0%） | 38.5（24.9/2.5/11.1，16.2%） |
| synth:全部 | 1331 | 10.1（2.1/2.9/5.2，0.2%） | 19.8（7.7/4.3/7.8，5.4%） | 35.1（23.8/2.1/9.1，17.2%） |
| 全部 | 3771 | 13.6（4.0/2.6/7.0，0.3%） | 23.8（10.8/4.2/8.8，7.1%） | 37.5（24.6/2.4/10.5，16.6%） |

实时率 0.304（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 9.8 | 16.0 | 30.4 |
| B 人工转写 | 1070 | 19.1 | 33.2 | 45.5 |
| C 弱参考 | 270 | 19.9 | 32.3 | 43.7 |
| S 合成台词 | 1331 | 10.1 | 19.8 | 35.1 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 19.3（141） | 30.8（126） | 51.8（133） | 73.8（138） | 43.6（538） |
| 街道车流 | 17.5（140） | 28.1（148） | 34.1（149） | 57.0（128） | 33.8（565） |
| 公交地铁 | 15.2（155） | 22.6（122） | 28.8（102） | 41.7（122） | 26.7（501） |
| 音乐电视 | 16.9（136） | 39.5（162） | 69.7（131） | 87.0（122） | 51.7（551） |
| 风声雨声 | 16.6（141） | 17.4（131） | 29.2（129） | 44.1（135） | 27.2（536） |
| 室内底噪 | 18.2（139） | 24.6（156） | 37.3（118） | 51.4（125） | 32.3（538） |
| 人群嘈杂 | 19.3（146） | 30.8（139） | 54.2（128） | 84.0（129） | 46.2（542） |
| 全部 | 17.6 | 28.0 | 44.2 | 62.1 | 37.5 |

### 识别（高质量档：cohere2-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 15.6（9.5/1.4/4.7，0.0%） | 28.1（10.9/7.2/10.0，0.0%） | 42.2（17.1/6.0/19.0，3.5%） |
| real:chime6 | 120 | 16.6（4.6/3.1/8.9，0.0%） | 35.6（7.0/7.3/21.3，0.8%） | 47.5（14.9/8.5/24.1，5.0%） |
| real:covost_en_zh | 500 | 6.5（1.5/0.6/4.4，1.0%） | 27.7（2.2/15.7/9.9，1.2%） | 34.9（6.8/11.4/16.7，3.2%） |
| real:earnings22 | 200 | 16.5（6.5/4.0/6.0，0.0%） | 22.3（7.2/7.0/8.1，0.5%） | 34.3（11.5/7.3/15.5，1.5%） |
| real:edacc | 350 | 19.1（9.5/3.0/6.7，0.0%） | 27.8（10.4/7.0/10.3，0.0%） | 38.9（14.7/5.6/18.6，1.4%） |
| real:fleurs | 600 | 4.4（0.6/1.1/2.8，0.0%） | 9.0（0.7/5.1/3.2，0.0%） | 15.9（3.8/3.7/8.5，0.7%） |
| real:nigerian_en | 120 | 18.9（8.9/2.2/7.8，0.0%） | 32.3（9.2/11.2/11.9，0.0%） | 44.0（24.8/4.9/14.2，5.8%） |
| real:peoples_speech | 150 | 16.8（6.8/4.6/5.4，0.0%） | 26.2（7.1/11.0/8.1，0.0%） | 31.6（13.9/7.0/10.7，2.7%） |
| real:svarah | 200 | 11.2（1.0/5.0/5.2，0.0%） | 16.7（0.9/8.6/7.2，0.0%） | 27.9（3.7/10.5/13.7，1.0%） |
| synth:daily | 44 | 2.4（0.9/0.3/1.1，0.0%） | 8.0（1.4/4.2/2.4，0.0%） | 27.1（12.5/5.8/8.8，4.5%） |
| synth:date | 74 | 3.0（0.7/0.6/1.7，0.0%） | 11.4（1.5/5.4/4.5，0.0%） | 22.4（9.8/2.9/9.7，2.7%） |
| synth:fast | 191 | 12.2（4.6/3.1/4.5，0.5%） | 21.7（4.3/7.5/9.8，0.0%） | 32.0（11.1/4.9/16.0，2.6%） |
| synth:intimate | 367 | 5.6（1.8/1.6/2.1，0.0%） | 14.1（1.8/8.3/4.1，0.0%） | 23.8（7.6/4.6/11.6，1.6%） |
| synth:real | 490 | 6.0（1.9/1.9/2.2，0.2%） | 13.5（1.7/6.5/5.3，0.0%） | 25.6（6.7/5.5/13.5，2.9%） |
| synth:travel | 165 | 11.4（3.3/3.7/4.5，0.0%） | 15.1（2.6/7.5/5.1，0.0%） | 23.6（8.3/4.4/10.9，2.4%） |
| real:全部 | 2440 | 11.5（4.4/2.3/4.9，0.2%） | 20.6（4.9/8.0/7.7，0.3%） | 29.7（9.8/6.3/13.7，2.2%） |
| synth:全部 | 1331 | 7.6（2.5/2.2/2.9，0.2%） | 15.0（2.3/7.2/5.6，0.0%） | 25.8（8.3/4.8/12.6，2.5%） |
| 全部 | 3771 | 10.4（3.8/2.3/4.3，0.2%） | 19.0（4.1/7.8/7.1，0.2%） | 28.6（9.3/5.8/13.4，2.3%） |

实时率 0.184（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 5.0 | 13.7 | 20.7 |
| B 人工转写 | 1070 | 16.7 | 25.4 | 37.2 |
| C 弱参考 | 270 | 17.7 | 28.9 | 37.1 |
| S 合成台词 | 1331 | 7.6 | 15.0 | 25.8 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 16.1（141） | 20.0（126） | 35.3（133） | 56.7（138） | 31.9（538） |
| 街道车流 | 12.4（140） | 19.7（148） | 24.3（149） | 40.8（128） | 24.1（565） |
| 公交地铁 | 11.8（155） | 17.4（122） | 19.9（102） | 30.4（122） | 19.6（501） |
| 音乐电视 | 13.2（136） | 27.5（162） | 49.5（131） | 83.6（122） | 41.7（551） |
| 风声雨声 | 13.8（141） | 12.0（131） | 20.7（129） | 33.3（135） | 20.3（536） |
| 室内底噪 | 11.9（139） | 19.1（156） | 24.5（118） | 39.0（125） | 23.4（538） |
| 人群嘈杂 | 17.6（146） | 24.9（139） | 35.9（128） | 78.3（129） | 38.2（542） |
| 全部 | 13.8 | 20.4 | 30.5 | 51.0 | 28.6 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.8%（5 句判错） | 98.9%（26 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.1%（12 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.3%，phone 71.7%，noisy 55.7%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.0 | 80.3 | 8.7 | 41.8 / 32.9 | — / — | 719ms |
| real:fleurs | clean | 343 | 88.8 | 86.5 | 2.4 | 38.7 / 34.7 | — / — | 1661ms |
| synth:daily | clean | 44 | 83.3 | 79.3 | 3.9 | 31.5 / 24.5 | 90% / 82% | 1453ms |
| synth:daily | phone | 44 | 83.6 | 75.1 | 8.4 | 31.8 / 23.8 | 90% / 76% | 1712ms |
| synth:daily | noisy | 44 | 83.6 | 63.6 | 20.0 | 31.9 / 15.1 | 90% / 48% | 1545ms |
| synth:date | clean | 74 | 85.6 | 83.0 | 2.5 | 31.7 / 27.1 | 96% / 89% | 1175ms |
| synth:date | phone | 74 | 85.9 | 75.8 | 10.1 | 33.0 / 22.3 | 96% / 79% | 1535ms |
| synth:date | noisy | 74 | 85.9 | 68.9 | 17.0 | 33.0 / 17.1 | 96% / 59% | 1380ms |
| synth:fast | clean | 191 | 80.8 | 73.8 | 6.9 | 25.6 / 20.0 | 85% / 74% | 1516ms |
| synth:fast | phone | 191 | 80.8 | 65.4 | 15.4 | 25.3 / 14.4 | 86% / 59% | 1888ms |
| synth:fast | noisy | 191 | 80.8 | 59.6 | 21.2 | 25.3 / 11.8 | 86% / 43% | 1715ms |
| synth:intimate | clean | 367 | 81.3 | 77.2 | 4.2 | 32.2 / 26.6 | 87% / 79% | 1247ms |
| synth:intimate | phone | 367 | 81.0 | 71.9 | 9.1 | 32.1 / 23.0 | 87% / 69% | 1577ms |
| synth:intimate | noisy | 367 | 81.0 | 64.9 | 16.1 | 32.1 / 18.2 | 87% / 51% | 1452ms |
| synth:real | clean | 490 | 85.6 | 80.4 | 5.2 | 35.1 / 28.4 | 91% / 77% | 1067ms |
| synth:real | phone | 490 | 85.8 | 73.1 | 12.7 | 35.3 / 23.9 | 91% / 65% | 1407ms |
| synth:real | noisy | 490 | 85.7 | 66.2 | 19.5 | 35.3 / 18.3 | 91% / 52% | 1384ms |
| synth:travel | clean | 165 | 84.6 | 79.4 | 5.2 | 33.5 / 26.6 | 87% / 84% | 1681ms |
| synth:travel | phone | 165 | 84.6 | 78.4 | 6.2 | 33.1 / 28.3 | 86% / 83% | 2056ms |
| synth:travel | noisy | 165 | 84.6 | 68.8 | 15.7 | 33.0 / 21.8 | 86% / 62% | 1866ms |
| 方向 en→zh | clean | 743 | 88.9 | 83.1 | 5.8 | 40.4 / 33.7 | — / — | 1156ms |
| 全部 | clean | 2074 | 85.5 | 80.2 | 5.3 | 35.3 / 28.9 | 89% / 79% | 1233ms |
| 全部 | phone | 1331 | 83.5 | 72.5 | 11.0 | 32.4 / 22.7 | 89% / 70% | 1620ms |
| 全部 | noisy | 1331 | 83.5 | 65.3 | 18.2 | 32.5 / 17.6 | 89% / 53% | 1519ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：2 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know, I thin → 我有点不太确定，我觉得我们或许干脆就等到明天吧。）；另有 62 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 414/510 | 97% | 0/584 | 0/743 | 1/92 |
| en | 外放 | 428/510 | 356/510 | 83% | 0/584 | 0/0 | 3/92 |
| en | 嘈杂 | 428/510 | 278/510 | 65% | 0/584 | 0/0 | 3/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 26 条）</summary>

- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real20-03@f I'm beat, going to bed early tonight. ｜ 听成 I'm beat going to bed early tonight.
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
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, 88. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slant for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slat for me and you.
- 没进 en-real22-04@n be a good girl for daddy and spread your legs ｜ 听成 Be a good girl for daddy and spread your legs
- 没进 en-real28-05@f oh fuck I'm about to cum ｜ 听成 Oh, fuck! I'm about to come.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm going to read the passage outload, So please call Stella, ask her to b | 1660% |
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPIID seven six eight nine nine two three three seven five t | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to | 140% |
| en-earnings22-00112 | Also good question. | That was a good question. Well. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-covost_en_zh-00159 | Where did Charlotte leave her keys? |  | 100% |
| en-covost_en_zh-00454 | But instead of being saddened, he was happy. |  | 100% |
| en-edacc-00087 | Very helpful yeah | I have. So. | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-edacc-00003 | Wow that's nice | No, I prefer both | 100% |
| en-covost_en_zh-00323 | A sorry sight | Resori site. | 100% |
| en-covost_en_zh-00353 | If you know your heart well, it will never be able to do that to you. |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.19 | +0.2 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.29 | +0.3 |
| 英语 | COMET 从录音 phone | 70.32 | 72.51 | +2.2 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 1 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 3 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 3 | +3.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.7 | +9.5 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 65.0 | +15.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 83.2 | +24.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.9 | +2.0 |
| 英语 | 关键信息命中 noisy | 44.4 | 52.9 | +8.5 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 69.7 | +14.1 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 2 | -1.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 11.5 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 29.7 | -9.3 ✅ 提升 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 20.6 | -6.3 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 7.6 | -1.7 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 25.8 | -12.2 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 15.0 | -10.1 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 15.0 | -1.6 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 38.5 | -3.6 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 25.4 | -5.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.1 | -2.8 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 35.1 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 19.8 | -8.0 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.9 | -0.1 |
| 英语 | 语种判断 real phone | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.1 | +0.0 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 0 项。
