# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：pk-unified-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 18.4（10.7/1.1/6.5，0.0%） | 30.5（16.1/3.5/10.9，9.0%） | 45.7（31.6/1.8/12.3，16.5%） |
| real:chime6 | 120 | 20.5（8.1/2.2/10.2，1.7%） | 49.3（24.5/3.4/21.4，19.2%） | 58.8（41.9/1.2/15.7，31.7%） |
| real:covost_en_zh | 500 | 14.6（3.0/0.9/10.7，1.2%） | 33.2（10.9/6.9/15.5，7.6%） | 41.8（20.4/4.5/16.9，14.2%） |
| real:earnings22 | 200 | 16.9（5.9/2.8/8.1，0.0%） | 25.1（11.9/3.0/10.2，4.5%） | 37.4（22.3/2.3/12.8，9.5%） |
| real:edacc | 350 | 19.5（9.7/2.2/7.5，1.1%） | 36.9（22.2/3.2/11.5，10.9%） | 48.7（35.3/2.0/11.4，17.1%） |
| real:fleurs | 600 | 7.7（0.9/1.3/5.5，0.0%） | 9.4（1.7/2.1/5.6，0.0%） | 24.7（13.0/1.4/10.4，5.8%） |
| real:nigerian_en | 120 | 22.3（10.3/1.2/10.7，0.0%） | 38.4（22.8/3.3/12.2，2.5%） | 51.4（38.1/1.4/12.0，13.3%） |
| real:peoples_speech | 150 | 17.1（7.5/3.7/5.8，0.0%） | 22.4（11.0/3.6/7.9，4.7%） | 35.0（23.8/2.4/8.7，15.3%） |
| real:svarah | 200 | 14.0（1.3/4.4/8.3，0.0%） | 18.1（4.6/2.7/10.7，1.5%） | 31.5（13.6/3.3/14.6，7.0%） |
| synth:daily | 44 | 5.5（1.3/0.8/3.4，0.0%） | 16.1（5.3/3.0/7.8，2.3%） | 37.1（22.4/1.3/13.5，13.6%） |
| synth:date | 74 | 3.5（0.8/0.5/2.2，0.0%） | 18.7（7.8/2.1/8.8，4.1%） | 32.9（20.9/1.5/10.6，8.1%） |
| synth:fast | 191 | 13.3（2.9/3.1/7.3，0.5%） | 25.2（9.0/4.1/12.1，7.9%） | 40.6（24.9/2.1/13.5，17.8%） |
| synth:intimate | 367 | 7.4（1.9/2.0/3.5，0.0%） | 18.1（6.6/3.7/7.8，3.0%） | 32.1（20.8/1.8/9.4，12.5%） |
| synth:real | 490 | 10.3（1.7/3.2/5.4，0.2%） | 19.2（6.7/3.8/8.8，5.3%） | 32.1（20.1/2.1/10.0，16.5%） |
| synth:travel | 165 | 13.4（2.6/4.1/6.7，0.0%） | 15.3（5.9/3.0/6.4，0.6%） | 31.1（18.4/2.2/10.5，8.5%） |
| real:全部 | 2440 | 14.3（4.9/2.0/7.4，0.5%） | 23.9（10.8/3.2/9.8，5.7%） | 36.9（22.7/2.1/12.0，12.7%） |
| synth:全部 | 1331 | 10.0（2.1/2.8/5.2，0.2%） | 19.1（6.9/3.5/8.6，4.3%） | 33.6（20.9/2.0/10.7，14.0%） |
| 全部 | 3771 | 13.1（4.1/2.2/6.8，0.4%） | 22.5（9.7/3.3/9.5，5.2%） | 36.0（22.2/2.1/11.6，13.2%） |

