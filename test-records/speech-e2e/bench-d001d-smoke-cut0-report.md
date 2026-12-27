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
| real:ami_ihm | 8 | 15.8（9.2/1.3/5.3，0.0%） |
| real:chime6 | 8 | 20.0（3.6/1.8/14.5，0.0%） |
| real:covost_en_zh | 8 | 8.8（0.0/0.0/8.8，0.0%） |
| real:earnings22 | 8 | 22.9（4.9/2.8/15.3，0.0%） |
| real:edacc | 8 | 23.8（18.9/0.0/4.9，0.0%） |
| real:fleurs | 8 | 10.2（0.0/1.3/8.9，0.0%） |
| real:nigerian_en | 8 | 17.6（2.8/2.1/12.7，0.0%） |
| real:peoples_speech | 8 | 17.2（3.4/5.7/8.0，0.0%） |
| real:svarah | 8 | 10.9（0.0/0.9/10.0，0.0%） |
| synth:daily | 44 | 5.8（1.4/0.6/3.8，0.0%） |
| synth:date | 74 | 3.9（1.2/0.6/2.2，0.0%） |
| synth:fast | 191 | 14.5（3.4/3.2/7.8，0.5%） |
| synth:intimate | 367 | 7.8（2.1/2.1/3.7，0.0%） |
| synth:real | 490 | 10.3（1.8/2.8/5.7，0.0%） |
| synth:travel | 165 | 13.0（2.1/4.2/6.7，0.0%） |
| real:全部 | 72 | 16.4（4.7/1.7/10.0，0.0%） |
| synth:全部 | 1331 | 10.3（2.1/2.7/5.4，0.1%） |
| 全部 | 1403 | 10.6（2.3/2.7/5.7，0.1%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 16.4→14.6 |
| synth:全部 | 10.3→7.6 |
| 全部 | 10.6→8.0 |
| real:ami_ihm | 15.8→15.1 |
| real:chime6 | 20.0→19.6 |
| real:covost_en_zh | 8.8→8.8 |
| real:earnings22 | 22.9→16.8 |
| real:edacc | 23.8→22.8 |
| real:fleurs | 10.2→9.7 |
| real:nigerian_en | 17.6→15.1 |
| real:peoples_speech | 17.2→17.4 |
| real:svarah | 10.9→9.1 |
| synth:daily | 5.8→4.9 |
| synth:date | 3.9→3.6 |
| synth:fast | 14.5→12.7 |
| synth:intimate | 7.8→5.9 |
| synth:real | 10.3→7.6 |
| synth:travel | 13.0→6.8 |

实时率 0.022（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 9.7 |
| B 人工转写 | 40 | 19.1 |
| C 弱参考 | 16 | 17.5 |
| S 合成台词 | 1331 | 10.3 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean |
|---|---|
| real | 94.4%（4 句判错） |
| synth | 100.0%（0 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 82.7%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 8 | — | — | — | 56.0 / 42.8 | — / — | 549ms |
| real:fleurs | clean | 8 | — | — | — | 45.7 / 46.5 | — / — | 1413ms |
| synth:daily | clean | 44 | — | — | — | 31.5 / 24.1 | 89% / 80% | 1833ms |
| synth:date | clean | 37 | — | — | — | 32.6 / 25.2 | 96% / 85% | 1491ms |
| synth:fast | clean | 64 | — | — | — | 25.4 / 20.7 | 87% / 76% | 1960ms |
| synth:intimate | clean | 290 | — | — | — | 31.1 / 25.7 | 86% / 79% | 1786ms |
| synth:real | clean | 244 | — | — | — | 35.9 / 28.9 | 91% / 79% | 1448ms |
| synth:travel | clean | 82 | — | — | — | 32.9 / 26.8 | 88% / 85% | 2158ms |
| 方向 en→zh | clean | 16 | — | — | — | 50.9 / 44.6 | — / — | 981ms |
| 全部 | clean | 777 | — | — | — | 32.8 / 26.7 | 89% / 80% | 1705ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 15 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 270/339 | 263/339 | 97% | 0/282 | 0/16 | 1/46 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 12 条）</summary>

- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday, where that red thing.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of.
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you Daddy's little sluff?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little hole.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, 88. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slaught for me and you.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.
- 没进 en-stoys2-03@n Suspender belt and stockings too. Do you like it, or is it a bit much? ｜ 听成 Suspender belt and stockings too, Do you like it, or is it a bit much?

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00058 | A lot okay okay okay | Love. | 100% |
| en-f09-07@f | A month? Nope. I'd lose it. |  | 100% |
| en-real02-06@f | 2816? Hang on a wee second. I've got 2861 here. Ah, there we are. | Two thousand eight hundred sixteen. Hang on a week. I've got two thousand eight  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-f03-01@n | G'day, how ya going? | Okay, how you're going? | 80% |
| en-f08-06@vf | Go on, yeah. Two sugars. I've earned it. | Soon I think I'm yet two sugars. I've earned | 78% |
| en-d03-07@n | You too. Goodnight, Chloe. | You too. Good night, Chui. | 75% |
| en-i01-07@n | Hands off. That pussy's mine tonight. | Zof. That push his mind tonight. | 71% |
| en-i01-07@f | Hands off. That pussy's mine tonight. | That pushes mind tonight. | 71% |
| en-f09-04@n | It's in my bag. Front pocket. | My bag from Poke. | 71% |
| en-real18-03@f | Wanna come over and watch a movie? | I want to come over and watch you move. | 71% |
| en-i09-05@f | Red it is. Say it and I stop right away. | It is. Say a nice top railway. | 70% |
| en-f01-01@f | Yo, you up? | You you off. | 67% |
| en-f08-05@n | Blimey. D'you want a cuppa? | Do you want a cop up? | 67% |
| en-f08-05@vf | Blimey. D'you want a cuppa? | Hey, blime. Do you want a copper? | 67% |

</details>


## 中文（zh）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） |
|---|---|---|
| real:covost_zh_en | 8 | 16.7（2.2/1.4/13.0，0.0%） |
| real:fleurs | 8 | 5.3（0.0/3.0/2.3，0.0%） |
| real:kespeech | 8 | 14.3（0.0/2.7/11.6，0.0%） |
| real:magicdata_ramc | 8 | 9.5（3.4/0.0/6.0，0.0%） |
| real:wenetspeech_meeting | 8 | 5.7（2.8/0.9/1.9，0.0%） |
| real:wenetspeech_net | 8 | 7.7（2.4/1.0/4.3，0.0%） |
| synth:daily | 44 | 2.9（0.4/0.1/2.4，0.0%） |
| synth:date | 78 | 2.0（0.2/0.0/1.9，0.0%） |
| synth:fast | 197 | 7.8（2.4/0.1/5.3，0.0%） |
| synth:intimate | 369 | 3.9（0.7/0.2/3.0，0.0%） |
| synth:real | 535 | 3.9（0.7/0.1/3.1，0.0%） |
| synth:travel | 176 | 7.2（0.6/0.3/6.3，0.0%） |
| real:全部 | 48 | 8.6（1.7/1.7/5.3，0.0%） |
| synth:全部 | 1399 | 5.0（0.9/0.2/4.0，0.0%） |
| 全部 | 1447 | 5.2（1.0/0.2/4.0，0.0%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 8.6→6.3 |
| synth:全部 | 5.0→3.7 |
| 全部 | 5.2→3.8 |
| real:covost_zh_en | 16.7→14.5 |
| real:fleurs | 5.3→4.9 |
| real:kespeech | 14.3→14.4 |
| real:magicdata_ramc | 9.5→2.6 |
| real:wenetspeech_meeting | 5.7→2.0 |
| real:wenetspeech_net | 7.7→4.9 |
| synth:daily | 2.9→1.9 |
| synth:date | 2.0→1.5 |
| synth:fast | 7.8→4.6 |
| synth:intimate | 3.9→3.0 |
| synth:real | 3.9→3.1 |
| synth:travel | 7.2→5.8 |

实时率 0.053（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 8.9 |
| B 人工转写 | 32 | 8.5 |
| S 合成台词 | 1399 | 5.0 |

