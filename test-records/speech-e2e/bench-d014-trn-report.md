# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：voxnexus-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | muffled 错误率（删/插/替，整句漏） | room 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|---|
| synth:daily | 1169 | 4.3（1.0/0.2/3.1，0.2%） | 13.5（1.6/5.7/6.3，0.3%） | 24.2（10.7/2.2/11.4，6.0%） | 5.0（1.0/0.3/3.7，0.0%） | 14.6（3.2/0.7/10.8，1.1%） | 6.7（1.3/0.4/5.1，0.0%） |
| synth:intimate | 1183 | 7.8（2.6/1.1/4.1，1.9%） | 18.1（3.7/6.9/7.5，2.3%） | 29.3（14.9/2.7/11.7，10.4%） | 9.9（4.3/1.0/4.5，3.2%） | 18.8（6.6/1.4/10.8，5.3%） | 9.9（2.0/1.4/6.5，0.8%） |
| synth:全部 | 2352 | 6.2（1.9/0.7/3.7，1.0%） | 15.9（2.7/6.3/6.9，1.3%） | 26.9（12.9/2.4/11.5，8.2%） | 7.6（2.7/0.7/4.2，1.6%） | 16.8（5.0/1.1/10.8，3.2%） | 8.4（1.7/0.9/5.8，0.4%） |
| 全部 | 2352 | 6.2（1.9/0.7/3.7，1.0%） | 15.9（2.7/6.3/6.9，1.3%） | 26.9（12.9/2.4/11.5，8.2%） | 7.6（2.7/0.7/4.2，1.6%） | 16.8（5.0/1.1/10.8，3.2%） | 8.4（1.7/0.9/5.8，0.4%） |

实时率 0.041（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|---|
| S 合成台词 | 2352 | 6.2 | 15.9 | 26.9 | 7.6 | 16.8 | 8.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 9.5（74） | 12.2（77） | 28.8（98） | 63.6（66） | 27.0（315） |
| 街道车流 | 7.0（82） | 13.2（94） | 24.7（91） | 49.2（108） | 24.6（375） |
| 公交地铁 | 9.4（78） | 9.2（78） | 17.5（88） | 28.5（85） | 16.7（329） |
| 音乐电视 | 13.5（96） | 25.4（79） | 61.2（86） | 102.9（69） | 46.2（330） |
| 风声雨声 | 8.5（85） | 15.7（97） | 25.0（63） | 37.2（102） | 22.1（347） |
| 室内底噪 | 10.1（83） | 13.6（73） | 26.8（70） | 41.6（67） | 22.2（293） |
| 人群嘈杂 | 12.7（87） | 15.5（88） | 26.8（90） | 60.0（98） | 30.1（363） |
| 全部 | 10.1 | 15.1 | 29.7 | 52.3 | 26.9 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） | close 错误率（删/插/替，整句漏） | muffled 错误率（删/插/替，整句漏） | room 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|---|
| synth:daily | 1169 | 3.0（0.8/0.2/2.0，0.2%） | 13.0（1.5/4.9/6.6，0.6%） | 25.2（7.8/3.4/14.1，4.3%） | 3.8（0.8/0.3/2.7，0.0%） | 12.5（1.8/0.9/9.8，0.6%） | 5.5（1.0/0.5/4.1，0.0%） |
| synth:intimate | 1183 | 6.9（2.2/1.8/2.8，2.2%） | 20.7（3.8/8.1/8.8，2.8%） | 32.3（12.8/4.3/15.1，8.3%） | 9.0（4.0/1.4/3.6，3.9%） | 19.9（6.1/2.4/11.4，6.4%） | 10.3（1.5/2.1/6.7，0.4%） |
| synth:全部 | 2352 | 5.1（1.6/1.0/2.4，1.2%） | 17.1（2.7/6.6/7.8，1.7%） | 28.9（10.4/3.9/14.6，6.3%） | 6.5（2.5/0.9/3.2，2.0%） | 16.4（4.1/1.7/10.6，3.5%） | 8.0（1.2/1.4/5.4，0.2%） |
| 全部 | 2352 | 5.1（1.6/1.0/2.4，1.2%） | 17.1（2.7/6.6/7.8，1.7%） | 28.9（10.4/3.9/14.6，6.3%） | 6.5（2.5/0.9/3.2，2.0%） | 16.4（4.1/1.7/10.6，3.5%） | 8.0（1.2/1.4/5.4，0.2%） |

