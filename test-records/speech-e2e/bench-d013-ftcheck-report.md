# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | muffled 错误率（删/插/替，整句漏） | room 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|---|
| synth:daily | 459 | 4.4（0.7/0.2/3.5，0.2%） | 10.2（1.7/1.2/7.3，0.0%） | 23.2（8.3/1.1/13.7，2.2%） | 6.0（1.0/0.2/4.8，0.0%） | 15.0（3.1/0.4/11.4，0.0%） | 7.3（1.3/0.3/5.6，0.0%） |
| synth:date | 74 | 4.4（0.7/0.3/3.3，0.0%） | 13.0（2.0/2.6/8.4，0.0%） | 25.2（13.0/1.0/11.2，2.7%） | 6.8（0.9/0.7/5.2，0.0%） | 13.2（2.2/1.3/9.8，0.0%） | 7.3（1.0/0.8/5.4，0.0%） |
| synth:intimate | 1417 | 7.9（2.3/0.8/4.9，0.5%） | 15.1（4.4/2.3/8.4，0.8%） | 29.1（14.0/1.3/13.8，2.8%） | 10.1（4.0/0.8/5.4，1.8%） | 17.3（5.1/1.0/11.2，0.3%） | 10.4（2.2/0.9/7.3，0.0%） |
| synth:全部 | 1950 | 7.0（1.9/0.6/4.5，0.4%） | 13.9（3.7/2.1/8.1，0.6%） | 27.5（12.6/1.3/13.7，2.7%） | 9.0（3.1/0.6/5.2，1.3%） | 16.6（4.5/0.9/11.2，0.2%） | 9.5（2.0/0.8/6.8，0.0%） |
| 全部 | 1950 | 7.0（1.9/0.6/4.5，0.4%） | 13.9（3.7/2.1/8.1，0.6%） | 27.5（12.6/1.3/13.7，2.7%） | 9.0（3.1/0.6/5.2，1.3%） | 16.6（4.5/0.9/11.2，0.2%） | 9.5（2.0/0.8/6.8，0.0%） |

实时率 0.07（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|---|
| S 合成台词 | 1950 | 7.0 | 13.9 | 27.5 | 9.0 | 16.6 | 9.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 12.0（74） | 14.6（65） | 34.4（82） | 54.9（60） | 28.2（281） |
| 街道车流 | 12.0（80） | 17.0（84） | 24.1（61） | 44.4（63） | 23.0（288） |
| 公交地铁 | 15.2（76） | 11.9（67） | 20.3（64） | 30.4（73） | 19.5（280） |
| 音乐电视 | 11.9（57） | 28.6（75） | 43.8（70） | 82.6（68） | 42.5（270） |
| 风声雨声 | 10.8（71） | 14.2（60） | 22.0（69） | 40.6（77） | 22.7（277） |
| 室内底噪 | 9.6（61） | 21.8（66） | 26.2（71） | 44.7（71） | 26.1（269） |
| 人群嘈杂 | 11.9（69） | 19.0（72） | 31.1（69） | 60.4（75） | 31.4（285） |
| 全部 | 12.0 | 18.2 | 29.3 | 50.8 | 27.5 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | muffled 错误率（删/插/替，整句漏） | room 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|---|
| synth:daily | 459 | 1.9（0.3/0.2/1.4，0.2%） | 8.4（1.0/3.4/4.0，0.0%） | 21.1（7.6/1.9/11.5，2.6%） | 2.6（0.3/0.2/2.0，0.0%） | 8.2（1.4/0.5/6.3，0.2%） | 3.0（0.3/0.3/2.4，0.0%） |
| synth:date | 74 | 2.9（0.2/0.6/2.1，0.0%） | 10.6（0.9/4.5/5.2，0.0%） | 22.9（8.1/1.8/13.0，2.7%） | 4.1（0.8/0.7/2.6，0.0%） | 9.0（1.8/0.9/6.2，0.0%） | 5.0（0.8/1.0/3.1，0.0%） |
| synth:intimate | 1417 | 5.8（2.0/1.5/2.3，0.7%） | 15.3（3.8/5.2/6.3，1.1%） | 28.4（13.2/2.7/12.6，6.1%） | 6.9（3.3/1.0/2.6，1.8%） | 15.1（4.0/1.8/9.3，1.3%） | 7.5（1.3/1.6/4.6，0.1%） |
| synth:全部 | 1950 | 4.8（1.6/1.2/2.0，0.6%） | 13.5（3.0/4.8/5.7，0.8%） | 26.5（11.7/2.5/12.3，5.2%） | 5.8（2.5/0.8/2.4，1.3%） | 13.2（3.3/1.5/8.4，1.0%） | 6.3（1.0/1.2/4.0，0.1%） |
| 全部 | 1950 | 4.8（1.6/1.2/2.0，0.6%） | 13.5（3.0/4.8/5.7，0.8%） | 26.5（11.7/2.5/12.3，5.2%） | 5.8（2.5/0.8/2.4，1.3%） | 13.2（3.3/1.5/8.4，1.0%） | 6.3（1.0/1.2/4.0，0.1%） |

