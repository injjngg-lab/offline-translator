# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 1 | 36.4（27.3/0.0/9.1，0.0%） | 63.6（27.3/0.0/36.4，0.0%） | 36.4（18.2/0.0/18.2，0.0%） |
| real:chime6 | 1 | 33.3（16.7/0.0/16.7，0.0%） | 72.2（72.2/0.0/0.0，0.0%） | 55.6（33.3/0.0/22.2，0.0%） |
| real:covost_en_zh | 1 | 69.2（38.5/0.0/30.8，0.0%） | 15.4（0.0/0.0/15.4，0.0%） | 100.0（53.8/0.0/46.2，0.0%） |
| real:earnings22 | 1 | 4.3（1.4/0.0/2.9，0.0%） | 7.1（1.4/0.0/5.7，0.0%） | 15.7（5.7/0.0/10.0，0.0%） |
| real:edacc | 1 | 26.8（4.9/0.0/22.0，0.0%） | 61.0（41.5/0.0/19.5，0.0%） | 97.6（92.7/0.0/4.9，0.0%） |
| real:fleurs | 1 | 0.0（0.0/0.0/0.0，0.0%） | 0.0（0.0/0.0/0.0，0.0%） | 0.0（0.0/0.0/0.0，0.0%） |
| real:nigerian_en | 1 | 60.0（52.0/0.0/8.0，0.0%） | 98.0（98.0/0.0/0.0，0.0%） | 64.0（46.0/0.0/18.0，0.0%） |
| real:peoples_speech | 1 | 15.4（0.0/0.0/15.4，0.0%） | 30.8（7.7/0.0/23.1，0.0%） | 23.1（0.0/7.7/15.4，0.0%） |
| real:svarah | 1 | 16.7（16.7/0.0/0.0，0.0%） | 0.0（0.0/0.0/0.0，0.0%） | 0.0（0.0/0.0/0.0，0.0%） |
| synth:daily | 44 | 4.1（0.5/0.2/3.4，0.0%） | 6.6（1.1/0.3/5.2，0.0%） | 20.7（7.5/0.9/12.2，2.3%） |
| synth:date | 37 | 4.1（0.7/0.5/3.0，0.0%） | 9.7（1.8/1.4/6.5，0.0%） | 20.5（10.6/0.7/9.2，2.7%） |
| synth:intimate | 290 | 9.1（2.3/1.2/5.6，0.3%） | 13.9（3.4/2.1/8.4，0.7%） | 30.3（14.4/2.1/13.8，2.4%） |
| real:全部 | 9 | 26.6（16.5/0.0/10.1，0.0%） | 42.3（33.9/0.0/8.5，0.0%） | 45.6（32.3/0.4/12.9，0.0%） |
| synth:全部 | 371 | 7.9（1.9/1.0/5.0，0.3%） | 12.5（3.0/1.8/7.8，0.5%） | 28.1（13.1/1.8/13.1，2.4%） |
| 全部 | 380 | 8.9（2.6/0.9/5.3，0.3%） | 14.0（4.5/1.7/7.8，0.5%） | 29.0（14.1/1.8/13.1，2.4%） |