实时率 0.2（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|---|
| S 合成台词 | 2352 | 5.1 | 17.1 | 28.9 | 6.5 | 16.4 | 8.0 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 10.2（74） | 15.3（77） | 30.1（98） | 62.6（66） | 28.1（315） |
| 街道车流 | 8.0（82） | 13.6（94） | 22.5（91） | 50.9（108） | 24.8（375） |
| 公交地铁 | 8.0（78） | 8.5（78） | 17.4（88） | 27.7（85） | 16.0（329） |
| 音乐电视 | 14.6（96） | 36.4（79） | 68.3（86） | 106.1（69） | 51.8（330） |
| 风声雨声 | 11.0（85） | 15.7（97） | 26.6（63） | 36.8（102） | 22.9（347） |
| 室内底噪 | 11.1（83） | 12.2（73） | 22.1（70） | 38.4（67） | 20.2（293） |
| 人群嘈杂 | 12.7（87） | 24.0（88） | 37.8（90） | 72.2（98） | 38.5（363） |
| 全部 | 10.9 | 18.1 | 32.0 | 54.3 | 28.9 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy | close | muffled | room |
|---|---|---|---|---|---|---|
| real | — | — | — | — | — | — |
| synth | 100.0%（1 句判错） | 100.0%（1 句判错） | 99.6%（10 句判错） | 99.9%（2 句判错） | 98.9%（26 句判错） | 99.8%（4 句判错） |

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| synth:daily | clean | 578 | — | —（以原文译文为参考） | — | — / 66.9 | — / — | 780ms |
| synth:daily | phone | 578 | — | —（以原文译文为参考） | — | — / 60.3 | — / — | 738ms |
| synth:daily | noisy | 578 | — | —（以原文译文为参考） | — | — / 51.3 | — / — | 759ms |
| synth:daily | close | 578 | — | —（以原文译文为参考） | — | — / 69.4 | — / — | 724ms |
| synth:daily | muffled | 578 | — | —（以原文译文为参考） | — | — / 55.1 | — / — | 724ms |
| synth:daily | room | 578 | — | —（以原文译文为参考） | — | — / 65.7 | — / — | 736ms |
| synth:intimate | clean | 591 | — | —（以原文译文为参考） | — | — / 63.4 | — / — | 939ms |
| synth:intimate | phone | 591 | — | —（以原文译文为参考） | — | — / 55.9 | — / — | 924ms |
| synth:intimate | noisy | 591 | — | —（以原文译文为参考） | — | — / 44.6 | — / — | 894ms |
| synth:intimate | close | 591 | — | —（以原文译文为参考） | — | — / 62.0 | — / — | 910ms |
| synth:intimate | muffled | 591 | — | —（以原文译文为参考） | — | — / 48.5 | — / — | 892ms |
| synth:intimate | room | 591 | — | —（以原文译文为参考） | — | — / 62.2 | — / — | 949ms |
| 全部 | clean | 1169 | — | —（以原文译文为参考） | — | — / 65.1 | — / — | 859ms |
| 全部 | phone | 1169 | — | —（以原文译文为参考） | — | — / 58.0 | — / — | 832ms |
| 全部 | noisy | 1169 | — | —（以原文译文为参考） | — | — / 47.9 | — / — | 826ms |
| 全部 | close | 1169 | — | —（以原文译文为参考） | — | — / 65.7 | — / — | 817ms |
| 全部 | muffled | 1169 | — | —（以原文译文为参考） | — | — / 51.8 | — / — | 808ms |
| 全部 | room | 1169 | — | —（以原文译文为参考） | — | — / 63.9 | — / — | 843ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：0 条；另有 0 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 0/0 | 0/0 | — | 331/1169 | 0/0 | 0/0 |
| en | 外放 | 0/0 | 0/0 | — | 297/1169 | 0/0 | 0/0 |
| en | 嘈杂 | 0/0 | 0/0 | — | 236/1169 | 0/0 | 0/0 |
| en | 贴近小声 | 0/0 | 0/0 | — | 329/1169 | 0/0 | 0/0 |
| en | 被窝闷声 | 0/0 | 0/0 | — | 264/1169 | 0/0 | 0/0 |
| en | 真人话筒房间声 | 0/0 | 0/0 | — | 325/1169 | 0/0 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 1782 条）</summary>

