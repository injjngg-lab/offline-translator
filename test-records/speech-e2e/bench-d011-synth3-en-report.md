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
| synth:daily | clean | 230 | 82.2 | 79.0 | 3.3 | 28.6 / 22.4 | 86% / 83% | 1149ms |
| synth:daily | phone | 230 | 82.1 | 76.8 | 5.3 | 28.8 / 20.9 | 86% / 77% | 1125ms |
| synth:daily | noisy | 230 | 82.2 | 71.5 | 10.7 | 28.5 / 17.7 | 85% / 65% | 1117ms |
| synth:daily | close | 230 | 82.1 | 78.3 | 3.8 | 28.8 / 21.9 | 86% / 81% | 1070ms |
| synth:daily | muffled | 230 | 82.1 | 75.3 | 6.8 | 28.8 / 20.1 | 86% / 73% | 1040ms |
| synth:daily | room | 230 | 82.1 | 78.0 | 4.1 | 28.8 / 21.8 | 86% / 81% | 1064ms |
| synth:date | clean | 37 | 85.6 | 83.2 | 2.4 | 31.9 / 26.3 | 96% / 92% | 1194ms |
| synth:date | phone | 37 | 85.4 | 79.6 | 5.8 | 30.8 / 23.6 | 96% / 85% | 1172ms |
| synth:date | noisy | 37 | 85.4 | 76.6 | 8.8 | 30.8 / 22.7 | 96% / 75% | 1152ms |
| synth:date | close | 37 | 85.4 | 83.2 | 2.3 | 30.8 / 25.6 | 96% / 92% | 1117ms |
| synth:date | muffled | 37 | 85.4 | 79.3 | 6.1 | 30.8 / 23.2 | 96% / 83% | 1098ms |
| synth:date | room | 37 | 85.4 | 83.6 | 1.9 | 30.8 / 27.2 | 96% / 92% | 1125ms |
| synth:intimate | clean | 708 | 81.4 | 76.3 | 5.2 | 29.5 / 22.0 | 86% / 78% | 1165ms |
| synth:intimate | phone | 708 | 81.6 | 73.8 | 7.8 | 29.7 / 21.0 | 85% / 71% | 1137ms |
| synth:intimate | noisy | 708 | 81.6 | 67.5 | 14.1 | 29.6 / 17.3 | 85% / 58% | 1091ms |
| synth:intimate | close | 708 | 81.6 | 75.5 | 6.1 | 29.7 / 21.5 | 85% / 75% | 1077ms |
| synth:intimate | muffled | 708 | 81.6 | 72.3 | 9.4 | 29.7 / 19.6 | 85% / 67% | 1029ms |
| synth:intimate | room | 708 | 81.6 | 75.5 | 6.1 | 29.7 / 21.7 | 85% / 74% | 1087ms |
| 全部 | clean | 975 | 81.8 | 77.2 | 4.6 | 29.4 / 22.3 | 86% / 80% | 1163ms |
| 全部 | phone | 975 | 81.9 | 74.8 | 7.1 | 29.5 / 21.1 | 86% / 73% | 1136ms |
| 全部 | noisy | 975 | 81.9 | 68.8 | 13.1 | 29.4 / 17.6 | 86% / 60% | 1100ms |
| 全部 | close | 975 | 81.9 | 76.5 | 5.4 | 29.5 / 21.8 | 86% / 77% | 1077ms |
| 全部 | muffled | 975 | 81.9 | 73.2 | 8.6 | 29.5 / 19.9 | 86% / 69% | 1035ms |
| 全部 | room | 975 | 81.9 | 76.4 | 5.5 | 29.5 / 21.9 | 86% / 77% | 1083ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 18 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 273/577 | 180/577 | 66% | 3/267 | 0/0 | 0/0 |
| en | 外放 | 273/577 | 154/577 | 56% | 3/267 | 0/0 | 0/0 |
| en | 嘈杂 | 273/577 | 105/577 | 38% | 3/267 | 0/0 | 0/0 |
| en | 贴近小声 | 273/577 | 169/577 | 62% | 3/267 | 0/0 | 0/0 |
| en | 被窝闷声 | 273/577 | 153/577 | 56% | 3/267 | 0/0 | 0/0 |
| en | 真人话筒房间声 | 273/577 | 174/577 | 64% | 3/267 | 0/0 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 112 条）</summary>

