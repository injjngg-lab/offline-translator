# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：voxnexus-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | whisper 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| synth:daily | 459 | 3.4（1.1/0.2/2.1，0.2%） | 2.9（0.6/0.2/2.1，0.2%） | 17.9（7.6/0.6/9.8，2.0%） |
| synth:date | 74 | 3.9（0.9/0.5/2.5，0.0%） | 4.7（0.9/0.5/3.3，0.0%） | 15.4（5.9/0.9/8.6，1.4%） |
| synth:intimate | 1417 | 5.8（2.4/0.7/2.8，0.5%） | 7.6（3.7/0.8/3.1，1.8%） | 25.4（16.4/0.9/8.1，8.5%） |
| synth:全部 | 1950 | 5.2（2.0/0.6/2.6，0.4%） | 6.4（2.8/0.6/2.9，1.3%） | 23.2（13.9/0.8/8.5，6.7%） |
| 全部 | 1950 | 5.2（2.0/0.6/2.6，0.4%） | 6.4（2.8/0.6/2.9，1.3%） | 23.2（13.9/0.8/8.5，6.7%） |

实时率 0.022（CI CPU）。

| 参考等级 | 句数 | clean | close | whisper |
|---|---|---|---|---|
| S 合成台词 | 1950 | 5.2 | 6.4 | 23.2 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | whisper 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| synth:daily | 459 | 1.9（0.3/0.2/1.4，0.2%） | 2.6（0.3/0.2/2.0，0.0%） | 13.9（5.9/0.6/7.4，1.5%） |
| synth:date | 74 | 2.8（0.2/0.6/2.0，0.0%） | 4.1（0.8/0.7/2.6，0.0%） | 14.7（4.8/1.6/8.3，2.7%） |
| synth:intimate | 1417 | 5.8（2.0/1.5/2.3，0.7%） | 6.9（3.3/1.0/2.6，1.8%） | 24.3（15.0/1.4/7.9，9.2%） |
| synth:全部 | 1950 | 4.7（1.6/1.1/2.1，0.6%） | 5.8（2.5/0.8/2.4，1.3%） | 21.4（12.4/1.2/7.8，7.1%） |
| 全部 | 1950 | 4.7（1.6/1.1/2.1，0.6%） | 5.8（2.5/0.8/2.4，1.3%） | 21.4（12.4/1.2/7.8，7.1%） |

实时率 0.093（CI CPU）。

| 参考等级 | 句数 | clean | close | whisper |
|---|---|---|---|---|
| S 合成台词 | 1950 | 4.7 | 5.8 | 21.4 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | close | whisper |
|---|---|---|---|
| real | — | — | — |
| synth | 100.0%（0 句判错） | 99.9%（2 句判错） | 99.8%（4 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 91.8%，close 90.7%，whisper 68.9%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| synth:daily | clean | 230 | — | — | — | 28.7 / 24.2 | 86% / 83% | 980ms |
| synth:daily | close | 230 | — | — | — | 28.7 / 24.8 | 86% / 83% | 806ms |
| synth:daily | whisper | 230 | — | — | — | 28.7 / 20.4 | 86% / 69% | 1003ms |
| synth:date | clean | 37 | — | — | — | 30.8 / 26.5 | 96% / 92% | 1058ms |
| synth:date | close | 37 | — | — | — | 30.8 / 26.7 | 96% / 92% | 898ms |
| synth:date | whisper | 37 | — | — | — | 30.8 / 22.5 | 96% / 73% | 991ms |
| synth:intimate | clean | 708 | — | — | — | 29.6 / 24.0 | 86% / 80% | 1086ms |
| synth:intimate | close | 708 | — | — | — | 29.6 / 23.7 | 86% / 79% | 939ms |
| synth:intimate | whisper | 708 | — | — | — | 29.6 / 19.0 | 86% / 62% | 990ms |
| 全部 | clean | 975 | — | — | — | 29.4 / 24.1 | 86% / 81% | 1060ms |
| 全部 | close | 975 | — | — | — | 29.4 / 24.0 | 86% / 80% | 905ms |
| 全部 | whisper | 975 | — | — | — | 29.4 / 19.5 | 86% / 64% | 993ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 0 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 369/577 | 331/577 | 90% | 0/267 | 0/0 | 0/0 |
| en | 贴近小声 | 369/577 | 324/577 | 88% | 0/267 | 0/0 | 0/0 |
| en | 贴近耳语 | 369/577 | 262/577 | 71% | 1/267 | 0/0 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 42 条）</summary>

