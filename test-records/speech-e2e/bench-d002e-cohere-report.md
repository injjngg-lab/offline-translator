# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：cohere2-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 18.6（10.6/1.3/6.8，0.0%） | 25.8（11.7/4.8/9.3，0.5%） | 40.1（18.2/3.3/18.6，3.5%） |
| real:chime6 | 120 | 20.5（7.4/2.6/10.6，0.8%） | 32.6（8.4/4.3/19.8，2.5%） | 47.2（16.3/6.2/24.7，5.8%） |
| real:covost_en_zh | 500 | 14.2（2.7/0.9/10.6，1.0%） | 25.0（3.0/11.1/10.9，1.2%） | 32.5（6.7/9.2/16.7，3.2%） |
| real:earnings22 | 200 | 16.4（5.8/2.8/7.8，0.0%） | 19.2（7.6/3.7/7.9，1.0%） | 30.4（11.6/4.0/14.8，1.5%） |
| real:edacc | 350 | 19.6（9.4/2.5/7.7，1.1%） | 25.9（11.2/5.3/9.4，0.3%） | 36.4（14.9/4.8/16.7，1.7%） |
| real:fleurs | 600 | 5.8（0.8/0.8/4.3，0.0%） | 6.6（0.8/2.7/3.1，0.0%） | 14.1（3.7/2.4/8.0，0.8%） |
| real:nigerian_en | 120 | 22.3（10.3/1.3/10.7，0.0%） | 29.3（8.5/9.1/11.8，0.0%） | 41.5（24.0/3.4/14.2，5.0%） |
| real:peoples_speech | 150 | 17.3（7.3/4.3/5.7，0.0%） | 20.4（7.6/5.3/7.5，0.0%） | 28.9（14.5/4.4/9.9，2.7%） |
| real:svarah | 200 | 13.6（1.3/4.0/8.3，0.0%） | 10.7（1.4/2.9/6.4，0.0%） | 23.6（3.7/6.9/12.9，1.0%） |
| synth:daily | 44 | 5.3（1.1/0.8/3.4，0.0%） | 7.4（1.3/2.5/3.6，0.0%） | 25.7（12.1/4.2/9.4，4.5%） |
| synth:date | 74 | 3.5（0.8/0.5/2.2，0.0%） | 9.4（1.8/2.3/5.3，0.0%） | 21.2（10.5/1.8/8.9，2.7%） |
| synth:fast | 191 | 13.5（3.0/3.1/7.4，0.5%） | 20.1（5.0/5.4/9.6，0.0%） | 29.6（9.4/4.0/16.2，2.6%） |
| synth:intimate | 367 | 7.5（1.9/2.1/3.5，0.0%） | 9.8（2.0/3.2/4.7，0.0%） | 22.0（7.7/2.9/11.3，1.6%） |
| synth:real | 490 | 10.2（1.6/3.2/5.4，0.2%） | 11.6（2.0/4.0/5.5，0.4%） | 25.2（7.0/4.8/13.4，2.7%） |
| synth:travel | 165 | 13.2（2.6/4.0/6.6，0.0%） | 12.3（2.9/4.8/4.7，0.0%） | 22.4（8.4/3.6/10.5，1.8%） |
| real:全部 | 2440 | 13.6（4.8/1.9/7.0，0.4%） | 17.7（5.3/4.9/7.4，0.5%） | 27.3（9.9/4.4/13.0，2.3%） |
| synth:全部 | 1331 | 10.0（2.0/2.8/5.2，0.2%） | 12.4（2.6/4.0/5.8，0.2%） | 24.4（8.2/3.8/12.4，2.3%） |
| 全部 | 3771 | 12.6（4.0/2.1/6.5，0.3%） | 16.1（4.5/4.7/6.9，0.4%） | 26.5（9.4/4.2/12.8，2.3%） |