- 误判（clean）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide, now arch your back and let your belly drop.
- 误判（clean）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My lower back's been killing me.
- 误判（clean）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now push your hips back to your heels, open your knees wider, breathe.
- 误判（phone）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide. Now arch your back and let your belly drop.
- 误判（phone）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My lower back's been killing me.
- 误判（phone）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now, push your hips back to your heels. Open your knees wider, breathe.
- 误判（noisy）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide. Now arch your back and let your belly drop.
- 误判（noisy）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My Lord back's been killing me.
- 误判（noisy）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now, push your heads back to your heels. Open your knees wider, breathe.
- 误判（close）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide. Now arch your back and let your belly drop.
- 误判（close）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My lower back's been killing me.
- 误判（close）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now push your hips back to your heels. Open your knees wider, breathe.
- 误判（muffled）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide, now arch your back and let your belly drop.
- 误判（muffled）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My Lord back's been killing me.
- 误判（muffled）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now push your hips back to your heels, open your knees wider, breathe.
- 误判（room）en-elook17-03@n Spread your fingers wide. Now arch your back, and let your belly drop. ｜ 听成 Spread your fingers wide, now arch your back and let your belly drop.
- 误判（room）en-elook17-04@n Oh, that feels amazing. My lower back's been killing me. ｜ 听成 Oh, that feels amazing. My Lord back's been killing me.
- 误判（room）en-elook17-05@n Now push your hips back to your heels. Open your knees wider. Breathe. ｜ 听成 Now push your hips back to your heels, open your knees wider, breathe.
- 没进 en-eafter3-01@n Hold still, you've got cum on your stomach. Let me get that. ｜ 听成 Hold still, You've got come on your stomach. Let me get that.
- 没进 en-eafter3-02@n Thanks. Sorry, I think I scratched your back pretty bad. ｜ 听成 Thanks, sorry, I think I scratched you back pretty bad.
- 没进 en-eafter3-03@n I'll wear it like a medal. Did I hurt you at all? ｜ 听成 I'll wear it like a medal. Did I hurt you at all.
- 没进 en-eafter3-04@n No, it was perfect. A bit sore, but the good kind. ｜ 听成 Now, it was perfect, a bit sore, but the good kind.
- 没进 en-eclimax1-02@n Come for me. I want to feel you squeeze my cock. ｜ 听成 Come for me. I want to feel you squeeze my car.
- 没进 en-eclimax1-03@n Oh fuck, I'm coming. I'm coming! ｜ 听成 Oh, fuck.
- 没进 en-eclimax1-04@n That's it. Fuck, I'm gonna come too. Where do you want it? ｜ 听成 That's it. Fuck, I'm going come to. Where do you want it.
- 没进 en-eclimax3-03@n Your fingers. Deeper. Oh my god, don't stop. ｜ 听成 Your fingers deeper, Oh my god. don't stop.
- 没进 en-eclimax3-05@n I'm coming. Hold me. Hold me tight. ｜ 听成
- 没进 en-eclimax4-05@n Do it. Come for me. I want it all over us both. ｜ 听成 Do it. Come for me. I want it all over us both.
- 没进 en-econsent2-04@n Fuck, yes. I'm into that. What if I need you to stop? ｜ 听成 Fuckos, I'm into that. What if I need you to stop.
- 没进 en-econsent2-05@n Say yellow to slow down and red to stop. I'll check in with you too. ｜ 听成 Say yellow to slow down and red to stop, I'll check in with you too.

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
| 英语 | COMET 从录音 clean | 79.96 | 77.16 | -2.8 ⚠️ 退步 |
| 英语 | COMET 从录音 noisy | 64.95 | 68.78 | +3.8 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 74.76 | +4.4 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 0 | -1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 0 | +0.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 65.9 | -21.3 ⚠️ 退步 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 38.5 | -11.2 ⚠️ 退步 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 56.4 | -1.9 |
| 英语 | 关键信息命中 clean | 76.9 | 79.7 | +2.8 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 60.3 | +15.9 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 72.8 | +17.2 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 3 | +3.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 3 | +3.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 3 | +3.0 ⚠️ 退步 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 4.8 | -4.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 26.5 | -11.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 13.5 | -11.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 7.0 | -5.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 27.5 | -12.1 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 13.9 | -13.9 ✅ 提升 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.7 | +0.6 |
| 英语 | 语种判断 synth phone | 99.8 | 99.9 | +0.1 |

退步 6 项：en COMET 从录音 clean；en 从录音进入成人语境（从录音÷从原文）clean；en 从录音进入成人语境（从录音÷从原文）noisy；en 普通台词被判成人话（纯普通对话+真人单句）clean；en 普通台词被判成人话（纯普通对话+真人单句）noisy；en 普通台词被判成人话（纯普通对话+真人单句）phone
