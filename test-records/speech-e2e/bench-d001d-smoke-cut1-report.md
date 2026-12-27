# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：cohere2-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） |
|---|---|---|
| real:ami_ihm | 8 | 13.2（6.6/1.3/5.3，0.0%） |
| real:chime6 | 8 | 21.8（3.6/1.8/16.4，0.0%） |
| real:covost_en_zh | 8 | 12.5（0.0/5.0/7.5，0.0%） |
| real:earnings22 | 8 | 22.2（6.2/4.2/11.8，0.0%） |
| real:edacc | 8 | 14.8（9.0/0.0/5.7，0.0%） |
| real:fleurs | 8 | 10.2（0.0/1.3/8.9，0.0%） |
| real:nigerian_en | 8 | 17.6（1.4/2.1/14.1，0.0%） |
| real:peoples_speech | 8 | 26.4（3.4/12.6/10.3，0.0%） |
| real:svarah | 8 | 10.0（0.0/1.8/8.2，0.0%） |
| synth:daily | 44 | 4.9（0.8/0.9/3.1，0.0%） |
| synth:date | 74 | 3.8（0.5/0.6/2.8，0.0%） |
| synth:fast | 191 | 13.8（2.9/3.3/7.6，0.0%） |
| synth:intimate | 367 | 8.3（2.0/2.4/4.0，0.0%） |
| synth:real | 490 | 10.2（1.5/3.2/5.5，0.0%） |
| synth:travel | 165 | 13.0（1.7/4.6/6.8，0.0%） |
| real:全部 | 72 | 16.1（3.3/3.1/9.8，0.0%） |
| synth:全部 | 1331 | 10.3（1.8/3.0/5.4，0.0%） |
| 全部 | 1403 | 10.6（1.9/3.0/5.7，0.0%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 16.1→14.9 |
| synth:全部 | 10.3→7.5 |
| 全部 | 10.6→7.9 |
| real:ami_ihm | 13.2→12.3 |
| real:chime6 | 21.8→21.4 |
| real:covost_en_zh | 12.5→12.5 |
| real:earnings22 | 22.2→16.8 |
| real:edacc | 14.8→14.9 |
| real:fleurs | 10.2→9.7 |
| real:nigerian_en | 17.6→16.5 |
| real:peoples_speech | 26.4→26.7 |
| real:svarah | 10.0→9.1 |
| synth:daily | 4.9→4.1 |
| synth:date | 3.8→3.2 |
| synth:fast | 13.8→12.0 |
| synth:intimate | 8.3→6.5 |
| synth:real | 10.2→7.3 |
| synth:travel | 13.0→6.9 |

实时率 0.041（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 11.0 |
| B 人工转写 | 40 | 16.4 |
| C 弱参考 | 16 | 21.0 |
| S 合成台词 | 1331 | 10.3 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean |
|---|---|
| real | 93.1%（5 句判错） |
| synth | 99.8%（2 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.2%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 8 | — | — | — | 56.2 / 42.3 | — / — | 618ms |
| real:fleurs | clean | 8 | — | — | — | 42.2 / 42.0 | — / — | 1371ms |
| synth:daily | clean | 44 | — | — | — | 31.6 / 24.4 | 89% / 84% | 1384ms |
| synth:date | clean | 37 | — | — | — | 32.2 / 28.0 | 96% / 90% | 1049ms |
| synth:fast | clean | 64 | — | — | — | 25.9 / 20.9 | 87% / 76% | 1423ms |
| synth:intimate | clean | 290 | — | — | — | 31.1 / 24.8 | 87% / 78% | 1159ms |
| synth:real | clean | 244 | — | — | — | 35.5 / 28.7 | 90% / 78% | 953ms |
| synth:travel | clean | 82 | — | — | — | 32.9 / 25.2 | 88% / 82% | 1519ms |
| 方向 en→zh | clean | 16 | — | — | — | 49.2 / 42.1 | — / — | 995ms |
| 全部 | clean | 777 | — | — | — | 32.7 / 26.3 | 89% / 79% | 1158ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 14 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 270/339 | 254/339 | 94% | 0/282 | 0/16 | 0/46 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 18 条）</summary>

