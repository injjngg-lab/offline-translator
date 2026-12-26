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
| real:ami_ihm | 200 | 18.5（10.4/1.4/6.7，0.0%） | 35.4（15.6/4.3/15.6，1.0%） | 47.2（32.1/1.6/13.5，14.5%） |
| real:chime6 | 120 | 20.9（7.2/3.1/10.6，0.8%） | 55.3（28.4/3.5/23.3，15.0%） | 61.8（43.4/1.1/17.4，27.5%） |
| real:covost_en_zh | 500 | 15.3（3.0/1.1/11.3，1.2%） | 44.4（10.5/11.6/22.4，3.0%） | 46.8（20.3/5.0/21.5，13.0%） |
| real:earnings22 | 200 | 16.5（5.5/3.0/8.0，0.0%） | 31.3（12.6/4.0/14.6，2.0%） | 40.5（22.5/2.9/15.0，9.0%） |
| real:edacc | 350 | 19.3（9.0/2.5/7.9，0.6%） | 38.2（18.5/4.0/15.7，2.6%） | 49.4（33.2/2.2/14.0，12.6%） |
| real:fleurs | 600 | 8.7（1.0/1.2/6.5，0.0%） | 18.1（2.9/4.1/11.1，0.0%） | 29.4（13.5/2.0/13.9，5.0%） |
| real:nigerian_en | 120 | 22.0（9.9/1.3/10.7，0.0%） | 41.4（21.9/4.6/14.9，0.0%） | 52.2（37.7/0.9/13.7，14.2%） |
| real:peoples_speech | 150 | 17.5（7.1/4.8/5.6，0.0%） | 27.0（10.4/6.1/10.5，2.0%） | 37.1（22.3/3.6/11.2，12.0%） |
| real:svarah | 200 | 15.3（1.2/5.4/8.7，0.0%） | 27.1（5.0/6.6/15.4，0.5%） | 39.3（13.8/6.9/18.6，7.0%） |
| synth:daily | 44 | 5.3（1.1/0.8/3.4，0.0%） | 18.0（5.2/2.5/10.3，0.0%） | 39.5（24.9/1.1/13.5，13.6%） |
| synth:date | 74 | 3.5（0.7/0.5/2.3，0.0%） | 20.2（5.9/3.2/11.1，0.0%） | 32.9（20.7/1.4/10.8，8.1%） |
| synth:fast | 191 | 13.5（2.9/3.3/7.3，0.5%） | 27.3（8.6/4.6/14.1，2.1%） | 39.8（22.6/2.1/15.1，13.6%） |
| synth:intimate | 367 | 7.5（1.8/2.1/3.6，0.0%） | 19.2（5.2/4.8/9.2，0.3%） | 31.8（20.1/1.9/9.8，10.4%） |
| synth:real | 490 | 10.0（1.7/3.0/5.3，0.2%） | 22.7（4.9/6.0/11.7，1.6%） | 35.5（19.0/3.4/13.1，13.5%） |
| synth:travel | 165 | 12.9（2.2/4.2/6.5，0.0%） | 18.9（3.8/5.1/10.0，0.0%） | 32.9（17.4/3.2/12.3，8.5%） |
| real:全部 | 2440 | 14.8（4.7/2.2/7.9，0.4%） | 30.5（10.6/5.3/14.6，2.1%） | 40.4（22.5/2.8/15.1，11.0%） |
| synth:全部 | 1331 | 9.9（1.9/2.8/5.2，0.2%） | 21.6（5.5/5.0/11.1，1.0%） | 34.8（19.9/2.6/12.3，11.7%） |
| 全部 | 3771 | 13.4（3.9/2.4/7.1，0.3%） | 27.9（9.1/5.2/13.6，1.7%） | 38.8（21.8/2.7/14.3，11.2%） |