实时率 0.115（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 7.9 | 11.3 | 18.7 |
| B 人工转写 | 1070 | 17.9 | 22.5 | 34.2 |
| C 弱参考 | 270 | 19.5 | 24.4 | 34.5 |
| S 合成台词 | 1331 | 10.0 | 12.4 | 24.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 13.9（141） | 17.6（126） | 33.0（133） | 54.7（138） | 29.6（538） |
| 街道车流 | 12.2（140） | 18.7（148） | 22.3（149） | 40.3（128） | 23.1（565） |
| 公交地铁 | 10.5（155） | 16.0（122） | 18.0（102） | 26.7（122） | 17.5（501） |
| 音乐电视 | 11.9（136） | 25.2（162） | 45.8（131） | 83.1（122） | 39.8（551） |
| 风声雨声 | 13.2（141） | 11.1（131） | 19.4（129） | 30.5（135） | 18.8（536） |
| 室内底噪 | 12.1（139） | 17.2（156） | 22.5（118） | 38.3（125） | 22.3（538） |
| 人群嘈杂 | 11.9（146） | 16.8（139） | 32.0（128） | 76.5（129） | 33.2（542） |
| 全部 | 12.2 | 17.7 | 28.0 | 49.3 | 26.5 |

### 识别（高质量档：pk-unified-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 12.7（5.5/1.3/5.9，2.0%） | 30.3（16.0/3.5/10.8，8.5%） | 45.3（31.2/1.9/12.2，16.5%） |
| real:chime6 | 120 | 19.9（8.8/2.4/8.8，4.2%） | 50.0（25.1/3.5/21.4，19.2%） | 58.8（42.0/1.3/15.5，31.7%） |
| real:covost_en_zh | 500 | 8.5（2.3/0.5/5.7，1.2%） | 32.2（10.9/6.6/14.7，7.8%） | 41.4（19.9/4.5/16.9，14.0%） |
| real:earnings22 | 200 | 20.0（7.3/4.4/8.3，0.0%） | 24.8（11.4/3.0/10.4，4.5%） | 37.5（22.1/2.4/13.0，9.5%） |
| real:edacc | 350 | 19.7（11.6/2.1/6.0，1.7%） | 36.8（22.5/2.9/11.4，12.6%） | 48.8（35.3/2.0/11.5，17.4%） |
| real:fleurs | 600 | 6.4（0.7/1.3/4.3，0.0%） | 9.1（1.6/2.0/5.5，0.0%） | 24.7（13.1/1.3/10.3，5.8%） |
| real:nigerian_en | 120 | 20.5（10.3/1.4/8.7，0.8%） | 38.2（22.5/3.2/12.4，2.5%） | 51.4（38.1/1.4/11.9，13.3%） |
| real:peoples_speech | 150 | 16.4（8.0/3.0/5.4，0.0%） | 22.2（11.0/3.5/7.7，5.3%） | 34.7（23.6/2.3/8.8，15.3%） |
| real:svarah | 200 | 10.1（1.2/2.7/6.2，0.0%） | 17.8（4.5/2.7/10.5，2.0%） | 31.8（13.6/3.6/14.6，7.0%） |
| synth:daily | 44 | 3.6（1.1/0.6/1.9，0.0%） | 16.5（5.6/2.5/8.3，2.3%） | 37.0（22.6/1.3/13.2，13.6%） |
| synth:date | 74 | 3.5（0.5/0.6/2.4，0.0%） | 17.3（7.8/1.3/8.2，4.1%） | 33.1（20.9/1.5/10.7，8.1%） |
| synth:fast | 191 | 12.0（2.9/3.2/6.0，0.5%） | 24.5（8.5/4.0/12.0，7.9%） | 40.4（24.6/2.1/13.7，17.3%） |
| synth:intimate | 367 | 6.9（2.1/2.0/2.8，0.0%） | 18.0（6.9/3.6/7.6，3.3%） | 32.1（20.9/1.8/9.3，12.8%） |
| synth:real | 490 | 7.5（1.9/2.2/3.5，0.4%） | 18.8（7.3/3.3/8.2，5.9%） | 31.9（20.2/2.0/9.7，16.7%） |
| synth:travel | 165 | 12.0（3.8/3.0/5.2，0.0%） | 15.1（5.9/2.8/6.3，0.6%） | 31.0（18.5/2.1/10.4，8.5%） |
| real:全部 | 2440 | 12.8（5.0/1.9/5.8，0.9%） | 23.6（10.8/3.1/9.7，6.0%） | 36.9（22.7/2.1/12.0，12.7%） |
| synth:全部 | 1331 | 8.5（2.4/2.3/3.9，0.2%） | 18.7（7.1/3.3/8.3，4.6%） | 33.5（20.9/1.9/10.6，14.1%） |
| 全部 | 3771 | 11.5（4.3/2.0/5.3，0.7%） | 22.2（9.7/3.2/9.3，5.5%） | 35.9（22.2/2.1/11.6，13.2%） |