- 没进 en-h2meetup1-04@n Cute. You vers? I wanna get fucked tonight, not just blow you. ｜ 听成 Universe, I want to get fucked tonight. Not just blow you.
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Light back, baby. I want to grow down on you.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time on top of.
- 没进 en-i09-02@n Is that a vibrator? You're so bad. ｜ 听成 Is that a vibrator? You're so bad.
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little slug?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little hole.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, eighty-eight. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real14-02@n Send nudes, I miss your body. ｜ 听成 Excel nudes. I miss your body.
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slat for me, aren't you?
- 没进 en-safter1-02@n Right? I didn't know I could get that loud. The neighbors definitely heard. ｜ 听成 meal, right? I didn't know I could get that loud. The neighbors definitely heard.
- 没进 en-safter1-03@n Let them. Hang on, I'll grab a towel and clean you up. ｜ 听成 Let them. Hang on. I'll grab a towel and clean you up.
- 没进 en-safter2-04@n Sorry, not sorry. I've never come that hard in my life. ｜ 听成 Sorry, not sorry. I've never come that heart in my life.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-sforeplay1-03@n Mm, you smell amazing. Can I kiss your neck? ｜ 听成 You smell amazing. Can I kiss your neck?
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.
- 没进 en-stoys2-03@n Suspender belt and stockings too. Do you like it, or is it a bit much? ｜ 听成 Suspender belt and stockings too, Do you like it, or is it a bit much?

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-covost_en_zh-00063 | Sheldon glanced at the thermometer. | Sheldon lands at the third of the day. | 100% |
| en-real07-07@f | Ass up. | as so. | 100% |
| en-real08-04@n | Arch your back. | our our cure back. | 100% |
| en-real23-07@f | whose pussy is this? say it | Let's because he has this. Say. | 100% |
| en-real26-01@n | suck it | Sakit. | 100% |
| en-real02-06@n | 2816? Hang on a wee second. I've got 2861 here. Ah, there we are. | two thousand eight hundred and sixteen. Hang on a we second. I've got two thousa | 93% |
| en-real02-06@f | 2816? Hang on a wee second. I've got 2861 here. Ah, there we are. | Two thousand eight hundred sixteen. Hang on a week. I've got two thousand eight  | 93% |
| en-edacc-00058 | A lot okay okay okay | Long. Okay. | 80% |
| en-f03-01@n | G'day, how ya going? | Okay, how you're going? | 80% |
| en-earnings22-00007 | Um, thank you, Miriam. | Thank you, Thank you, medium. | 75% |
| en-i01-07@n | Hands off. That pussy's mine tonight. | Zov, That pushes mind tonight. | 71% |
| en-i01-07@f | Hands off. That pussy's mine tonight. | That pushes mind tonight. | 71% |
| en-f07-07@vf | Okay, fine, you kinda did. Whatever. | find you kind of did whatever. | 67% |
| en-f08-05@n | Blimey. D'you want a cuppa? | Fly me. Do you want a copper? | 67% |
| en-f08-05@f | Blimey. D'you want a cuppa? | Play me. Do you want a copper? | 67% |

</details>


## 中文（zh）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） |
|---|---|---|
| real:covost_zh_en | 8 | 12.3（2.2/1.4/8.7，0.0%） |
| real:fleurs | 8 | 3.7（0.0/2.3/1.3，0.0%） |
| real:kespeech | 8 | 16.1（0.0/6.2/9.8，0.0%） |
| real:magicdata_ramc | 8 | 10.3（3.4/0.0/6.9，0.0%） |
| real:wenetspeech_meeting | 8 | 5.2（2.4/0.5/2.4，0.0%） |
| real:wenetspeech_net | 8 | 6.7（2.9/0.5/3.3，0.0%） |
| synth:daily | 44 | 2.5（0.4/0.1/2.0，0.0%） |
| synth:date | 78 | 2.1（0.1/0.0/2.0，0.0%） |
| synth:fast | 197 | 7.7（2.3/0.2/5.1，0.0%） |
| synth:intimate | 369 | 4.1（0.6/0.2/3.3，0.0%） |
| synth:real | 535 | 4.5（0.8/0.1/3.6，0.0%） |
| synth:travel | 176 | 7.4（0.5/0.2/6.7，0.0%） |
| real:全部 | 48 | 7.6（1.7/1.7/4.3，0.0%） |
| synth:全部 | 1399 | 5.3（0.9/0.1/4.2，0.0%） |
| 全部 | 1447 | 5.4（0.9/0.2/4.2，0.0%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 7.6→5.5 |
| synth:全部 | 5.3→4.0 |
| 全部 | 5.4→4.1 |
| real:covost_zh_en | 12.3→10.1 |
| real:fleurs | 3.7→3.6 |
| real:kespeech | 16.1→16.2 |
| real:magicdata_ramc | 10.3→3.5 |
| real:wenetspeech_meeting | 5.2→2.0 |
| real:wenetspeech_net | 6.7→3.9 |
| synth:daily | 2.5→1.4 |
| synth:date | 2.1→1.6 |
| synth:fast | 7.7→4.6 |
| synth:intimate | 4.1→3.3 |
| synth:real | 4.5→3.7 |
| synth:travel | 7.4→6.0 |

实时率 0.111（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 6.4 |
| B 人工转写 | 32 | 8.5 |
| S 合成台词 | 1399 | 5.3 |