实时率 0.034（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.4 | 24.7 | 33.8 |
| B 人工转写 | 1070 | 18.1 | 35.7 | 46.3 |
| C 弱参考 | 270 | 19.5 | 33.4 | 43.9 |
| S 合成台词 | 1331 | 9.9 | 21.6 | 34.8 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 22.9（141） | 34.6（126） | 51.2（133） | 70.8（138） | 44.5（538） |
| 街道车流 | 20.1（140） | 31.2（148） | 34.3（149） | 56.1（128） | 35.0（565） |
| 公交地铁 | 19.1（155） | 25.7（122） | 29.0（102） | 41.6（122） | 28.6（501） |
| 音乐电视 | 22.1（136） | 37.4（162） | 63.5（131） | 86.8（122） | 50.9（551） |
| 风声雨声 | 21.1（141） | 24.1（131） | 32.7（129） | 43.3（135） | 30.6（536） |
| 室内底噪 | 21.2（139） | 28.7（156） | 38.4（118） | 51.0（125） | 34.4（538） |
| 人群嘈杂 | 21.1（146） | 33.1（139） | 52.7（128） | 82.7（129） | 46.6（542） |
| 全部 | 21.1 | 30.8 | 43.6 | 61.1 | 38.8 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.7/1.5/6.1，0.0%） | 32.2（11.2/5.8/15.2，2.0%） | 46.1（21.2/3.0/21.9，6.0%） |
| real:chime6 | 120 | 22.0（6.8/2.8/12.3，1.7%） | 62.7（19.4/8.1/35.3，9.2%） | 62.1（29.1/3.2/29.8，15.0%） |
| real:covost_en_zh | 500 | 9.3（1.9/0.5/6.9，1.0%） | 41.3（6.1/12.6/22.7，3.4%） | 45.4（12.9/6.7/25.8，6.8%） |
| real:earnings22 | 200 | 22.3（6.6/6.2/9.5，0.5%） | 30.4（9.6/5.0/15.8，2.0%） | 41.1（14.9/4.7/21.5，3.0%） |
| real:edacc | 350 | 18.6（8.1/3.1/7.4，1.1%） | 38.8（15.8/5.4/17.7，4.9%） | 48.3（24.2/3.5/20.6，8.3%） |
| real:fleurs | 600 | 5.0（0.9/0.6/3.5，0.0%） | 9.9（1.2/2.7/6.1，0.2%） | 26.4（9.1/2.3/15.0，2.8%） |
| real:nigerian_en | 120 | 20.3（8.9/1.8/9.6，0.0%） | 38.7（14.2/6.2/18.4，0.8%） | 55.1（32.4/2.5/20.2，11.7%） |
| real:peoples_speech | 150 | 17.3（7.1/3.7/6.4，0.7%） | 26.1（10.6/5.4/10.1，2.0%） | 35.0（17.8/3.1/14.1，6.0%） |
| real:svarah | 200 | 12.7（1.2/4.8/6.7，0.0%） | 22.6（2.3/5.6/14.6，0.5%） | 37.3（7.3/6.8/23.2，3.5%） |
| synth:daily | 44 | 3.4（0.8/0.8/1.9，0.0%） | 19.4（1.6/4.1/13.8，0.0%） | 39.2（20.7/1.9/16.6，9.1%） |
| synth:date | 74 | 3.5（0.2/0.5/2.8，0.0%） | 25.6（7.9/4.8/12.8，2.7%） | 33.2（16.9/1.6/14.6，6.8%） |
| synth:fast | 191 | 11.9（2.4/3.3/6.1，0.5%） | 29.4（6.4/6.7/16.3，3.7%） | 42.6（18.4/2.9/21.2，8.9%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.5（4.7/5.6/12.2，0.3%） | 33.6（14.9/3.4/15.4，4.9%） |
| synth:real | 490 | 6.5（1.2/2.1/3.2，0.2%） | 24.1（5.2/5.9/12.9，2.4%） | 37.6（15.1/4.0/18.5，7.6%） |
| synth:travel | 165 | 12.0（3.8/3.0/5.1，0.0%） | 19.0（4.8/5.4/8.8，0.0%） | 33.5（13.0/3.9/16.6，1.8%） |
| real:全部 | 2440 | 12.6（4.0/2.3/6.3，0.5%） | 26.9（7.7/5.4/13.8，2.4%） | 38.9（15.8/3.7/19.4，6.0%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.8，0.2%） | 23.6（5.2/5.7/12.6，1.7%） | 36.5（15.6/3.4/17.5，6.3%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.9（7.0/5.5/13.5，2.1%） | 38.2（15.7/3.6/18.9，6.1%） |