实时率 0.106（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 9.4 | 15.4 | 29.0 |
| B 人工转写 | 1070 | 18.0 | 31.3 | 43.7 |
| C 弱参考 | 270 | 19.4 | 29.5 | 42.3 |
| S 合成台词 | 1331 | 10.0 | 19.1 | 33.6 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 18.9（141） | 29.2（126） | 50.7（133） | 70.5（138） | 42.0（538） |
| 街道车流 | 16.7（140） | 26.6（148） | 32.2（149） | 56.1（128） | 32.5（565） |
| 公交地铁 | 14.5（155） | 21.8（122） | 26.8（102） | 39.8（122） | 25.3（501） |
| 音乐电视 | 16.1（136） | 37.7（162） | 63.3（131） | 86.1（122） | 49.3（551） |
| 风声雨声 | 16.3（141） | 17.1（131） | 28.3（129） | 41.3（135） | 26.1（536） |
| 室内底噪 | 16.5（139） | 24.8（156） | 36.3（118） | 49.3（125） | 31.2（538） |
| 人群嘈杂 | 17.8（146） | 28.3（139） | 52.5（128） | 82.5（129） | 44.4（542） |
| 全部 | 16.7 | 26.8 | 42.0 | 60.1 | 36.0 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.9%（3 句判错） | 98.8%（28 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.2%（11 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.2%，phone 71.0%，noisy 56.2%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.2 | 80.7 | 8.5 | 42.6 / 33.0 | — / — | 586ms |
| real:covost_en_zh | phone | 400 | 89.2 | 72.2 | 17.0 | 42.6 / 25.7 | — / — | 631ms |
| real:covost_en_zh | noisy | 400 | 89.2 | 68.2 | 21.0 | 42.6 / 22.3 | — / — | 594ms |
| real:fleurs | clean | 343 | 88.8 | 87.0 | 1.8 | 38.8 / 35.1 | — / — | 1402ms |
| real:fleurs | phone | 343 | 88.8 | 85.9 | 2.9 | 38.8 / 34.7 | — / — | 1381ms |
| real:fleurs | noisy | 343 | 88.8 | 76.8 | 12.0 | 38.8 / 27.8 | — / — | 1260ms |
| synth:daily | clean | 44 | 83.4 | 79.5 | 3.9 | 31.4 / 24.7 | 90% / 82% | 1643ms |
| synth:daily | phone | 44 | 83.4 | 75.4 | 8.0 | 31.4 / 24.4 | 90% / 76% | 1655ms |
| synth:daily | noisy | 44 | 83.4 | 65.1 | 18.3 | 31.4 / 14.6 | 90% / 45% | 1593ms |
| synth:date | clean | 74 | 85.8 | 83.2 | 2.7 | 32.3 / 27.7 | 96% / 88% | 1439ms |
| synth:date | phone | 74 | 85.8 | 76.0 | 9.8 | 32.3 / 22.3 | 96% / 74% | 1432ms |
| synth:date | noisy | 74 | 85.8 | 69.2 | 16.6 | 32.3 / 16.2 | 96% / 60% | 1291ms |
| synth:fast | clean | 191 | 80.8 | 74.3 | 6.4 | 25.2 / 20.0 | 86% / 74% | 1863ms |
| synth:fast | phone | 191 | 80.8 | 66.4 | 14.4 | 25.2 / 15.0 | 86% / 61% | 1821ms |
| synth:fast | noisy | 191 | 80.8 | 60.0 | 20.8 | 25.2 / 11.5 | 86% / 42% | 1676ms |
| synth:intimate | clean | 367 | 80.9 | 77.2 | 3.6 | 32.0 / 26.5 | 87% / 79% | 1655ms |
| synth:intimate | phone | 367 | 80.9 | 71.4 | 9.5 | 32.0 / 22.5 | 87% / 66% | 1518ms |
| synth:intimate | noisy | 367 | 80.9 | 65.1 | 15.8 | 32.0 / 18.2 | 87% / 52% | 1391ms |
| synth:real | clean | 490 | 85.6 | 80.3 | 5.3 | 35.2 / 28.8 | 90% / 77% | 1409ms |
| synth:real | phone | 490 | 85.6 | 72.4 | 13.2 | 35.2 / 23.2 | 90% / 64% | 1359ms |
| synth:real | noisy | 490 | 85.6 | 66.4 | 19.3 | 35.2 / 18.2 | 90% / 52% | 1314ms |
| synth:travel | clean | 165 | 84.6 | 79.9 | 4.6 | 33.1 / 26.9 | 86% / 84% | 2076ms |
| synth:travel | phone | 165 | 84.6 | 79.9 | 4.7 | 33.1 / 28.6 | 86% / 83% | 2019ms |
| synth:travel | noisy | 165 | 84.6 | 69.1 | 15.5 | 33.1 / 22.4 | 86% / 63% | 1804ms |
| 方向 en→zh | clean | 743 | 89.0 | 83.6 | 5.4 | 40.9 / 34.0 | — / — | 966ms |
| 方向 en→zh | phone | 743 | 89.0 | 78.6 | 10.5 | 40.9 / 29.9 | — / — | 992ms |
| 方向 en→zh | noisy | 743 | 89.0 | 72.2 | 16.8 | 40.9 / 24.8 | — / — | 915ms |
| 全部 | clean | 2074 | 85.4 | 80.5 | 5.0 | 35.4 / 29.2 | 88% / 79% | 1396ms |
| 全部 | phone | 2074 | 85.4 | 74.7 | 10.8 | 35.4 / 25.1 | 88% / 68% | 1360ms |
| 全部 | noisy | 2074 | 85.4 | 67.9 | 17.5 | 35.4 / 20.2 | 88% / 53% | 1258ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：3 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点不太确定。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know, I thin → 我有点不太确定，我觉得我们或许干脆就等到明天吧。；en-real31-06@n/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就先放到明天吧。）；另有 61 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 414/510 | 97% | 0/584 | 0/743 | 3/92 |
| en | 外放 | 428/510 | 354/510 | 83% | 0/584 | 0/743 | 4/92 |
| en | 嘈杂 | 428/510 | 269/510 | 63% | 0/584 | 0/743 | 3/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 29 条）</summary>