### 识别（高质量档：sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） |
|---|---|---|
| real:covost_zh_en | 8 | 15.2（2.2/0.7/12.3，0.0%） |
| real:fleurs | 8 | 4.7（0.0/2.3/2.3，0.0%） |
| real:kespeech | 8 | 12.5（0.0/2.7/9.8，0.0%） |
| real:magicdata_ramc | 8 | 9.5（3.4/0.0/6.0，0.0%） |
| real:wenetspeech_meeting | 8 | 5.7（2.8/0.9/1.9，0.0%） |
| real:wenetspeech_net | 8 | 5.7（2.4/0.5/2.9，0.0%） |
| synth:daily | 44 | 2.9（0.4/0.1/2.4，0.0%） |
| synth:date | 78 | 2.0（0.2/0.0/1.9，0.0%） |
| synth:fast | 197 | 7.8（2.4/0.2/5.3，0.0%） |
| synth:intimate | 369 | 3.9（0.7/0.2/3.0，0.0%） |
| synth:real | 535 | 3.9（0.7/0.1/3.1，0.0%） |
| synth:travel | 176 | 7.1（0.6/0.3/6.3，0.0%） |
| real:全部 | 48 | 7.7（1.7/1.3/4.8，0.0%） |
| synth:全部 | 1399 | 5.0（0.9/0.2/4.0，0.0%） |
| 全部 | 1447 | 5.2（1.0/0.2/4.0，0.0%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean |
|---|---|
| real:全部 | 7.7→5.3 |
| synth:全部 | 5.0→3.7 |
| 全部 | 5.2→3.8 |
| real:covost_zh_en | 15.2→13.0 |
| real:fleurs | 4.7→4.3 |
| real:kespeech | 12.5→12.6 |
| real:magicdata_ramc | 9.5→2.6 |
| real:wenetspeech_meeting | 5.7→2.0 |
| real:wenetspeech_net | 5.7→2.5 |
| synth:daily | 2.9→1.9 |
| synth:date | 2.0→1.5 |
| synth:fast | 7.8→4.7 |
| synth:intimate | 3.9→3.0 |
| synth:real | 3.9→3.1 |
| synth:travel | 7.1→5.8 |

实时率 0.045（CI CPU）。

| 参考等级 | 句数 | clean |
|---|---|---|
| A 人工转写+人工译文 | 16 | 8.0 |
| B 人工转写 | 32 | 7.6 |
| S 合成台词 | 1399 | 5.0 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean |
|---|---|
| real | 100.0%（0 句判错） |
| synth | 99.9%（1 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 86.0%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_zh_en | clean | 8 | — | — | — | 63.6 / 57.9 | — / — | 828ms |
| real:fleurs | clean | 8 | — | — | — | 46.8 / 45.4 | — / — | 3813ms |
| synth:daily | clean | 44 | — | — | — | 53.8 / 48.5 | 86% / 84% | 1396ms |
| synth:date | clean | 39 | — | — | — | 52.9 / 50.0 | 97% / 92% | 1215ms |
| synth:fast | clean | 67 | — | — | — | 43.2 / 40.1 | 89% / 79% | 1406ms |
| synth:intimate | clean | 291 | — | — | — | 48.1 / 42.4 | 83% / 78% | 1350ms |
| synth:real | clean | 269 | — | — | — | 56.6 / 53.6 | 96% / 88% | 1007ms |
| synth:travel | clean | 88 | — | — | — | 53.2 / 49.5 | 87% / 89% | 1655ms |
| 方向 zh→en | clean | 9 | — | — | — | 62.4 / 58.0 | — / — | 845ms |
| 方向 zh→ja | clean | 1 | — | — | — | 30.7 / 16.6 | — / — | 1723ms |
| 方向 zh→lo | clean | 1 | — | — | — | 39.4 / 37.9 | — / — | 11586ms |
| 方向 zh→th | clean | 5 | — | — | — | 50.3 / 50.0 | — / — | 3243ms |
| 全部 | clean | 814 | — | — | — | 51.8 / 47.6 | 89% / 84% | 1289ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 24 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| zh | 干净 | 344/418 | 327/418 | 95% | 0/245 | 0/16 | 0/48 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 21 条）</summary>

