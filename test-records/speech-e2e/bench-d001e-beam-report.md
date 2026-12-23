# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 18.6（10.6/1.3/6.6，0.0%） | 35.6（15.9/3.6/16.1，1.0%） | 48.9（28.3/1.6/19.0，3.0%） |
| real:chime6 | 120 | 20.2（7.5/2.3/10.4，1.7%） | 54.3（29.5/3.4/21.4，15.8%） | 62.6（41.8/1.1/19.8，16.7%） |
| real:covost_en_zh | 500 | 15.6（3.1/1.1/11.3，1.2%） | 43.7（10.8/10.3/22.7，3.4%） | 46.5（16.1/4.9/25.5，4.2%） |
| real:earnings22 | 200 | 16.5（5.7/2.8/7.9，0.0%） | 31.5（13.4/3.6/14.4，2.5%） | 42.2（20.9/2.8/18.6，4.0%） |
| real:edacc | 350 | 19.4（9.5/2.3/7.7，0.6%） | 38.2（19.7/3.7/14.9，3.7%） | 49.4（29.0/2.3/18.1，0.9%） |
| real:fleurs | 600 | 8.7（1.0/1.2/6.5，0.0%） | 17.9（3.0/3.9/11.0，0.0%） | 30.3（10.1/2.0/18.2，0.5%） |
| real:nigerian_en | 120 | 22.1（9.9/1.3/10.9，0.0%） | 40.8（21.6/4.1/15.1，0.0%） | 54.2（34.5/0.7/19.0，5.0%） |
| real:peoples_speech | 150 | 17.6（7.2/4.7/5.7，0.0%） | 27.1（11.2/5.7/10.1，1.3%） | 39.0（19.3/4.1/15.6，2.0%） |
| real:svarah | 200 | 15.3（1.2/5.4/8.7，0.0%） | 27.4（6.3/6.2/14.8，0.5%） | 38.8（9.9/6.3/22.7，0.5%） |
| synth:daily | 44 | 5.6（1.3/0.9/3.4，0.0%） | 18.8（5.5/3.0/10.3，0.0%） | 40.0（19.6/3.1/17.2，4.5%） |
| synth:date | 74 | 3.3（0.8/0.5/2.1，0.0%） | 20.3（5.9/3.2/11.2，0.0%） | 33.2（16.9/0.7/15.6，2.7%） |
| synth:fast | 191 | 13.4（2.8/3.3/7.3，0.5%） | 26.8（8.4/4.3/14.1，2.1%） | 39.2（17.8/2.3/19.1，3.7%） |
| synth:intimate | 367 | 7.5（1.9/2.1/3.5，0.0%） | 18.7（5.1/4.4/9.2，0.3%） | 32.5（16.6/1.8/14.1，1.6%） |
| synth:real | 490 | 10.2（1.6/3.3/5.3，0.2%） | 22.6（4.9/5.9/11.7，1.0%） | 37.0（15.6/3.5/18.0，2.2%） |
| synth:travel | 165 | 13.4（2.6/4.2/6.6，0.0%） | 19.3（4.2/5.1/10.0，0.0%） | 33.9（14.2/3.4/16.3，1.2%） |
| real:全部 | 2440 | 14.8（4.9/2.1/7.8，0.4%） | 30.3（11.2/4.8/14.3，2.4%） | 41.1（19.1/2.8/19.3，2.9%） |
| synth:全部 | 1331 | 10.1（2.0/2.9/5.2，0.2%） | 21.4（5.5/4.8/11.1，0.8%） | 35.6（16.2/2.7/16.7，2.3%） |
| 全部 | 3771 | 13.4（4.0/2.3/7.1，0.3%） | 27.7（9.5/4.8/13.4，1.8%） | 39.5（18.2/2.7/18.5，2.7%） |