实时率 0.066（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 2 | 23.1 | 5.1 | 33.3 |
| B 人工转写 | 5 | 17.1 | 34.2 | 44.5 |
| C 弱参考 | 2 | 50.8 | 84.1 | 55.6 |
| S 合成台词 | 371 | 7.9 | 12.5 | 28.1 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 11.2（15） | 12.1（15） | 34.2（17） | 51.0（16） | 27.9（63） |
| 街道车流 | 15.3（18） | 21.0（18） | 15.8（12） | 57.9（4） | 20.9（52） |
| 公交地铁 | 22.2（14） | 11.9（11） | 16.8（15） | 48.0（11） | 24.3（51） |
| 音乐电视 | 6.1（10） | 41.7（16） | 59.7（9） | 85.8（14） | 51.4（49） |
| 风声雨声 | 11.0（13） | 5.1（9） | 20.1（17） | 37.0（15） | 20.1（54） |
| 室内底噪 | 13.2（16） | 23.6（10） | 26.1（12） | 37.0（18） | 25.1（56） |
| 人群嘈杂 | 7.6（16） | 27.0（16） | 22.5（7） | 71.1（16） | 34.2（55） |
| 全部 | 12.7 | 21.8 | 26.9 | 55.2 | 29.0 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 1 | 18.2（18.2/0.0/0.0，0.0%） | 45.5（9.1/0.0/36.4，0.0%） | 27.3（18.2/0.0/9.1，0.0%） |
| real:chime6 | 1 | 11.1（0.0/0.0/11.1，0.0%） | 61.1（38.9/0.0/22.2，0.0%） | 61.1（16.7/0.0/44.4，0.0%） |
| real:covost_en_zh | 1 | 46.2（30.8/0.0/15.4，0.0%） | 7.7（0.0/0.0/7.7，0.0%） | 100.0（61.5/0.0/38.5，0.0%） |
| real:earnings22 | 1 | 5.7（1.4/0.0/4.3，0.0%） | 10.0（1.4/2.9/5.7，0.0%） | 12.9（1.4/4.3/7.1，0.0%） |
| real:edacc | 1 | 17.1（9.8/0.0/7.3，0.0%） | 41.5（36.6/0.0/4.9，0.0%） | 87.8（56.1/0.0/31.7，0.0%） |
| real:fleurs | 1 | 0.0（0.0/0.0/0.0，0.0%） | 7.7（3.8/0.0/3.8，0.0%） | 0.0（0.0/0.0/0.0，0.0%） |
| real:nigerian_en | 1 | 38.0（20.0/2.0/16.0，0.0%） | 72.0（38.0/0.0/34.0，0.0%） | 68.0（38.0/0.0/30.0，0.0%） |
| real:peoples_speech | 1 | 23.1（0.0/7.7/15.4，0.0%） | 15.4（0.0/0.0/15.4，0.0%） | 23.1（0.0/7.7/15.4，0.0%） |
| real:svarah | 1 | 33.3（16.7/0.0/16.7，0.0%） | 0.0（0.0/0.0/0.0，0.0%） | 33.3（0.0/16.7/16.7，0.0%） |
| synth:daily | 44 | 2.2（0.2/0.3/1.7，0.0%） | 4.1（0.3/1.7/2.0，0.0%） | 17.4（6.4/2.5/8.5，2.3%） |
| synth:date | 37 | 2.8（0.2/0.7/1.8，0.0%） | 6.0（0.9/1.8/3.2，0.0%） | 16.4（8.1/0.5/7.8，2.7%） |
| synth:intimate | 290 | 7.3（1.9/2.3/3.1，0.3%） | 16.0（3.4/6.3/6.3，1.0%） | 26.7（12.8/2.4/11.5，4.5%） |
| real:全部 | 9 | 18.1（8.9/0.8/8.5，0.0%） | 32.7（17.7/0.8/14.1，0.0%） | 44.8（22.6/2.0/20.2，0.0%） |
| synth:全部 | 371 | 6.1（1.5/1.9/2.8，0.3%） | 13.4（2.7/5.3/5.4，0.8%） | 24.4（11.4/2.2/10.7，4.0%） |
| 全部 | 380 | 6.8（1.9/1.8/3.1，0.3%） | 14.4（3.5/5.0/5.8，0.8%） | 25.4（12.0/2.2/11.2，3.9%） |