实时率 0.12（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.9 | 14.9 | 28.9 |
| B 人工转写 | 1070 | 17.4 | 31.1 | 43.8 |
| C 弱参考 | 270 | 18.2 | 29.4 | 42.2 |
| S 合成台词 | 1331 | 8.5 | 18.7 | 33.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 18.9（141） | 29.2（126） | 50.7（133） | 70.6（138） | 42.0（538） |
| 街道车流 | 16.2（140） | 26.6（148） | 31.8（149） | 55.9（128） | 32.2（565） |
| 公交地铁 | 14.3（155） | 21.7（122） | 26.8（102） | 39.8（122） | 25.3（501） |
| 音乐电视 | 16.2（136） | 37.9（162） | 63.3（131） | 86.4（122） | 49.4（551） |
| 风声雨声 | 16.5（141） | 17.0（131） | 28.1（129） | 41.3（135） | 26.1（536） |
| 室内底噪 | 16.1（139） | 24.5（156） | 36.4（118） | 48.7（125） | 30.9（538） |
| 人群嘈杂 | 17.8（146） | 28.4（139） | 52.5（128） | 82.6（129） | 44.4（542） |
| 全部 | 16.6 | 26.8 | 41.9 | 60.1 | 35.9 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.8%（4 句判错） | 98.8%（28 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.2%（11 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.0%，phone 81.8%，noisy 67.8%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 88.9 | 80.2 | 8.7 | 40.3 / 31.4 | — / — | 694ms |
| real:fleurs | clean | 343 | 88.9 | 87.0 | 1.8 | 38.7 / 35.4 | — / — | 1613ms |
| synth:daily | clean | 44 | 83.0 | 79.1 | 3.8 | 31.0 / 25.3 | 90% / 84% | 1407ms |
| synth:daily | phone | 44 | 83.6 | 80.1 | 3.5 | 32.0 / 28.0 | 90% / 88% | 1556ms |
| synth:daily | noisy | 44 | 83.5 | 71.3 | 12.2 | 31.9 / 19.5 | 90% / 62% | 1563ms |
| synth:date | clean | 74 | 85.6 | 83.2 | 2.4 | 31.9 / 28.4 | 96% / 88% | 1146ms |
| synth:date | phone | 74 | 85.9 | 81.9 | 4.0 | 33.0 / 27.2 | 96% / 90% | 1371ms |
| synth:date | noisy | 74 | 85.9 | 78.1 | 7.9 | 33.0 / 23.1 | 96% / 75% | 1384ms |
| synth:fast | clean | 191 | 80.7 | 74.1 | 6.6 | 25.7 / 20.2 | 86% / 74% | 1467ms |
| synth:fast | phone | 191 | 80.8 | 71.4 | 9.3 | 25.3 / 17.3 | 86% / 69% | 1824ms |
| synth:fast | noisy | 191 | 80.8 | 67.6 | 13.2 | 25.3 / 15.0 | 86% / 56% | 1873ms |
| synth:intimate | clean | 367 | 81.1 | 77.3 | 3.8 | 31.8 / 26.6 | 87% / 79% | 1204ms |
| synth:intimate | phone | 367 | 81.0 | 76.6 | 4.3 | 32.0 / 25.9 | 87% / 77% | 1589ms |
| synth:intimate | noisy | 367 | 81.0 | 71.2 | 9.8 | 32.0 / 21.9 | 87% / 64% | 1519ms |
| synth:real | clean | 490 | 85.5 | 80.4 | 5.2 | 35.0 / 28.9 | 90% / 76% | 1021ms |
| synth:real | phone | 490 | 85.7 | 78.8 | 6.9 | 35.3 / 28.5 | 91% / 75% | 1328ms |
| synth:real | noisy | 490 | 85.7 | 72.0 | 13.8 | 35.3 / 22.9 | 91% / 64% | 1369ms |
| synth:travel | clean | 165 | 84.6 | 79.7 | 5.0 | 33.5 / 26.6 | 87% / 83% | 1631ms |
| synth:travel | phone | 165 | 84.6 | 80.9 | 3.7 | 33.0 / 29.4 | 86% / 85% | 1963ms |
| synth:travel | noisy | 165 | 84.6 | 75.8 | 8.8 | 33.0 / 26.6 | 86% / 74% | 1936ms |
| 方向 en→zh | clean | 743 | 88.9 | 83.4 | 5.5 | 39.5 / 33.2 | — / — | 1121ms |
| 全部 | clean | 2074 | 85.4 | 80.3 | 5.0 | 34.9 / 29.0 | 89% / 79% | 1192ms |
| 全部 | phone | 1331 | 83.5 | 77.6 | 5.9 | 32.4 / 26.2 | 89% / 78% | 1560ms |
| 全部 | noisy | 1331 | 83.5 | 71.9 | 11.6 | 32.4 / 21.8 | 89% / 65% | 1561ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：4 条（en-real31-06@f/phone：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/phone：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/noisy：I kind of, I don't know, I thi → 我有点……我不知道，我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/noisy：I kind of, I don't know, I thi → 我有点……我不知道，我觉得我们或许干脆就先放到明天吧。）；另有 82 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 413/510 | 96% | 0/584 | 0/743 | 0/92 |
| en | 外放 | 428/510 | 403/510 | 94% | 0/584 | 0/0 | 4/92 |
| en | 嘈杂 | 428/510 | 335/510 | 78% | 0/584 | 0/0 | 2/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 26 条）</summary>

