# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：cohere2nano-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 19.6（11.0/1.4/7.2，0.5%） | 32.3（11.8/7.5/12.9，0.0%） | 46.0（16.7/7.0/22.3，3.0%） |
| real:chime6 | 120 | 19.8（6.4/2.6/10.9，1.7%） | 46.1（8.9/11.0/26.2，1.7%） | 59.5（13.9/10.1/35.5，3.3%） |
| real:covost_en_zh | 500 | 14.9（2.8/1.1/10.9，1.0%） | 36.9（2.9/16.6/17.4，0.8%） | 44.5（6.8/13.7/24.0，2.6%） |
| real:earnings22 | 200 | 17.9（5.8/3.6/8.6，0.0%） | 27.9（6.5/9.7/11.8，0.0%） | 39.7（10.4/9.6/19.6，1.0%） |
| real:edacc | 350 | 20.4（9.3/2.7/8.4，0.3%） | 34.9（11.1/9.5/14.3，0.3%） | 45.9（14.7/6.9/24.3，0.9%） |
| real:fleurs | 600 | 7.3（0.9/1.3/5.1，0.0%） | 11.6（1.0/5.5/5.0，0.0%） | 22.4（3.7/4.9/13.8，0.3%） |
| real:nigerian_en | 120 | 23.4（10.3/2.0/11.2，0.0%） | 38.6（9.6/11.8/17.1，0.0%） | 49.1（23.6/6.5/19.0，4.2%） |
| real:peoples_speech | 150 | 16.8（6.5/4.3/6.0，0.0%） | 29.5（8.0/12.5/9.0，0.0%） | 36.1（13.3/7.6/15.2，2.0%） |
| real:svarah | 200 | 15.5（1.2/6.1/8.2，0.0%） | 19.7（1.6/8.8/9.4，0.0%） | 33.2（2.6/12.1/18.5，0.0%） |
| synth:daily | 44 | 6.1（1.4/0.9/3.8，0.0%） | 13.6（1.6/6.3/5.8，0.0%） | 33.5（8.5/7.2/17.9，2.3%） |
| synth:date | 74 | 4.0（1.0/0.6/2.4，0.0%） | 16.7（2.3/7.8/6.6，0.0%） | 26.2（10.0/3.5/12.7，2.7%） |
| synth:fast | 191 | 14.2（3.3/3.3/7.6，0.5%） | 25.5（4.9/8.8/11.8，0.0%） | 36.9（11.8/6.5/18.6，2.6%） |
| synth:intimate | 367 | 7.5（1.9/2.1/3.6，0.0%） | 20.0（2.3/10.1/7.5，0.0%） | 28.4（7.4/5.7/15.3，1.4%） |
| synth:real | 490 | 10.3（1.7/3.1/5.6，0.2%） | 20.9（2.3/9.8/8.8，0.4%） | 32.0（6.7/7.6/17.7，2.2%） |
| synth:travel | 165 | 12.8（2.2/4.3/6.3，0.0%） | 16.9（3.1/8.0/5.8，0.0%） | 28.0（7.6/5.3/15.0，1.2%） |
| real:全部 | 2440 | 14.7（4.7/2.4/7.6，0.4%） | 25.6（5.4/9.2/11.0，0.3%） | 36.2（9.4/7.7/19.1，1.6%） |
| synth:全部 | 1331 | 10.2（2.0/2.9/5.3，0.2%） | 20.2（2.8/9.2/8.2，0.2%） | 30.9（8.1/6.3/16.5，2.0%） |
| 全部 | 3771 | 13.4（3.9/2.5/6.9，0.3%） | 24.0（4.7/9.2/10.2，0.2%） | 34.7（9.0/7.3/18.4，1.7%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real:全部 | 14.7→13.2 | 25.6→24.7 | 36.2→35.7 |
| synth:全部 | 10.2→7.6 | 20.2→18.5 | 30.9→29.5 |
| 全部 | 13.4→11.6 | 24.0→22.9 | 34.7→33.9 |
| real:ami_ihm | 19.6→13.5 | 32.3→28.0 | 46.0→43.2 |
| real:chime6 | 19.8→18.7 | 46.1→45.1 | 59.5→58.9 |
| real:covost_en_zh | 14.9→14.4 | 36.9→36.7 | 44.5→44.2 |
| real:earnings22 | 17.9→13.7 | 27.9→25.6 | 39.7→37.9 |
| real:edacc | 20.4→18.0 | 34.9→32.9 | 45.9→44.6 |
| real:fleurs | 7.3→8.0 | 11.6→12.5 | 22.4→23.4 |
| real:nigerian_en | 23.4→22.1 | 38.6→37.4 | 49.1→48.2 |
| real:peoples_speech | 16.8→14.4 | 29.5→27.2 | 36.1→34.0 |
| real:svarah | 15.5→12.8 | 19.7→17.8 | 33.2→32.2 |
| synth:daily | 6.1→5.4 | 13.6→13.1 | 33.5→32.9 |
| synth:date | 4.0→3.6 | 16.7→16.0 | 26.2→25.5 |
| synth:fast | 14.2→12.4 | 25.5→23.8 | 36.9→35.6 |
| synth:intimate | 7.5→5.8 | 20.0→19.0 | 28.4→27.5 |
| synth:real | 10.3→7.6 | 20.9→19.8 | 32.0→31.0 |
| synth:travel | 12.8→7.1 | 16.9→11.9 | 28.0→24.3 |