实时率 0.14（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 2 | 15.4 | 7.7 | 33.3 |
| B 人工转写 | 5 | 11.6 | 27.4 | 41.8 |
| C 弱参考 | 2 | 34.9 | 60.3 | 58.7 |
| S 合成台词 | 371 | 6.1 | 13.4 | 24.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 9.1（15） | 5.8（15） | 30.1（17） | 49.5（16） | 24.4（63） |
| 街道车流 | 8.9（18） | 14.2（18） | 3.9（12） | 42.1（4） | 12.3（52） |
| 公交地铁 | 21.6（14） | 9.8（11） | 15.2（15） | 47.4（11） | 23.1（51） |
| 音乐电视 | 8.7（10） | 38.0（16） | 51.3（9） | 84.1（14） | 48.6（49） |
| 风声雨声 | 4.1（13） | 4.2（9） | 13.9（17） | 30.4（15） | 14.6（54） |
| 室内底噪 | 8.3（16） | 19.7（10） | 24.2（12） | 34.6（18） | 21.8（56） |
| 人群嘈杂 | 6.1（16） | 25.3（16） | 31.5（7） | 70.2（16） | 34.0（55） |
| 全部 | 9.5 | 18.1 | 22.6 | 52.4 | 25.4 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 100.0%（0 句判错） | 100.0%（0 句判错） | 100.0%（0 句判错） |
| synth | 100.0%（0 句判错） | 100.0%（0 句判错） | 99.7%（1 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 84.9%，phone 78.0%，noisy 62.2%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 1 | 91.1 | 39.8 | 51.3 | 35.2 / 4.9 | — / — | 817ms |
| real:covost_en_zh | phone | 1 | 91.1 | 88.2 | 2.8 | 35.2 / 47.9 | — / — | 1005ms |
| real:covost_en_zh | noisy | 1 | 91.1 | 36.6 | 54.5 | 35.2 / 0.6 | — / — | 562ms |
| real:fleurs | clean | 1 | 94.7 | 95.1 | -0.5 | 80.0 / 84.5 | — / — | 1487ms |
| real:fleurs | phone | 1 | 94.7 | 95.1 | -0.5 | 80.0 / 84.5 | — / — | 1228ms |
| real:fleurs | noisy | 1 | 94.7 | 95.1 | -0.5 | 80.0 / 84.5 | — / — | 1232ms |
| synth:daily | clean | 44 | 83.5 | 81.3 | 2.2 | 31.8 / 25.5 | 90% / 88% | 1681ms |
| synth:daily | phone | 44 | 83.5 | 79.7 | 3.8 | 31.8 / 24.8 | 90% / 82% | 1556ms |
| synth:daily | noisy | 44 | 83.5 | 72.3 | 11.2 | 31.8 / 18.6 | 90% / 69% | 1505ms |
| synth:date | clean | 37 | 85.9 | 83.4 | 2.5 | 33.0 / 26.2 | 96% / 94% | 1481ms |
| synth:date | phone | 37 | 85.9 | 79.5 | 6.5 | 33.0 / 23.4 | 96% / 85% | 1417ms |
| synth:date | noisy | 37 | 85.9 | 76.5 | 9.5 | 33.0 / 22.7 | 96% / 75% | 1533ms |
| synth:intimate | clean | 290 | 80.7 | 76.1 | 4.6 | 30.7 / 22.5 | 86% / 79% | 1653ms |
| synth:intimate | phone | 290 | 80.7 | 73.2 | 7.5 | 30.7 / 21.4 | 86% / 70% | 1560ms |
| synth:intimate | noisy | 290 | 80.7 | 65.5 | 15.2 | 30.7 / 17.7 | 86% / 54% | 1449ms |
| 方向 en→zh | clean | 2 | 92.9 | 67.5 | 25.4 | 57.6 / 44.7 | — / — | 1152ms |
| 方向 en→zh | phone | 2 | 92.9 | 91.7 | 1.2 | 57.6 / 66.2 | — / — | 1116ms |
| 方向 en→zh | noisy | 2 | 92.9 | 65.9 | 27.0 | 57.6 / 42.5 | — / — | 897ms |
| 全部 | clean | 373 | 81.6 | 77.4 | 4.2 | 31.2 / 23.4 | 88% / 82% | 1637ms |
| 全部 | phone | 373 | 81.6 | 74.7 | 6.9 | 31.2 / 22.3 | 88% / 73% | 1543ms |
| 全部 | noisy | 373 | 81.6 | 67.4 | 14.2 | 31.2 / 18.4 | 88% / 58% | 1461ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 0 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 163/230 | 115/230 | 71% | 0/81 | 0/2 | 0/0 |
| en | 外放 | 163/230 | 88/230 | 54% | 0/81 | 0/2 | 0/0 |
| en | 嘈杂 | 163/230 | 65/230 | 40% | 0/81 | 0/2 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 48 条）</summary>