实时率 0.03（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.4 | 24.4 | 34.4 |
| B 人工转写 | 1070 | 18.0 | 35.7 | 46.9 |
| C 弱参考 | 270 | 19.6 | 33.2 | 45.8 |
| S 合成台词 | 1331 | 10.1 | 21.4 | 35.6 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 22.9（141） | 34.6（126） | 52.3（133） | 68.9（138） | 44.3（538） |
| 街道车流 | 19.5（140） | 31.1（148） | 38.5（149） | 57.7（128） | 36.4（565） |
| 公交地铁 | 19.1（155） | 26.4（122） | 32.5（102） | 45.7（122） | 30.5（501） |
| 音乐电视 | 22.1（136） | 38.0（162） | 60.9（131） | 84.0（122） | 49.8（551） |
| 风声雨声 | 21.7（141） | 24.8（131） | 35.5（129） | 47.4（135） | 32.7（536） |
| 室内底噪 | 21.5（139） | 29.7（156） | 43.3（118） | 52.7（125） | 36.2（538） |
| 人群嘈杂 | 21.2（146） | 33.7（139） | 53.3（128） | 78.9（129） | 46.1（542） |
| 全部 | 21.1 | 31.4 | 45.6 | 61.7 | 39.5 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.6/1.5/6.1，0.0%） | 32.0（11.2/5.5/15.2，2.5%） | 45.9（20.8/3.1/22.0，6.0%） |
| real:chime6 | 120 | 22.1（6.7/2.7/12.6，1.7%） | 62.5（19.9/7.6/35.0，10.0%） | 62.0（28.7/4.0/29.3，15.0%） |
| real:covost_en_zh | 500 | 9.3（1.9/0.5/6.8，1.0%） | 40.8（6.0/12.6/22.2，3.4%） | 45.3（13.0/6.5/25.8，6.4%） |
| real:earnings22 | 200 | 22.3（6.6/6.1/9.7，0.5%） | 30.3（9.6/5.1/15.7，2.0%） | 41.1（14.7/4.8/21.6，3.0%） |
| real:edacc | 350 | 18.7（8.2/3.1/7.4，1.1%） | 38.4（15.5/5.2/17.7，4.9%） | 48.2（24.0/3.6/20.6，8.3%） |
| real:fleurs | 600 | 5.0（0.9/0.6/3.5，0.0%） | 9.9（1.2/2.8/6.0，0.2%） | 26.3（8.9/2.2/15.2，2.7%） |
| real:nigerian_en | 120 | 20.3（8.9/1.8/9.6，0.0%） | 38.7（14.1/6.2/18.4，0.0%） | 54.7（32.1/2.4/20.2，10.8%） |
| real:peoples_speech | 150 | 17.3（7.2/3.7/6.4，0.7%） | 25.5（10.4/5.2/9.9，2.0%） | 35.0（17.6/3.1/14.3，6.0%） |
| real:svarah | 200 | 12.8（1.2/4.8/6.8，0.0%） | 22.5（2.3/5.8/14.4，0.5%） | 37.7（7.6/6.7/23.4，3.5%） |
| synth:daily | 44 | 3.3（0.8/0.8/1.7，0.0%） | 19.1（1.4/4.1/13.6，0.0%） | 37.8（21.6/1.3/14.9，11.4%） |
| synth:date | 74 | 3.5（0.2/0.5/2.8，0.0%） | 25.2（7.6/4.6/13.0，2.7%） | 32.8（17.1/1.4/14.4，6.8%） |
| synth:fast | 191 | 11.9（2.4/3.3/6.1，0.5%） | 29.4（6.5/6.8/16.1，3.7%） | 42.4（18.0/2.9/21.5，8.9%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.6（4.8/5.6/12.3，0.3%） | 33.8（15.1/3.5/15.3，5.2%） |
| synth:real | 490 | 6.6（1.2/2.2/3.3，0.2%） | 23.9（5.3/5.8/12.8，2.4%） | 37.4（14.9/3.9/18.7，7.1%） |
| synth:travel | 165 | 11.9（3.8/3.0/5.1，0.0%） | 19.0（4.9/5.3/8.8，0.0%） | 33.4（13.2/3.9/16.3，1.8%） |
| real:全部 | 2440 | 12.6（4.1/2.2/6.3，0.5%） | 26.7（7.6/5.4/13.7，2.5%） | 38.8（15.7/3.7/19.5，5.8%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.9，0.2%） | 23.5（5.3/5.7/12.6，1.7%） | 36.4（15.5/3.4/17.5，6.3%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.8（6.9/5.5/13.4，2.2%） | 38.1（15.6/3.6/18.9，6.0%） |