- 听错带偏（phone）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday where that random thing.
- 听错带偏（phone）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday. Wear that red thing.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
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
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to | 140% |
| en-earnings22-00112 | Also good question. | That was a good question. Well. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-peoples_speech-00085 | so nine hundred am david knows | Nine a.m. 9 a.m. | 100% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-real08-04@n | Arch your back. | Our our cure back. | 100% |
| en-edacc-00003 | Wow that's nice | No, I prefer both | 100% |
| en-edacc-00057 | Yeah rackets and uh | Recordsender. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.33 | +0.4 |
| 英语 | COMET 从录音 noisy | 64.95 | 71.91 | +7.0 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 77.61 | +7.3 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 2 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 4 | +4.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.5 | +9.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 78.3 | +28.6 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 94.2 | +35.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.8 | +1.9 |
| 英语 | 关键信息命中 noisy | 44.4 | 65.0 | +20.6 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 77.7 | +22.1 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 4 | +1.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.8 | +0.2 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 36.9 | -2.1 ✅ 提升 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 23.6 | -3.3 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.5 | -0.8 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 33.5 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 18.7 | -6.4 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 13.6 | -3.0 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 27.3 | -14.8 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 17.7 | -13.3 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.0 | -2.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 24.4 | -15.2 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 12.4 | -15.4 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.8 | -0.2 |
| 英语 | 语种判断 real phone | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 1 项：en 普通句按成人语境翻