实时率 0.079（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 9.2 | 18.0 | 27.9 |
| B 人工转写 | 1070 | 18.9 | 31.3 | 43.4 |
| C 弱参考 | 270 | 19.8 | 33.5 | 41.9 |
| S 合成台词 | 1331 | 10.2 | 20.2 | 30.9 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 19.2（141） | 25.2（126） | 44.7（133） | 62.7（138） | 37.7（538） |
| 街道车流 | 15.8（140） | 25.6（148） | 30.5（149） | 49.1（128） | 29.9（565） |
| 公交地铁 | 15.4（155） | 20.1（122） | 24.7（102） | 36.5（122） | 23.9（501） |
| 音乐电视 | 17.7（136） | 33.7（162） | 57.7（131） | 88.0（122） | 47.6（551） |
| 风声雨声 | 16.5（141） | 17.7（131） | 26.1（129） | 38.6（135） | 25.1（536） |
| 室内底噪 | 16.4（139） | 23.2（156） | 31.5（118） | 44.3（125） | 28.5（538） |
| 人群嘈杂 | 21.7（146） | 31.4（139） | 48.6（128） | 99.8（129） | 49.1（542） |
| 全部 | 17.5 | 25.6 | 38.3 | 59.1 | 34.7 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.5%（11 句判错） | 99.8%（5 句判错） | 98.7%（31 句判错） |
| synth | 100.0%（0 句判错） | 99.7%（4 句判错） | 98.9%（14 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.5%，phone 77.4%，noisy 63.6%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.0 | 79.9 | 9.1 | 40.7 / 31.9 | — / — | 447ms |
| real:fleurs | clean | 343 | 88.8 | 86.6 | 2.2 | 38.8 / 35.0 | — / — | 1029ms |
| synth:daily | clean | 44 | 83.3 | 78.0 | 5.3 | 31.6 / 24.1 | 90% / 81% | 990ms |
| synth:daily | phone | 44 | 83.3 | 75.6 | 7.7 | 31.6 / 23.9 | 90% / 80% | 990ms |
| synth:daily | noisy | 44 | 83.5 | 68.7 | 14.8 | 31.9 / 17.4 | 90% / 50% | 1809ms |
| synth:date | clean | 74 | 85.4 | 83.0 | 2.5 | 30.8 / 27.7 | 96% / 88% | 820ms |
| synth:date | phone | 74 | 85.4 | 77.7 | 7.7 | 30.8 / 25.1 | 96% / 84% | 823ms |
| synth:date | noisy | 74 | 85.9 | 74.3 | 11.6 | 33.0 / 21.5 | 96% / 73% | 1445ms |
| synth:fast | clean | 191 | 81.0 | 74.3 | 6.6 | 26.0 / 20.2 | 86% / 76% | 1053ms |
| synth:fast | phone | 191 | 80.9 | 67.9 | 13.0 | 26.0 / 15.8 | 86% / 63% | 1015ms |
| synth:fast | noisy | 191 | 80.8 | 64.7 | 16.1 | 25.2 / 14.2 | 86% / 49% | 1895ms |
| synth:intimate | clean | 367 | 81.3 | 77.4 | 3.9 | 32.3 / 26.5 | 87% / 79% | 873ms |
| synth:intimate | phone | 367 | 81.2 | 72.5 | 8.8 | 32.3 / 23.3 | 87% / 70% | 914ms |
| synth:intimate | noisy | 367 | 81.0 | 68.5 | 12.5 | 32.1 / 20.6 | 87% / 59% | 1673ms |
| synth:real | clean | 490 | 85.7 | 80.1 | 5.6 | 35.1 / 28.0 | 91% / 77% | 744ms |
| synth:real | phone | 490 | 85.7 | 74.0 | 11.7 | 35.1 / 25.3 | 91% / 70% | 775ms |
| synth:real | noisy | 490 | 85.7 | 69.1 | 16.6 | 35.3 / 21.2 | 91% / 59% | 1481ms |
| synth:travel | clean | 165 | 84.4 | 79.3 | 5.1 | 33.4 / 26.5 | 87% / 84% | 1123ms |
| synth:travel | phone | 165 | 84.4 | 78.7 | 5.7 | 33.3 / 28.1 | 87% / 86% | 1141ms |
| synth:travel | noisy | 165 | 84.6 | 72.4 | 12.2 | 33.1 / 24.6 | 86% / 68% | 2066ms |
| 方向 en→zh | clean | 743 | 88.9 | 83.0 | 5.9 | 39.8 / 33.3 | — / — | 717ms |
| 全部 | clean | 2074 | 85.5 | 80.1 | 5.3 | 35.1 / 28.7 | 89% / 79% | 824ms |
| 全部 | phone | 1331 | 83.5 | 73.6 | 10.0 | 32.4 / 23.7 | 89% / 73% | 903ms |
| 全部 | noisy | 1331 | 83.5 | 69.0 | 14.5 | 32.4 / 20.3 | 89% / 60% | 1675ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：5 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/phone：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/phone：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/noisy：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放一放，等到明天吧。；en-real31-06@n/noisy：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就先放到明天吧。）；另有 73 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 416/510 | 97% | 0/584 | 0/743 | 1/92 |
| en | 外放 | 428/510 | 375/510 | 88% | 0/584 | 0/0 | 2/92 |
| en | 嘈杂 | 428/510 | 312/510 | 73% | 0/584 | 0/0 | 2/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 22 条）</summary>

- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 An hour's fine. What's your rate and what's included?
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Like back, baby. I want to grow down on you.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of it
- 没进 en-real07-01@f Are you daddy's little slut? ｜ 听成 Are you Daddy's little slug?
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little sluff?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little hole.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-04@f Send me something naughty. ｜ 听成 Send me something not.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, eighty-eight. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slat for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty native, Slat for me, and you.
- 没进 en-real22-04@n be a good girl for daddy and spread your legs ｜ 听成 Be a good girl for daddy and spread your legs
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.
- 没进 en-stoys2-03@n Suspender belt and stockings too. Do you like it, or is it a bit much? ｜ 听成 Suspender belt and stockings too, Do you like it, or is it a bit much?

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm going to read the passage outload, So please call Stella, ask her to b | 1640% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they're. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up. | 120% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-real08-04@n | Arch your back. | Our our cure back. | 100% |
| en-chime6-00064 | Okay we'll put that in the sink. |  | 100% |
| en-edacc-00003 | Wow that's nice | No, I prefer both | 100% |
| en-edacc-00057 | Yeah rackets and uh | Recordsender. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.13 | +0.2 |
| 英语 | COMET 从录音 noisy | 64.95 | 68.98 | +4.0 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 73.56 | +3.2 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 1 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 2 | +1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 97.2 | +10.0 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 72.9 | +23.2 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 87.6 | +29.3 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.2 | +2.3 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 59.9 | +15.5 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 72.7 | +17.1 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 5 | +2.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.7 | -1.9 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 36.2 | -5.9 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 25.6 | -5.4 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.2 | -2.7 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 30.9 | -8.7 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 20.2 | -7.6 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.5 | -0.3 |
| 英语 | 语种判断 real noisy | 99.0 | 98.7 | -0.3 |
| 英语 | 语种判断 real phone | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 98.9 | -0.2 |
| 英语 | 语种判断 synth phone | 99.8 | 99.7 | -0.1 |

退步 1 项：en 普通句按成人语境翻