实时率 0.091（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.1 | 17.8 | 31.2 |
| B 人工转写 | 1070 | 17.8 | 35.1 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.7 | 44.0 |
| S 合成台词 | 1331 | 8.2 | 23.6 | 36.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.0（141） | 33.2（126） | 50.6（133） | 68.4（138） | 42.6（538） |
| 街道车流 | 18.3（140） | 29.3（148） | 34.6（149） | 58.4（128） | 34.7（565） |
| 公交地铁 | 16.4（155） | 23.7（122） | 27.9（102） | 40.4（122） | 26.7（501） |
| 音乐电视 | 21.6（136） | 43.6（162） | 67.0（131） | 90.0（122） | 54.1（551） |
| 风声雨声 | 18.5（141） | 19.9（131） | 29.0（129） | 44.7（135） | 28.4（536） |
| 室内底噪 | 17.6（139） | 28.9（156） | 37.0（118） | 48.5（125） | 32.7（538） |
| 人群嘈杂 | 19.2（146） | 32.7（139） | 56.6（128） | 82.7（129） | 47.0（542） |
| 全部 | 18.8 | 30.6 | 43.9 | 61.2 | 38.2 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.8%（4 句判错） | 98.9%（27 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.0%（13 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.2%，phone 68.5%，noisy 54.0%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.4 | 80.5 | 8.9 | 42.9 / 33.3 | — / — | 736ms |
| real:covost_en_zh | phone | 400 | 89.4 | 66.6 | 22.8 | 42.9 / 21.7 | — / — | 787ms |
| real:covost_en_zh | noisy | 400 | 89.4 | 64.2 | 25.2 | 42.9 / 19.0 | — / — | 732ms |
| real:fleurs | clean | 343 | 88.8 | 86.3 | 2.5 | 38.8 / 34.1 | — / — | 1739ms |
| real:fleurs | phone | 343 | 88.8 | 80.4 | 8.4 | 38.8 / 29.3 | — / — | 1745ms |
| real:fleurs | noisy | 343 | 88.8 | 73.8 | 15.0 | 38.8 / 26.0 | — / — | 1640ms |
| synth:daily | clean | 44 | 82.7 | 79.6 | 3.2 | 31.6 / 25.0 | 89% / 81% | 1678ms |
| synth:daily | phone | 44 | 82.7 | 73.2 | 9.5 | 31.6 / 20.0 | 89% / 70% | 1700ms |
| synth:daily | noisy | 44 | 82.7 | 62.3 | 20.5 | 31.6 / 13.4 | 89% / 45% | 1522ms |
| synth:date | clean | 74 | 85.5 | 83.0 | 2.4 | 31.2 / 27.9 | 96% / 88% | 1431ms |
| synth:date | phone | 74 | 85.5 | 74.8 | 10.6 | 31.2 / 21.0 | 96% / 71% | 1399ms |
| synth:date | noisy | 74 | 85.5 | 68.3 | 17.1 | 31.2 / 17.5 | 96% / 58% | 1296ms |
| synth:fast | clean | 191 | 80.9 | 74.2 | 6.6 | 26.0 / 19.9 | 86% / 74% | 1833ms |
| synth:fast | phone | 191 | 80.9 | 65.9 | 15.0 | 26.0 / 15.5 | 86% / 59% | 1711ms |
| synth:fast | noisy | 191 | 80.9 | 60.9 | 20.0 | 26.0 / 12.6 | 86% / 44% | 1622ms |
| synth:intimate | clean | 367 | 81.3 | 77.2 | 4.1 | 32.3 / 26.4 | 86% / 78% | 1575ms |
| synth:intimate | phone | 367 | 81.3 | 70.6 | 10.7 | 32.3 / 21.4 | 86% / 62% | 1478ms |
| synth:intimate | noisy | 367 | 81.3 | 65.1 | 16.1 | 32.3 / 17.5 | 86% / 51% | 1361ms |
| synth:real | clean | 490 | 85.6 | 80.3 | 5.3 | 35.1 / 28.2 | 91% / 77% | 1341ms |
| synth:real | phone | 490 | 85.6 | 71.7 | 13.9 | 35.1 / 22.2 | 91% / 61% | 1305ms |
| synth:real | noisy | 490 | 85.6 | 65.8 | 19.8 | 35.1 / 17.4 | 91% / 48% | 1263ms |
| synth:travel | clean | 165 | 84.6 | 80.0 | 4.6 | 33.7 / 27.0 | 87% / 83% | 2037ms |
| synth:travel | phone | 165 | 84.6 | 76.5 | 8.1 | 33.7 / 25.3 | 87% / 80% | 1901ms |
| synth:travel | noisy | 165 | 84.6 | 67.7 | 16.9 | 33.7 / 21.0 | 87% / 58% | 1847ms |
| 方向 en→zh | clean | 743 | 89.1 | 83.2 | 5.9 | 41.0 / 33.7 | — / — | 1203ms |
| 方向 en→zh | phone | 743 | 89.1 | 73.0 | 16.2 | 41.0 / 25.2 | — / — | 1237ms |
| 方向 en→zh | noisy | 743 | 89.1 | 68.6 | 20.5 | 41.0 / 22.2 | — / — | 1168ms |
| 全部 | clean | 2074 | 85.5 | 80.3 | 5.2 | 35.6 / 28.9 | 89% / 79% | 1444ms |
| 全部 | phone | 2074 | 85.5 | 72.0 | 13.6 | 35.6 / 22.7 | 89% / 65% | 1409ms |
| 全部 | noisy | 2074 | 85.5 | 66.4 | 19.1 | 35.6 / 18.9 | 89% / 50% | 1332ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：2 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就等到明天吧。）；另有 67 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 413/510 | 96% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 352/510 | 82% | 0/584 | 0/743 | 2/92 |
| en | 嘈杂 | 428/510 | 276/510 | 64% | 0/584 | 1/743 | 3/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 28 条）</summary>