- 听错带偏（noisy）en-real16-08@n Did you feed the cat? She's been meowing all morning. ｜ 听成 Did you feed the cat? She's been yowing all morning.
- 听错带偏（phone）en-real20-03@f I'm beat, going to bed early tonight. ｜ 听成 I'm beat going to bed early tonight.
- 听错带偏（phone）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked the room downtown for Saturday to wear that red thing
- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I've booked a room downtown for Saturday, where that red thing.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know, I think we should maybe just like make it till tomorrow
- 听错带偏（noisy）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know, I think we should maybe just like make it hard.
- 听错带偏（clean）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um I kind of I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um, I kind of I don't know, I think we should maybe just like leave it till tomorrow.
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
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to | 140% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00087 | Very helpful yeah |  | 100% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | MSORs, MSORs, MSORs has rain to rise. | 100% |
| en-peoples_speech-00046 | and some other discussions | Some other discussion is okay. | 100% |
| en-chime6-00064 | Okay we'll put that in the sink. |  | 100% |
| en-covost_en_zh-00353 | If you know your heart well, it will never be able to do that to you. |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.46 | +0.5 |
| 英语 | COMET 从录音 noisy | 64.95 | 67.93 | +3.0 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 74.68 | +4.4 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 3 | +3.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 3 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 4 | +4.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.7 | +9.5 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 62.9 | +13.2 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 82.7 | +24.4 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.1 | +2.2 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 52.7 | +8.3 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 68.4 | +12.8 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 3 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.3 | -2.3 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 36.9 | -5.2 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 23.9 | -7.1 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.0 | -2.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 33.6 | -6.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 19.1 | -8.7 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.8 | -0.2 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 0 项。