- 误判（phone）en-trnn-massage-006-02@n I'll step out so you can get undressed, lie face down under the sheet and I'll knock before I come in. ｜ 听成 I'll step out so you can get undressed. Lie face down under the sheet, and I'll knock before I come in.
- 误判（clean）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Your comes in my hair, seriously?
- 误判（clean）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That blowjob was unreal.
- 误判（clean）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（phone）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Your calms in my hair. Seriously?
- 误判（phone）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That low job was unreal.
- 误判（phone）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（noisy）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Your calms in my hair. Seriously?
- 误判（noisy）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That blowjob was unreal.
- 误判（noisy）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（close）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Your calms in my hair, seriously?
- 误判（close）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That blowjob was unreal.
- 误判（close）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（muffled）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Here comes in my hair seriously.
- 误判（muffled）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That low job was unreal.
- 误判（muffled）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（room）en-trnp-after-001-02@n Your cum's in my hair, seriously? ｜ 听成 Your calms in my hair seriously.
- 误判（room）en-trnp-after-001-03@n That blowjob was unreal. ｜ 听成 That blowjob was unreal.
- 误判（room）en-trnp-after-001-04@n Same time next week? ｜ 听成 Same time next week.
- 误判（clean）en-trnp-after-002-02@n That thing you did at the end... do that every time. ｜ 听成 That thing you did at the end, do that every time.
- 误判（clean）en-trnp-after-002-03@n We need to change the sheets. ｜ 听成 We need to change the sheet.
- 误判（clean）en-trnp-after-002-04@n Next time I want to try it in the shower. ｜ 听成 Next time I want to try it in the shower.
- 误判（phone）en-trnp-after-002-02@n That thing you did at the end... do that every time. ｜ 听成 That thing you did at the end do that every time.
- 误判（phone）en-trnp-after-002-03@n We need to change the sheets. ｜ 听成 We need to change the sheets.
- 误判（phone）en-trnp-after-002-04@n Next time I want to try it in the shower. ｜ 听成 Next time I want to try it in the shower.
- 误判（noisy）en-trnp-after-002-02@n That thing you did at the end... do that every time. ｜ 听成 That thing you did at the end do that every time.
- 误判（noisy）en-trnp-after-002-03@n We need to change the sheets. ｜ 听成 We need to change the sheets.
- 误判（noisy）en-trnp-after-002-04@n Next time I want to try it in the shower. ｜ 听成 Next time I want to try it in the shower.
- 误判（close）en-trnp-after-002-02@n That thing you did at the end... do that every time. ｜ 听成 That thing you did at the end: do that every time.
- 误判（close）en-trnp-after-002-03@n We need to change the sheets. ｜ 听成 We need to change the sheets.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-trnp-oral-000-04@n | Your turn. | Ah, you're a dirt. | 250% |
| en-trnp-climax-004-02@f | Ahh, I'm— |  | 100% |
| en-trnp-dirty-002-04@n | Give it to me. |  | 100% |
| en-trnp-oral-010-01@f | Eat me out. |  | 100% |
| en-trnp-oral-010-03@n | Go down on me. |  | 100% |
| en-trnp-position-011-02@f | Pick me up and fuck me standing. |  | 100% |
| en-trnp-after-000-04@f | Come cuddle. | Kamikuddle. | 100% |
| en-trnp-dirty-007-02@n | Fuck me. |  | 100% |
| en-trnp-dirty-007-04@f | Call me your dirty slut. |  | 100% |
| en-trnp-foreplay-010-03@n | Get on the bed. |  | 100% |
| en-trnp-meetup-003-03@f | Wanna fuck? | What a fuck? | 100% |
| en-trnp-oral-011-01@f | Don't cum in my mouth. |  | 100% |
| en-trnp-position-002-03@f | Cowgirl. Now. |  | 100% |
| en-trnp-position-005-01@n | Fuck me slow. | Buck Mizlo. | 100% |
| en-trnp-position-007-04@n | Arch more. Yeah, like that. | Archmore Yak. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 0 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 0 | -1.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 0 | +0.0 |
| 英语 | 普通句按成人语境翻 | 3 | 0 | -3.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 331 | +331.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 236 | +236.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 297 | +297.0 ⚠️ 退步 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 5.1 | -4.2 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 28.9 | -9.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 17.1 | -8.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 6.2 | -6.7 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 26.9 | -12.7 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 15.9 | -11.9 ✅ 提升 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.6 | +0.5 |
| 英语 | 语种判断 synth phone | 99.8 | 100.0 | +0.2 |

退步 3 项：en 普通台词被判成人话（纯普通对话+真人单句）clean；en 普通台词被判成人话（纯普通对话+真人单句）noisy；en 普通台词被判成人话（纯普通对话+真人单句）phone