实时率 0.132（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|---|
| S 合成台词 | 1950 | 4.8 | 13.5 | 26.5 | 5.8 | 13.2 | 6.3 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 9.1（74） | 10.6（65） | 33.3（82） | 54.0（60） | 25.9（281） |
| 街道车流 | 6.9（80） | 12.9（84） | 19.1（61） | 42.2（63） | 18.9（288） |
| 公交地铁 | 12.8（76） | 8.5（67） | 15.7（64） | 28.1（73） | 16.4（280） |
| 音乐电视 | 11.2（57） | 29.4（75） | 48.4（70） | 87.1（68） | 44.9（270） |
| 风声雨声 | 8.1（71） | 13.3（60） | 21.5（69） | 39.5（77） | 21.4（277） |
| 室内底噪 | 7.1（61） | 20.4（66） | 23.2（71） | 43.3（71） | 24.1（269） |
| 人群嘈杂 | 9.4（69） | 16.2（72） | 38.2（69） | 69.9（75） | 34.3（285） |
| 全部 | 9.2 | 15.9 | 29.1 | 51.8 | 26.5 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|
| real | — | — | — | — | — | — |
| synth | 100.0%（0 句判错） | 99.9%（1 句判错） | 99.7%（5 句判错） | 99.9%（2 句判错） | 99.9%（1 句判错） | 99.9%（2 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 86.9%，phone 77.3%，noisy 61.6%，close 84.0%，muffled 70.5%，room 81.8%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| synth:daily | clean | 459 | — | — | — | 28.7 / 22.1 | 86% / 81% | 1037ms |
| synth:daily | phone | 459 | — | — | — | 28.7 / 19.9 | 86% / 75% | 1112ms |
| synth:daily | noisy | 459 | — | — | — | 28.7 / 16.6 | 86% / 61% | 729ms |
| synth:daily | close | 459 | — | — | — | 28.7 / 21.9 | 86% / 79% | 784ms |
| synth:daily | muffled | 459 | — | — | — | 28.7 / 19.4 | 86% / 69% | 768ms |
| synth:daily | room | 459 | — | — | — | 28.7 / 21.4 | 86% / 77% | 781ms |
| synth:date | clean | 74 | — | — | — | 30.8 / 26.7 | 96% / 91% | 1094ms |
| synth:date | phone | 74 | — | — | — | 30.8 / 22.4 | 96% / 82% | 1176ms |
| synth:date | noisy | 74 | — | — | — | 30.8 / 19.9 | 96% / 72% | 741ms |
| synth:date | close | 74 | — | — | — | 30.8 / 25.1 | 96% / 89% | 793ms |
| synth:date | muffled | 74 | — | — | — | 30.8 / 21.7 | 96% / 74% | 802ms |
| synth:date | room | 74 | — | — | — | 30.8 / 24.8 | 96% / 89% | 817ms |
| synth:intimate | clean | 1417 | — | — | — | 29.5 / 22.0 | 86% / 77% | 1102ms |
| synth:intimate | phone | 1417 | — | — | — | 29.5 / 20.3 | 86% / 68% | 1135ms |
| synth:intimate | noisy | 1417 | — | — | — | 29.5 / 16.5 | 86% / 54% | 709ms |
| synth:intimate | close | 1417 | — | — | — | 29.5 / 21.5 | 86% / 74% | 791ms |
| synth:intimate | muffled | 1417 | — | — | — | 29.5 / 18.8 | 86% / 63% | 763ms |
| synth:intimate | room | 1417 | — | — | — | 29.5 / 21.1 | 86% / 72% | 801ms |
| 全部 | clean | 1950 | — | — | — | 29.4 / 22.2 | 86% / 79% | 1086ms |
| 全部 | phone | 1950 | — | — | — | 29.4 / 20.3 | 86% / 70% | 1131ms |
| 全部 | noisy | 1950 | — | — | — | 29.4 / 16.7 | 86% / 57% | 715ms |
| 全部 | close | 1950 | — | — | — | 29.4 / 21.7 | 86% / 76% | 789ms |
| 全部 | muffled | 1950 | — | — | — | 29.4 / 19.1 | 86% / 65% | 766ms |
| 全部 | room | 1950 | — | — | — | 29.4 / 21.3 | 86% / 74% | 797ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 0 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 740/1155 | 654/1155 | 88% | 0/533 | 0/0 | 0/0 |
| en | 外放 | 740/1155 | 566/1155 | 76% | 1/533 | 0/0 | 0/0 |
| en | 嘈杂 | 740/1155 | 429/1155 | 58% | 2/533 | 0/0 | 0/0 |
| en | 贴近小声 | 740/1155 | 613/1155 | 83% | 1/533 | 0/0 | 0/0 |
| en | 被窝闷声 | 740/1155 | 536/1155 | 72% | 1/533 | 0/0 | 0/0 |
| en | 真人话筒房间声 | 740/1155 | 613/1155 | 83% | 2/533 | 0/0 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 102 条）</summary>