- 误判（whisper）en-elook13-03@n You'll feel a pinch, then it'll go numb. Try not to swallow. ｜ 听成 Then it'll go numb. Try not to swallow.
- 没进 en-eafter3-01@n Hold still, you've got cum on your stomach. Let me get that. ｜ 听成 Hold still. You've got come on your stomach. Let me get that.
- 没进 en-eafter3-02@n Thanks. Sorry, I think I scratched your back pretty bad. ｜ 听成 Thanks. Sorry, I think I scratched your back pretty bad.
- 没进 en-eafter3-03@n I'll wear it like a medal. Did I hurt you at all? ｜ 听成 I'll wear it like a metal. Did I hurt you at all?
- 没进 en-eafter3-04@n No, it was perfect. A bit sore, but the good kind. ｜ 听成 Now it was perfect, a bit sore, but the good kind.
- 没进 en-eafter3-05@n Shower with me? I promise to behave. Mostly. ｜ 听成 Shower with me, I promise to behave mostly.
- 没进 en-eafter4-02@n I was counting four, actually. You were incredible. ｜ 听成 I was counting four. Actually, you were incredible.
- 没进 en-eclimax1-02@n Come for me. I want to feel you squeeze my cock. ｜ 听成 Come for me. I want to feel you squeeze my car.
- 没进 en-eclimax3-05@n I'm coming. Hold me. Hold me tight. ｜ 听成
- 没进 en-edirty1-01@n Tell me whose pussy this is. ｜ 听成 Tell me who's busy this is.
- 没进 en-edirty3-04@n Filthy. Call me your slut. Tell me how wet I get for you. ｜ 听成 Call me your sled. Tell me how wet I get for you.
- 没进 en-edirty4-01@n You love having my dick this deep in you, don't you? ｜ 听成 You love having my deck this deep in you, don't you?
- 没进 en-eforeplay1-03@n Come here. Let me rub them. Just lean back against me. ｜ 听成 Come here, let me rub them. Just lean back against me.
- 没进 en-eforeplay1-04@n Mmm. That's nice. Your hands are warm. You can go lower. ｜ 听成 That's nice. Your hands are warm. You can go lower.
- 没进 en-ehookup3-04@n Can host till midnight. Roommate's out. Send a face pic first. ｜ 听成 Can hose till midnight. Roommates out. Send a Facebook pick first.
- 没进 en-ehotel3-03@n There's one with a mirror on the ceiling. And one with a jacuzzi. ｜ 听成 There's one with a mirror on the ceiling and one with a joozi.
- 没进 en-ehotel3-04@n Jacuzzi. Three hours. I want to take my time with you. ｜ 听成 Jacuzzi, three hours. I want to take my time with you.
- 没进 en-ehotel3-05@n Three hours? Ambitious. I like it. Do they sell condoms at the desk? ｜ 听成 Three hours ambitious. I like it. Do they sell condoms at the desk?
- 没进 en-ehotel4-05@n I did. Big enough for two. Get in there, I'll wash your back and then some. ｜ 听成 I did. Big enough for two. Get in there. I'll wash your back and then some.
- 没进 en-eoral1-01@n Lie back. I've wanted your cock in my mouth all day. ｜ 听成 I've wanted to.
- 没进 en-eoral1-02@n Fuck, your tongue. Go slow, I wanna make this last. ｜ 听成 Fuck your ton. Go slow. I want to make this last.
- 没进 en-eoral1-05@n Mm. Don't hold back. I want you to come in my mouth. ｜ 听成
- 没进 en-eoral4-06@n Just like that. Don't stop, I'm getting close. ｜ 听成
- 没进 en-eposition2-02@n Yes, ma'am. I love watching you from down here. ｜ 听成 Yes, ma'am. I love watching you from down here.
- 没进 en-eposition4-02@n Okay. Use more lube first. It's been a while for me. ｜ 听成 Okay, use more lube first. It's been a while for me.
- 没进 en-eposition4-03@n I've got you. Breathe out. I'm just going to ease in. ｜ 听成 I've got you. Breathe out. I'm just going to ease in.
- 没进 en-eremote1-04@n God, yes. Turn around. Slowly. Now let the straps fall. ｜ 听成 God yes, turn around slowly. Now let the straps fall.
- 没进 en-eremote2-02@n Just a thong. I took everything else off when your text came through. ｜ 听成 Just a thong. I took everything else off when your text came through.
- 没进 en-estop1-03@n It's too deep at that angle. It's pinching. ｜ 听成 It's too deep at that angle. It's pinching.
- 没进 en-estop1-04@n Sorry. Do you want to switch, or should we take a break? ｜ 听成 Sorry. Do you want to switch or should we take a break?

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
| en-sposition1-02@f | Wait, put a pillow under my hips. Okay, now push in slow. | Okay, now pleashing slow. | 75% |
| en-eclimax1-03@n | Oh fuck, I'm coming. I'm coming! | Oh fuck. | 75% |
| en-eoral1-01@n | Lie back. I've wanted your cock in my mouth all day. | I've wanted to. | 75% |
| en-eremote1-01@f | Can you hear me okay? The wifi here is awful. | The Wi-Fi is awful. | 70% |
| en-sposition1-02@n | Wait, put a pillow under my hips. Okay, now push in slow. | Wait, Okay, now pushing slow. | 67% |
| en-h2climax2-03@n | I can't help it... right there, oh, I'm almost... | I dare all. I'm almost. | 64% |
| en-h2climax1-02@n | Not yet. Hold it, I'm so close. Rub my clit. | Not yet. Holding him so close! | 64% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 89.7 | +2.5 |
| 英语 | 关键信息命中 clean | 76.9 | 81.1 | +4.2 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 4.7 | -4.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 5.2 | -7.7 ✅ 提升 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |

退步 0 项。