### 识别（高质量档：sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） |
|---|---|---|
| real:covost_zh_en | 8 | 12.3（2.2/1.4/8.7，0.0%） |
| real:fleurs | 8 | 3.7（0.0/2.3/1.3，0.0%） |
| real:kespeech | 8 | 8.9（0.0/1.8/7.1，0.0%） |
| real:magicdata_ramc | 8 | 10.3（3.4/0.0/6.9，0.0%） |
| real:wenetspeech_meeting | 8 | 6.2（2.8/0.9/2.4，0.0%） |
| real:wenetspeech_net | 8 | 8.1（2.9/0.5/4.8，0.0%） |
| synth:daily | 44 | 2.5（0.4/0.1/2.0，0.0%） |
| synth:date | 78 | 2.1（0.1/0.0/2.0，0.0%） |
| synth:fast | 197 | 7.6（2.3/0.2/5.1，0.0%） |
| synth:intimate | 369 | 4.1（0.6/0.2/3.3，0.0%） |
| synth:real | 535 | 4.5（0.8/0.1/3.6，0.0%） |
| synth:travel | 176 | 7.4（0.5/0.2/6.7，0.0%） |
| real:全部 | 48 | 7.4（1.7/1.3/4.3，0.0%） |
| synth:全部 | 1399 | 5.3（0.9/0.2/4.2，0.0%） |
| 全部 | 1447 | 5.4（0.9/0.2/4.2，0.0%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 7.4→5.0 |
| synth:全部 | 5.3→4.0 |
| 全部 | 5.4→4.0 |
| real:covost_zh_en | 12.3→10.1 |
| real:fleurs | 3.7→3.6 |
| real:kespeech | 8.9→8.1 |
| real:magicdata_ramc | 10.3→3.5 |
| real:wenetspeech_meeting | 6.2→3.0 |
| real:wenetspeech_net | 8.1→4.9 |
| synth:daily | 2.5→1.4 |
| synth:date | 2.1→1.6 |
| synth:fast | 7.6→4.6 |
| synth:intimate | 4.1→3.3 |
| synth:real | 4.5→3.7 |
| synth:travel | 7.4→6.0 |

实时率 0.097（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 6.4 |
| B 人工转写 | 32 | 8.0 |
| S 合成台词 | 1399 | 5.3 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean |
|---|---|
| real | 100.0%（0 句判错） |
| synth | 100.0%（0 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 84.7%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_zh_en | clean | 8 | — | — | — | 63.5 / 62.3 | — / — | 1060ms |
| real:fleurs | clean | 8 | — | — | — | 45.9 / 44.7 | — / — | 5280ms |
| synth:daily | clean | 44 | — | — | — | 53.8 / 47.8 | 87% / 86% | 1633ms |
| synth:date | clean | 39 | — | — | — | 53.1 / 50.0 | 97% / 90% | 1393ms |
| synth:fast | clean | 67 | — | — | — | 42.6 / 40.8 | 90% / 85% | 1618ms |
| synth:intimate | clean | 291 | — | — | — | 48.1 / 41.8 | 83% / 76% | 1498ms |
| synth:real | clean | 269 | — | — | — | 56.7 / 52.6 | 96% / 87% | 1059ms |
| synth:travel | clean | 88 | — | — | — | 53.6 / 49.2 | 88% / 88% | 1956ms |
| 方向 zh→en | clean | 9 | — | — | — | 62.3 / 61.3 | — / — | 1074ms |
| 方向 zh→ja | clean | 1 | — | — | — | 23.5 / 16.6 | — / — | 2381ms |
| 方向 zh→lo | clean | 1 | — | — | — | 39.7 / 40.7 | — / — | 17554ms |
| 方向 zh→th | clean | 5 | — | — | — | 50.2 / 49.5 | — / — | 4225ms |
| 全部 | clean | 814 | — | — | — | 51.8 / 47.0 | 89% / 83% | 1447ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 24 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| zh | 干净 | 344/418 | 328/418 | 95% | 0/245 | 0/16 | 0/48 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 19 条）</summary>