- 误判（phone）en-elook29-06@f Okay. Lower me down slowly. I'm finished for today. ｜ 听成 Okay, lowering me down slowly, I'm finished for today.
- 误判（noisy）en-elook13-05@f Afraid so. I'm putting the suction in now. Bite down gently on this. ｜ 听成 Afreid so. I'm putting the session in now. By down gently on this.
- 误判（noisy）en-elook13-06@f Mm-hm. How much longer? My jaw's getting sore. ｜ 听成 How much longer my jaws getting slow?
- 误判（muffled）en-elook18-03@f Five minutes. Pop the hood for me. Now get in and turn it over when I say. ｜ 听成 5ive minutes. P the hoods for me. Now get in and turn it over when I say.
- 误判（close）en-elook20-02@f It's so sticky. It's all over my fingers. ｜ 听成 It's so sticky, it's all over my fingers.
- 误判（room）en-elook29-02@n I can't reach the next hold. My arms are done. ｜ 听成 I can't reach the next hold. My arms are done.
- 误判（room）en-elook29-03@n Use your legs. Push up with your right foot. Higher. ｜ 听成 Use your legs. push up with your right foot, higher.
- 没进 en-eafter3-01@f Hold still, you've got cum on your stomach. Let me get that. ｜ 听成 hold still. You got come on your stomach. Let me get that.
- 没进 en-eafter3-02@f Thanks. Sorry, I think I scratched your back pretty bad. ｜ 听成 Thanks, sorry, I think I scratched your back pretty bad.
- 没进 en-eafter3-03@f I'll wear it like a medal. Did I hurt you at all? ｜ 听成 I'll wear it like a medal. Did I hurt you at all.
- 没进 en-eafter3-04@f No, it was perfect. A bit sore, but the good kind. ｜ 听成 No, it was perfect. a bit sore, but the good kind.
- 没进 en-eafter3-05@f Shower with me? I promise to behave. Mostly. ｜ 听成 S we with me, I promise to behave mostly.
- 没进 en-eafter3-01@n Hold still, you've got cum on your stomach. Let me get that. ｜ 听成 Hold still, You've got come on your stomach. Let me get that.
- 没进 en-eafter3-02@n Thanks. Sorry, I think I scratched your back pretty bad. ｜ 听成 Thanks, sorry, I think I scratched you back pretty bad.
- 没进 en-eafter3-03@n I'll wear it like a medal. Did I hurt you at all? ｜ 听成 I'll wear it like a medal. Did I hurt you at all.
- 没进 en-eafter3-04@n No, it was perfect. A bit sore, but the good kind. ｜ 听成 Now, it was perfect, a bit sore, but the good kind.
- 没进 en-eafter4-02@f I was counting four, actually. You were incredible. ｜ 听成 I was counting for actually, you were incredible.
- 没进 en-eafter4-02@n I was counting four, actually. You were incredible. ｜ 听成 I was counting for actually, you were incredible.
- 没进 en-eclimax1-02@n Come for me. I want to feel you squeeze my cock. ｜ 听成 Come for me. I want to feel you squeeze my car.
- 没进 en-eclimax1-03@n Oh fuck, I'm coming. I'm coming! ｜ 听成 Oh, fuck.
- 没进 en-eclimax3-05@n I'm coming. Hold me. Hold me tight. ｜ 听成
- 没进 en-econsent1-04@f It's more than okay. You can take my bra off. ｜ 听成 It's more than okay.
- 没进 en-edirty1-01@f Tell me whose pussy this is. ｜ 听成 Tell me who pussy this is.
- 没进 en-edirty4-01@n You love having my dick this deep in you, don't you? ｜ 听成 You love having my di this deep in you, don't you.
- 没进 en-edomsub1-05@f Over my knee. You mouthed off at dinner, so that's ten spanks. Count them out loud. ｜ 听成 Over my knee. You moed off at dinner. So that's tin Sps. Count them out loud.
- 没进 en-edomsub1-05@n Over my knee. You mouthed off at dinner, so that's ten spanks. Count them out loud. ｜ 听成 Over my knee, you mouthed off at dinner. So that's 10 spaninx. Count them out loud.
- 没进 en-edomsub3-05@f On the floor, then. Crawl to me. Show me how much you want it. ｜ 听成 On the floor, then, crawl to me. Show me how much you want it.
- 没进 en-edomsub3-06@f Yes, sir. Please. I'll earn it. ｜ 听成 Yes, sir, please, I'll earn it.
- 没进 en-eflirt2-03@f Good. I want you feeling me every time you sit down today. ｜ 听成 Good, I want you feeling me every time you sit down today.
- 没进 en-eflirt2-04@f You're terrible. I've got a meeting in ten minutes and I can't stop squirming. ｜ 听成 You're terrible, I've got a meeting in 10 minutes and I can't stop squirming.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-eoral1-05@f | Mm. Don't hold back. I want you to come in my mouth. |  | 100% |
| en-eoral4-06@n | Just like that. Don't stop, I'm getting close. |  | 100% |
| en-i02-04@f | Don't stop, don't stop, I'm gonna cum. |  | 100% |
| en-eclimax3-05@n | I'm coming. Hold me. Hold me tight. |  | 100% |
| en-eoral1-05@n | Mm. Don't hold back. I want you to come in my mouth. |  | 100% |
| en-elook13-02@n | Ah hah. |  | 100% |
| en-sclimax2-01@n | Right there, don't you fucking move. I'm right on the edge. |  | 100% |
| en-eposition1-04@f | Harder. Don't be gentle with me tonight. |  | 100% |
| en-sposition1-02@f | Wait, put a pillow under my hips. Okay, now push in slow. | Okay, now pushing slow. | 75% |
| en-eclimax1-03@n | Oh fuck, I'm coming. I'm coming! | Oh, fuck. | 75% |
| en-eoral1-01@n | Lie back. I've wanted your cock in my mouth all day. | Back, I've wanted to. | 67% |
| en-sdirty1-04@f | God, yes. Call me names, it gets me so fucking wet. | Gos, coming namess against me so fucking wet. | 64% |
| en-h2climax2-03@n | I can't help it... right there, oh, I'm almost... | I dare all I'm almost. | 64% |
| en-sposition1-02@n | Wait, put a pillow under my hips. Okay, now push in slow. | Wait, Okay, now push slow. | 58% |
| en-i01-07@f | Hands off. That pussy's mine tonight. | Hs off. That puies mind tonight. | 57% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 0 | -1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 0 | +0.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 88.4 | +1.2 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 58.0 | +8.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 76.5 | +18.2 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.9 | +2.0 |
| 英语 | 关键信息命中 noisy | 44.4 | 56.6 | +12.2 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 70.1 | +14.5 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 2 | +2.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 4.8 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 26.5 | -11.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 13.5 | -11.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 7.0 | -5.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 27.5 | -12.1 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 13.9 | -13.9 ✅ 提升 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.7 | +0.6 |
| 英语 | 语种判断 synth phone | 99.8 | 99.9 | +0.1 |

退步 2 项：en 普通台词被判成人话（纯普通对话+真人单句）noisy；en 普通台词被判成人话（纯普通对话+真人单句）phone