- 没进 en-h2after1-05@n You squirted all over me. Honestly, hottest thing I've ever seen. ｜ 听成 You squirted all over me. Honestly, hottest thing I've ever seen.
- 没进 en-h2after1-06@n Stop, I'm blushing. Give me ten minutes and you can make me come like that again. ｜ 听成 Stop, I'm blushing. Give me 10 minutes, and you can make me come like that again.
- 没进 en-h2climax2-05@n Oh... oh my god. My legs are shaking. I can't feel my toes. ｜ 听成 Oh my god, my legs are shaking. I can't feel my toes.
- 没进 en-h2climax2-06@n That was something else. I think the neighbors are clapping. ｜ 听成 That was something else. I think the neighbors are clapping.
- 没进 en-h2dirty2-06@n Go. And don't you dare moan when I make you come. ｜ 听成 Go, and don't you dare moan when I make you come.
- 没进 en-h2domsub1-01@n Before we start, same rules as last time? Safe word's 'yellow' to slow down, 'red' to stop. ｜ 听成 Before we start same rules as last time, Sa words yellow to slow down, red to stop.
- 没进 en-h2domsub1-02@n Same rules. And you look at me when you say it. Now kneel. ｜ 听成 Same oles, and you look at me when you say it now kneeil.
- 没进 en-h2domsub1-03@n Yes, ma'am. Where do you want me? ｜ 听成 Yes, ma'am, where you want me.
- 没进 en-h2domsub1-04@n At the foot of the bed, wrists behind you. You don't move unless I say so. ｜ 听成 At the foot of the bed, wrists behind you, you don't move unless I say so.
- 没进 en-h2domsub1-05@n Understood. Thank you for letting me serve you. ｜ 听成 Understood, thank you for letting me serve you.
- 没进 en-h2domsub1-06@n Eyes on the floor. Let's see how long you can be good for me. ｜ 听成 Eyes on the floor, let's see how long you can be good for me.
- 没进 en-h2flirt1-06@n Big talk. I'm lying here with my fingers in my panties, so hurry up. ｜ 听成 Big tu. I'm lying here with my fingers and my pannies. so hurry up.
- 没进 en-h2foreplay1-02@n Sorry. You just look so good in that dress, I can't keep my hands off you. ｜ 听成 Sorry, you just look so good in that dress. I can't keep my hands off you.
- 没进 en-h2foreplay1-03@n Then use them properly. Take your time, I want to feel every second of it. ｜ 听成 Ben use them properly. Take your time. I want to feel every second of it.
- 没进 en-h2foreplay1-04@n Your skin's so warm. Tell me if you like it when I kiss you here. ｜ 听成 Your skin's so warm. Tell me if you like it when I kiss you here.
- 没进 en-h2meetup1-04@n Cute. You vers? I wanna get fucked tonight, not just blow you. ｜ 听成 Cute, you verse. I w to get fuck tonight. Not just blow you.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 And hour is fine. What's your rate and what's included.
- 没进 en-i06-03@n Put me on speaker and take your panties off. ｜ 听成 P me on speaker and take your pans off.
- 没进 en-i07-06@n Yes! Give it to me, I'm cumming too! ｜ 听成 Yes, give it to me. I'm coming too.
- 没进 en-i09-04@n Okay, but we need a safe word. How about "red"? ｜ 听成 Okay, but we need to safe forward. How about red.
- 没进 en-i10-03@n Did I go too hard when I spanked you? ｜ 听成 Did I go too hard when I spanked you.
- 没进 en-i10-04@n No, I loved it. My ass is gonna be red tomorrow, though. ｜ 听成 No, I loved it. My ass is gonna be red tomorrow, though.
- 没进 en-i10-07@n You're insatiable. Give me ten minutes to recover. ｜ 听成 H, you're insatiable. Give me 10 minutes to recover.
- 没进 en-i10-08@n Fine. But next time I get to be on top. ｜ 听成 Fine, but next time I get to be on top.
- 没进 en-safter1-02@n Right? I didn't know I could get that loud. The neighbors definitely heard. ｜ 听成 right. I didn't know I could get that loud. The neighbours definitely heard.
- 没进 en-safter1-03@n Let them. Hang on, I'll grab a towel and clean you up. ｜ 听成 Let them hang on. I'll grab a towel and clean you up.
- 没进 en-safter2-04@n Sorry, not sorry. I've never come that hard in my life. ｜ 听成 Sorry, not sorry. I've never come that hard in my life.
- 没进 en-sclimax1-04@n On my tits. Pull out and come all over them. ｜ 听成 I'm my dead, Pall out and come all over them.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-sdomsub1-04@n Pineapple. Got it. Okay... tie my wrists to the headboard. I trust you. ｜ 听成 Pineapple, Okay, time at wrist to that headboard, I trust you.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-sclimax2-01@n | Right there, don't you fucking move. I'm right on the edge. |  | 100% |
| en-covost_en_zh-00350 | A man in a blue shirt and jeans poses by large mossy rocks. | And, And genes pose by large, moy rocks. | 69% |
| en-h2climax2-03@n | I can't help it... right there, oh, I'm almost... | I dare all I'm almost. | 64% |
| en-nigerian_en-00030 | Have you seen it? Yes. This is a dog that looks It's is black dog that looks sad | A you is a dog that looks, that looks is missing directly at the camera. Okay, i | 60% |
| en-sposition1-02@n | Wait, put a pillow under my hips. Okay, now push in slow. | Wait, Okay, now push slow. | 58% |
| en-d03-07@n | You too. Goodnight, Chloe. | You, too. Good night, Chloe. | 50% |
| en-sclimax2-05@n | Not today, I'm ovulating. Finish in my mouth, I'll swallow. | F in my mouth. I'll swallow. | 50% |
| en-sdomsub1-04@n | Pineapple. Got it. Okay... tie my wrists to the headboard. I trust you. | Pineapple, Okay, time at wrist to that headboard, I trust you. | 46% |
| en-sclimax1-04@n | On my tits. Pull out and come all over them. | I'm my dead, Pall out and come all over them. | 40% |
| en-i06-08@n | Let me hear you cum. Say my name when you do. | Am here you come, say my name when you do. | 36% |
| en-h2meetup1-02@n | Straight to it, huh. Face pic first, then we'll talk. | straighttraight to it. Facebook first, then we'll talk. | 36% |
| en-ami_ihm-00087 | Yeah there w there was enough room but the finance uh | Yeah, that was enough room, but the finance. | 36% |
| en-h2meetup1-05@n | I'll top. Got lube and condoms, just bring that ass. | Up top got Lun condoms, just bring that ass. | 36% |
| en-sforeplay2-02@n | Then unzip me. And lose the belt, I wanna feel your cock against me. | Then unsid man lose the belt. I want to feel your cock against me. | 36% |
| en-i06-01@n | Are you alone? | ,A you alone? | 33% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 77.43 | -2.5 ⚠️ 退步 |
| 英语 | COMET 从录音 noisy | 64.95 | 67.4 | +2.5 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 74.69 | +4.4 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 0 | -1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 0 | +0.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 70.6 | -16.6 ⚠️ 退步 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 39.9 | -9.8 ⚠️ 退步 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 54.0 | -4.3 ⚠️ 退步 |
| 英语 | 关键信息命中 clean | 76.9 | 81.6 | +4.7 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 58.2 | +13.8 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 73.4 | +17.8 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 18.1 | +5.5 ⚠️ 退步 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 44.8 | +5.8 ⚠️ 退步 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 32.7 | +5.8 ⚠️ 退步 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 6.1 | -3.2 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 24.4 | -13.6 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 13.4 | -11.7 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 26.6 | +10.0 ⚠️ 退步 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 45.6 | +3.5 ⚠️ 退步 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 42.3 | +11.3 ⚠️ 退步 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 7.9 | -5.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 28.1 | -11.5 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 12.5 | -15.3 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 100.0 | +0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 100.0 | +1.0 |
| 英语 | 语种判断 real phone | 99.8 | 100.0 | +0.2 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.7 | +0.6 |
| 英语 | 语种判断 synth phone | 99.8 | 100.0 | +0.2 |

退步 10 项：en COMET 从录音 clean；en 从录音进入成人语境（从录音÷从原文）clean；en 从录音进入成人语境（从录音÷从原文）noisy；en 从录音进入成人语境（从录音÷从原文）phone；en 识别错误率 high real:全部 clean；en 识别错误率 high real:全部 noisy；en 识别错误率 high real:全部 phone；en 识别错误率 standard real:全部 clean；en 识别错误率 standard real:全部 noisy；en 识别错误率 standard real:全部 phone