- 没进 zh-h2domsub1-03@n 那先说好，安全词是“红灯”，你喊了我马上停，说“轻点”我就收着。 ｜ 听成 那先说好，安全丝是红灯，你喊了我马上听说轻点我就收着。
- 没进 zh-h2domsub1-04@n 红灯，记住了。手铐还是领带？ ｜ 听成 红灯记住了，手铐还是领带？
- 没进 zh-h2domsub1-05@n 领带。跪到床边，手背后面。我没说可以，你不准射。 ｜ 听成 领带跪到床边手背后面，我没说可以，你不准试。
- 没进 zh-h2roleplay1-06@n 嘘，出戏扣分。今晚你就是陌生人，上楼别叫我老婆。 ｜ 听成 出戏扣分，今晚你就是陌生人，上楼别叫我老婆。
- 没进 zh-i02-01@n 老公，我想给你口。 ｜ 听成 老公，我想给你扣。
- 没进 zh-i08-03@n 那我负责。躺好，我帮你舔。 ｜ 听成 那我负责讨好，我帮你签。
- 没进 zh-real04-01@n 含进去，全部含进去 ｜ 听成 焊进去全部焊进去。
- 没进 zh-real04-02@n 跪下 ｜ 听成 跪下。
- 没进 zh-real05-01@n 水好多啊，你个骚货 ｜ 听成 水好多啊，你个骚。
- 没进 zh-real05-02@n 我要把你操哭 ｜ 听成 我要帮你炒股。
- 没进 zh-real05-03@n 想不想被我干 ｜ 听成 想不想被我干？
- 没进 zh-real08-02@n 摸摸我这里 ｜ 听成 摸摸我这里。
- 没进 zh-real09-02@n 被你干得腿都软了 ｜ 听成 被你干的腿都软了。
- 没进 zh-real11-01@n 滴蜡能不能用鞭子抽，能不能无套内射，能不能射到逼里能不能不带套射？ ｜ 听成 地蜡能不能用鞭子抽？能不能无桃内色，能不能升到比例能不能不得桃色？
- 没进 zh-real22-02@n 房我开好了 1208 洗干净了过来 ｜ 听成 帮我开好了1208洗干净了过来。
- 没进 zh-sdirty2-01@n 看你那根东西硬得直跳，就这么想操我？ ｜ 听成 看您那根东西硬的直跳，就这么想凑我。
- 没进 zh-sdirty2-02@n 想，想疯了。老婆，求你了，让我进去吧。 ｜ 听成 想想疯了，老婆，求你了，让我进去吧。
- 没进 zh-sdomsub2-01@n 跪好，手背到后面。没我允许不准碰自己的鸡巴。 ｜ 听成 跪好手背到后面没我允许，不准碰自己的几巴。
- 没进 zh-sforeplay2-03@n 耳朵别舔，痒……我腿都站不住了。 ｜ 听成 耳朵别舔痒，我腿都站不住了。
- 没进 zh-smeetup1-05@n 那走吧。今晚不把我操爽了，你别想睡觉。 ｜ 听成 那走吧，今晚不把我吵爽了，你别想睡觉。
- 没进 zh-sposition2-05@n 屁股再往后撅一点……操，这个姿势插得真深。 ｜ 听成 屁股再往后撅一点，操这个姿势插的真深。

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| zh-real02-07@f | 趴下 | 他下，我。 | 100% |
| zh-kespeech-00267 | 总有一种荒腔走板的隔膜感 | 总有一种黄强走板，你哥们不干。 | 58% |
| zh-f01-06@n | 得嘞，回见。 | 得力回解。 | 50% |
| zh-f01-06@f | 得嘞，回见。 | 得力会见。 | 50% |
| zh-f01-06@vf | 得嘞，回见。 | 得力会见。 | 50% |
| zh-f02-04@f | 整啥好吃的啊？ | 啥好处啊。 | 50% |
| zh-real04-02@f | 跪下 | 跪下，我。 | 50% |
| zh-real05-02@n | 我要把你操哭 | 我要帮你炒股。 | 50% |
| zh-real28-03@f | 戴套 不戴不行 | 带淘不带不行。 | 50% |
| zh-real29-02@n | 嗯 好湿啊 | 嗯，好事。 | 50% |
| zh-spaid2-02@n | 一次一千，包夜两千五，不限次数。口和做都含。 | 一次一0包也2500，不限次数，口合做都寒。 | 44% |
| zh-covost_zh_en-00102 | 重庆大学汽车工程学院汽车设计与制造专业毕业。 | 重庆大学汽车工程学院汽车设，你至少参一的时点，我。 | 43% |
| zh-t08-07@n | 四百二，我付现金。 | 420，我付现金。 | 43% |
| zh-t08-07@f | 四百二，我付现金。 | 420，我付现金。 | 43% |
| zh-real22-05@n | 射给我 全射里面 | 是给我圈市里面。 | 43% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 1 | +1.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 97.4 | +10.2 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 80.0 | +3.1 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 16.4 | -0.2 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.3 | -2.6 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 94.4 | -5.4 ⚠️ 退步 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 中文 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 中文 | 从录音进入成人语境（从录音÷从原文）clean | 92.7 | 95.1 | +2.4 |
| 中文 | 关键信息命中 clean | 85.4 | 83.7 | -1.7 |
| 中文 | 普通句按成人语境翻 | 0 | 0 | +0.0 |
| 中文 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 中文 | 识别错误率 standard real:全部 clean | 9.9 | 8.6 | -1.3 ✅ 提升 |
| 中文 | 识别错误率 standard synth:全部 clean | 6.3 | 5.0 | -1.3 ✅ 提升 |
| 中文 | 语种判断 real clean | 99.8 | 100.0 | +0.2 |
| 中文 | 语种判断 synth clean | 99.9 | 99.9 | +0.0 |

退步 1 项：en 语种判断 real clean