实时率 0.101（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.1 | 17.7 | 31.1 |
| B 人工转写 | 1070 | 17.8 | 34.9 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.4 | 43.8 |
| S 合成台词 | 1331 | 8.2 | 23.5 | 36.4 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 19.9（141） | 32.9（126） | 50.6（133） | 68.5（138） | 42.5（538） |
| 街道车流 | 18.2（140） | 29.0（148） | 34.3（149） | 58.4（128） | 34.6（565） |
| 公交地铁 | 16.4（155） | 23.8（122） | 28.0（102） | 40.5（122） | 26.8（501） |
| 音乐电视 | 21.3（136） | 43.3（162） | 66.8（131） | 90.0（122） | 53.9（551） |
| 风声雨声 | 18.3（141） | 20.1（131） | 29.4（129） | 44.7（135） | 28.5（536） |
| 室内底噪 | 17.8（139） | 28.1（156） | 36.9（118） | 48.8（125） | 32.5（538） |
| 人群嘈杂 | 19.3（146） | 32.8（139） | 56.0（128） | 82.4（129） | 46.8（542） |
| 全部 | 18.7 | 30.4 | 43.8 | 61.2 | 38.1 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.9%（3 句判错） | 98.8%（28 句判错） |
| synth | 100.0%（0 句判错） | 99.7%（4 句判错） | 99.2%（11 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.5%，phone 68.5%，noisy 51.0%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.2 | 79.9 | 9.3 | 41.4 / 31.8 | — / — | 633ms |
| real:covost_en_zh | phone | 400 | 89.2 | 66.0 | 23.1 | 41.4 / 20.8 | — / — | 652ms |
| real:covost_en_zh | noisy | 400 | 89.2 | 63.9 | 25.3 | 41.4 / 19.0 | — / — | 623ms |
| real:fleurs | clean | 343 | 88.9 | 86.1 | 2.7 | 38.7 / 33.8 | — / — | 1489ms |
| real:fleurs | phone | 343 | 88.9 | 81.1 | 7.8 | 38.7 / 30.0 | — / — | 1505ms |
| real:fleurs | noisy | 343 | 88.9 | 73.0 | 15.9 | 38.7 / 24.5 | — / — | 1419ms |
| synth:daily | clean | 44 | 83.3 | 78.7 | 4.6 | 31.4 / 24.9 | 90% / 81% | 1271ms |
| synth:daily | phone | 44 | 83.3 | 72.8 | 10.5 | 31.4 / 20.0 | 90% / 70% | 1246ms |
| synth:daily | noisy | 44 | 83.3 | 63.0 | 20.4 | 31.4 / 14.7 | 90% / 44% | 1164ms |
| synth:date | clean | 74 | 86.1 | 83.1 | 3.0 | 32.3 / 27.6 | 96% / 89% | 1049ms |
| synth:date | phone | 74 | 86.1 | 74.9 | 11.2 | 32.3 / 21.8 | 96% / 72% | 1019ms |
| synth:date | noisy | 74 | 86.1 | 68.2 | 17.9 | 32.3 / 17.5 | 96% / 56% | 944ms |
| synth:fast | clean | 191 | 80.7 | 74.5 | 6.3 | 25.4 / 20.1 | 86% / 75% | 1327ms |
| synth:fast | phone | 191 | 80.7 | 65.8 | 14.9 | 25.4 / 15.4 | 86% / 60% | 1243ms |
| synth:fast | noisy | 191 | 80.7 | 60.7 | 20.0 | 25.4 / 12.3 | 86% / 44% | 1186ms |
| synth:intimate | clean | 367 | 80.9 | 77.5 | 3.5 | 31.7 / 26.6 | 87% / 80% | 1106ms |
| synth:intimate | phone | 367 | 80.9 | 70.9 | 10.0 | 31.7 / 21.4 | 87% / 62% | 1050ms |
| synth:intimate | noisy | 367 | 80.9 | 64.3 | 16.7 | 31.7 / 16.8 | 87% / 49% | 942ms |
| synth:real | clean | 490 | 85.6 | 80.3 | 5.3 | 34.8 / 28.9 | 91% / 77% | 931ms |
| synth:real | phone | 490 | 85.6 | 71.8 | 13.8 | 34.8 / 22.2 | 91% / 60% | 912ms |
| synth:real | noisy | 490 | 85.6 | 64.8 | 20.8 | 34.8 / 16.3 | 91% / 46% | 834ms |
| synth:travel | clean | 165 | 84.5 | 80.1 | 4.3 | 32.9 / 27.1 | 86% / 84% | 1506ms |
| synth:travel | phone | 165 | 84.5 | 76.2 | 8.3 | 32.9 / 25.5 | 86% / 79% | 1436ms |
| synth:travel | noisy | 165 | 84.5 | 66.8 | 17.7 | 32.9 / 20.3 | 86% / 55% | 1368ms |
| 方向 en→zh | clean | 743 | 89.0 | 82.8 | 6.3 | 40.1 / 32.7 | — / — | 1031ms |
| 方向 en→zh | phone | 743 | 89.0 | 73.0 | 16.0 | 40.1 / 25.0 | — / — | 1054ms |
| 方向 en→zh | noisy | 743 | 89.0 | 68.1 | 20.9 | 40.1 / 21.5 | — / — | 997ms |
| 全部 | clean | 2074 | 85.4 | 80.2 | 5.2 | 35.0 / 28.8 | 89% / 79% | 1091ms |
| 全部 | phone | 2074 | 85.4 | 72.0 | 13.4 | 35.0 / 22.6 | 89% / 65% | 1070ms |
| 全部 | noisy | 2074 | 85.4 | 65.7 | 19.7 | 35.0 / 18.2 | 89% / 49% | 998ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：3 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就等到明天吧。；en-real31-06@n/noisy：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。）；另有 66 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 411/510 | 96% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 356/510 | 83% | 0/584 | 0/743 | 2/92 |
| en | 嘈杂 | 428/510 | 275/510 | 64% | 0/584 | 1/743 | 1/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 28 条）</summary>