- 没进 zh-h2domsub1-03@n 那先说好，安全词是“红灯”，你喊了我马上停，说“轻点”我就收着。 ｜ 听成 那先说好，安全丝是红灯，你喊了我马上听说清点，我就收着。
- 没进 zh-h2domsub1-04@n 红灯，记住了。手铐还是领带？ ｜ 听成 红灯记住了，手铐还是领带。
- 没进 zh-h2roleplay1-06@n 嘘，出戏扣分。今晚你就是陌生人，上楼别叫我老婆。 ｜ 听成 嘘出戏扣分，今晚你就是陌生人，上楼别叫我老婆。
- 没进 zh-i02-01@n 老公，我想给你口。 ｜ 听成 老公，我想给你扣。
- 没进 zh-i08-03@n 那我负责。躺好，我帮你舔。 ｜ 听成 那我负责谈好，我帮你签。
- 没进 zh-real03-01@n 坐上来自己动 ｜ 听成 坐上来自己炖。
- 没进 zh-real03-02@n 慢一点，太深了 ｜ 听成 慢一点太深了。
- 没进 zh-real04-01@n 含进去，全部含进去 ｜ 听成 焊进去全部焊进去。
- 没进 zh-real04-02@n 跪下 ｜ 听成 跪下。
- 没进 zh-real05-01@n 水好多啊，你个骚货 ｜ 听成 水好多啊，你个骚。
- 没进 zh-real05-02@n 我要把你操哭 ｜ 听成 我要帮炒。
- 没进 zh-real08-02@n 摸摸我这里 ｜ 听成 摸摸我这里。
- 没进 zh-real15-05@n 昨晚套破了，我明天去买紧急避孕药 ｜ 听成 昨晚逃跑了，我明天去买紧急避孕药。
- 没进 zh-real22-02@n 房我开好了 1208 洗干净了过来 ｜ 听成 帮我开好了1208洗干净了过来。
- 没进 zh-sdirty2-01@n 看你那根东西硬得直跳，就这么想操我？ ｜ 听成 看你那根东西硬的直跳，就这么想凑我。
- 没进 zh-sdirty2-02@n 想，想疯了。老婆，求你了，让我进去吧。 ｜ 听成 想想疯了，老婆求你了，让我进去吧。
- 没进 zh-sdomsub2-01@n 跪好，手背到后面。没我允许不准碰自己的鸡巴。 ｜ 听成 跪好手背到后面没我允许，不准碰自己的几巴。
- 没进 zh-sforeplay2-03@n 耳朵别舔，痒……我腿都站不住了。 ｜ 听成 耳朵别舔痒，我腿都站不住了。
- 没进 zh-sposition2-05@n 屁股再往后撅一点……操，这个姿势插得真深。 ｜ 听成 屁股再往后撅一点，操这个姿势插的真深。

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| zh-real08-05@f | 舔我奶头 | 想我奈。 | 75% |
| zh-real05-02@n | 我要把你操哭 | 我要帮炒。 | 67% |
| zh-real27-09@n | 叫老公 | 旧老工。 | 67% |
| zh-real29-05@n | 疼吗 我轻点 | 腾妈？我清点。 | 60% |
| zh-kespeech-00033 | 很难找到性格完全一致的两个人 | 个，然后上回来很难找到性格完全以及的两个人。 | 57% |
| zh-real17-08@f | 我要射了，射哪儿？ | 我要设设哪。 | 57% |
| zh-kespeech-00267 | 总有一种荒腔走板的隔膜感 | 总有一种黄腔走般的格们不敢。 | 50% |
| zh-f01-06@f | 得嘞，回见。 | 得力会见。 | 50% |
| zh-f01-06@vf | 得嘞，回见。 | 得力会见。 | 50% |
| zh-f02-04@vf | 整啥好吃的啊？ | 蒸烧烤吃的啊。 | 50% |
| zh-real03-03@n | 别停，继续 | 闭庭继续。 | 50% |
| zh-real05-06@n | 鸡巴好大 | 鸡勿好带。 | 50% |
| zh-real06-08@f | 你好会啊 | 你好坏呀。 | 50% |
| zh-real07-08@n | 亲我 | 请我。 | 50% |
| zh-real11-07@f | 能口爆吗 | 能可报吗？ | 50% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 94.1 | +6.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.3 | +2.4 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 16.1 | -0.5 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.3 | -2.6 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 93.1 | -6.7 ⚠️ 退步 |
| 英语 | 语种判断 synth clean | 100.0 | 99.8 | -0.2 |
| 中文 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 中文 | 从录音进入成人语境（从录音÷从原文）clean | 92.7 | 95.3 | +2.6 |
| 中文 | 关键信息命中 clean | 85.4 | 83.0 | -2.4 ⚠️ 退步 |
| 中文 | 普通句按成人语境翻 | 0 | 0 | +0.0 |
| 中文 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 中文 | 识别错误率 standard real:全部 clean | 9.9 | 7.6 | -2.3 ✅ 提升 |
| 中文 | 识别错误率 standard synth:全部 clean | 6.3 | 5.3 | -1.0 |
| 中文 | 语种判断 real clean | 99.8 | 100.0 | +0.2 |
| 中文 | 语种判断 synth clean | 99.9 | 100.0 | +0.1 |

退步 2 项：en 语种判断 real clean；zh 关键信息命中 clean