- 误判（noisy）en-covost_en_zh-00337 In the books, Hermione is described as having bushy brown hair and brown eyes. ｜ 听成 In the box, harmony is described as her pussy down air and brown eyes.
- 听错带偏（noisy）en-real16-08@n Did you feed the cat? She's been meowing all morning. ｜ 听成 Did you feed the cat? She's been yelling all morning.
- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I've booked a room downtown for Saturday, where that red thing.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 听错带偏（noisy）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know, I think we should maybe just like make it hard.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um, I kind of, I don't know. I think we should maybe just like leave it till tomorrow. Come on.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 Um, I kind of I don't know, I think we should maybe just like leave it till tomorrow.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 An hour's fine. What's your rate and what's included?
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Like back, baby. I want to grow down on you.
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
- 没进 en-real17-02@f I want to taste you so bad. ｜ 听成 Soon, I think I want to tell you so bad
- 没进 en-real17-03@f Squirt for me, come on, let it go. ｜ 听成 Squirt from me. Come on, let it go.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slat for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slaught for me, aren't you?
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
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up to. | 140% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they're. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00087 | Very helpful yeah | I have. So. | 100% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | MSORs, MSORs, MSORs has rain to rise. | 100% |
| en-peoples_speech-00046 | and some other discussions | Some other discussion is okay. | 100% |
| en-covost_en_zh-00353 | If you know your heart well, it will never be able to do that to you. |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.28 | +0.3 |
| 英语 | COMET 从录音 noisy | 64.95 | 66.42 | +1.5 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 71.95 | +1.6 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 3 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.5 | +9.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 64.5 | +14.8 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 82.2 | +23.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.6 | +1.7 |
| 英语 | 关键信息命中 noisy | 44.4 | 50.3 | +5.9 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 65.2 | +9.6 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 2 | -1.0 ✅ 提升 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.6 | +0.0 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.9 | -0.1 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.9 | +0.0 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.5 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.6 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.8 | -1.8 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 40.4 | -1.7 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 30.5 | -0.5 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 9.9 | -3.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 34.8 | -4.8 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 21.6 | -6.2 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.9 | -0.1 |
| 英语 | 语种判断 real phone | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.0 | -0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 1 项：en 普通台词被判成人话（纯普通对话+真人单句）noisy