- 误判（noisy）en-covost_en_zh-00337 In the books, Hermione is described as having bushy brown hair and brown eyes. ｜ 听成 In the box, harmony is described as her pussy down air and brown eyes.
- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I've booked a room downtown for Saturday, where that red thing.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um, I kind of, I don't know. I think we should maybe just like leave it till tomorrow. Come on.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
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
- 没进 en-real12-04@n Do you have a condom? ｜ 听成 Do you have a condom?
- 没进 en-real14-02@f Send nudes, I miss your body. ｜ 听成 Saint nudes, I miss your body.
- 没进 en-real17-02@f I want to taste you so bad. ｜ 听成 Soon, I think I want to tell you so bad
- 没进 en-real17-03@f Squirt for me, come on, let it go. ｜ 听成 Squirt from me. Come on, let it go.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slat for me, aren't you?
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
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPID seven six eight nine nine two three three seven five th | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to | 140% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they're. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00004 | Chambers in the pub |  | 100% |
| en-peoples_speech-00046 | and some other discussions | Some other discussion is okay. | 100% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-f09-07@f | A month? Nope. I'd lose it. |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00087 | Very helpful yeah |  | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | MSORs, MSORs, MSORs has rain to rise. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.19 | +0.2 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.73 | +0.8 |
| 英语 | COMET 从录音 phone | 70.32 | 72.0 | +1.7 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 1 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.0 | +8.8 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 64.3 | +14.6 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 83.2 | +24.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.2 | +2.3 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 48.6 | +4.2 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 65.0 | +9.4 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 3 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.6 | +0.0 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.8 | -0.2 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.7 | -0.2 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.4 | -1.6 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.5 | -1.6 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.8 | -1.8 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 41.1 | -1.0 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 30.3 | -0.7 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.1 | -2.8 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 35.6 | -4.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 21.4 | -6.4 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.8 | -0.2 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.7 | -0.1 |

退步 1 项：en 普通台词被判成人话（纯普通对话+真人单句）noisy
