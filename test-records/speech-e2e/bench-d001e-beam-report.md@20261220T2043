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
| real:ami_ihm | 200 | 18.6（10.8/1.2/6.7，0.0%） | 35.3（17.4/3.4/14.6，3.0%） | 49.0（29.0/1.5/18.5，3.5%） |
| real:chime6 | 120 | 20.5（8.1/2.2/10.2，1.7%） | 55.2（31.1/2.8/21.3，17.5%） | 63.1（43.0/0.8/19.3，17.5%） |
| real:covost_en_zh | 500 | 15.5（3.1/1.1/11.3，1.2%） | 43.7（12.2/9.8/21.7，3.6%） | 46.5（16.3/4.8/25.3，4.0%） |
| real:earnings22 | 200 | 16.6（5.8/2.8/8.0，0.0%） | 31.6（14.4/3.3/13.9，2.5%） | 41.9（21.1/2.6/18.2，4.5%） |
| real:edacc | 350 | 19.5（9.8/2.2/7.5，1.1%） | 38.6（20.7/3.5/14.4，4.9%） | 49.5（29.6/2.2/17.7，1.4%） |
| real:fleurs | 600 | 8.7（1.0/1.2/6.5，0.0%） | 17.6（3.2/3.6/10.8，0.0%） | 30.2（10.3/1.9/18.1，0.5%） |
| real:nigerian_en | 120 | 22.3（10.2/1.2/10.8，0.0%） | 41.6（23.5/4.0/14.1，0.0%） | 54.7（35.5/0.7/18.5，5.0%） |
| real:peoples_speech | 150 | 17.6（7.5/4.3/5.7，0.0%） | 26.8（11.8/5.1/9.8，2.0%） | 38.9（19.5/3.9/15.4，2.0%） |
| real:svarah | 200 | 15.4（1.2/5.4/8.7，0.0%） | 27.6（6.4/6.3/14.8，0.5%） | 38.8（9.9/6.0/22.8，0.5%） |
| synth:daily | 44 | 5.5（1.3/0.8/3.4，0.0%） | 18.7（5.8/2.7/10.2，0.0%） | 38.9（21.0/1.4/16.5，4.5%） |
| synth:date | 74 | 3.5（0.8/0.5/2.2，0.0%） | 19.6（6.0/2.5/11.1，0.0%） | 33.2（17.2/0.7/15.3，2.7%） |
| synth:fast | 191 | 13.3（2.9/3.1/7.3，0.5%） | 26.9（8.8/4.1/14.0，2.1%） | 39.4（18.1/2.2/19.1，3.7%） |
| synth:intimate | 367 | 7.4（1.9/2.0/3.5，0.0%） | 18.9（5.8/4.1/9.0，0.3%） | 32.4（16.7/1.7/13.9，1.6%） |
| synth:real | 490 | 10.3（1.7/3.2/5.4，0.2%） | 22.3（5.3/5.3/11.7，1.6%） | 37.0（16.0/3.4/17.6，2.4%） |
| synth:travel | 165 | 13.4（2.6/4.1/6.7，0.0%） | 19.0（4.4/4.6/10.0，0.0%） | 34.0（14.3/3.3/16.3，1.2%） |
| real:全部 | 2440 | 14.8（5.0/2.0/7.8，0.5%） | 30.3（11.9/4.5/13.9，2.9%） | 41.1（19.4/2.6/19.0，3.1%） |
| synth:全部 | 1331 | 10.0（2.1/2.8/5.2，0.2%） | 21.3（5.9/4.4/11.0，1.0%） | 35.5（16.5/2.5/16.5，2.3%） |
| 全部 | 3771 | 13.5（4.1/2.3/7.0，0.4%） | 27.7（10.2/4.5/13.0，2.2%） | 39.5（18.6/2.6/18.3，2.8%） |

实时率 0.025（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.4 | 24.2 | 34.3 |
| B 人工转写 | 1070 | 18.1 | 36.0 | 46.9 |
| C 弱参考 | 270 | 19.7 | 33.4 | 45.9 |
| S 合成台词 | 1331 | 10.0 | 21.3 | 35.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 23.1（141） | 34.6（126） | 52.2（133） | 68.8（138） | 44.3（538） |
| 街道车流 | 20.0（140） | 30.9（148） | 38.8（149） | 57.6（128） | 36.6（565） |
| 公交地铁 | 19.4（155） | 26.4（122） | 32.4（102） | 45.8（122） | 30.6（501） |
| 音乐电视 | 22.2（136） | 37.8（162） | 61.1（131） | 84.0（122） | 49.8（551） |
| 风声雨声 | 21.6（141） | 24.4（131） | 35.4（129） | 47.4（135） | 32.5（536） |
| 室内底噪 | 21.5（139） | 29.5（156） | 43.0（118） | 52.8（125） | 36.1（538） |
| 人群嘈杂 | 20.8（146） | 33.8（139） | 53.3（128） | 78.9（129） | 46.0（542） |
| 全部 | 21.2 | 31.2 | 45.6 | 61.7 | 39.5 |

### 识别（高质量档：sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:ami_ihm | 200 | 11.2（3.7/1.5/6.0，0.0%） | 32.1（11.0/5.8/15.3，1.5%） | 46.0（21.3/3.1/21.6，6.0%） |
| real:chime6 | 120 | 22.1（6.7/2.7/12.7，1.7%） | 62.4（19.2/7.9/35.3，9.2%） | 62.4（28.6/3.8/30.0，15.0%） |
| real:covost_en_zh | 500 | 9.2（1.9/0.5/6.8，1.0%） | 41.2（6.1/12.8/22.4，3.4%） | 45.4（12.9/6.6/25.9，6.4%） |
| real:earnings22 | 200 | 22.4（6.7/6.1/9.7，0.5%） | 30.3（9.6/5.0/15.6，2.0%） | 41.0（14.9/4.7/21.4，3.0%） |
| real:edacc | 350 | 18.6（8.1/3.0/7.4，1.1%） | 38.7（15.7/5.3/17.7，4.9%） | 48.3（23.8/3.7/20.8，8.0%） |
| real:fleurs | 600 | 5.0（0.8/0.6/3.5，0.0%） | 10.0（1.2/2.8/6.0，0.2%） | 26.4（9.0/2.3/15.1，2.8%） |
| real:nigerian_en | 120 | 20.1（8.7/1.8/9.6，0.0%） | 38.7（13.7/6.1/18.9，0.0%） | 55.0（32.1/2.5/20.4，10.8%） |
| real:peoples_speech | 150 | 17.4（7.3/3.7/6.3，0.7%） | 25.5（10.4/5.2/9.9，2.0%） | 35.3（17.5/3.2/14.5，6.0%） |
| real:svarah | 200 | 12.9（1.2/4.8/6.8，0.0%） | 22.6（2.3/5.8/14.5，0.5%） | 37.7（7.5/6.7/23.4，3.5%） |
| synth:daily | 44 | 3.3（0.8/0.8/1.7，0.0%） | 19.4（1.6/4.1/13.8，0.0%） | 39.2（20.5/1.9/16.8，9.1%） |
| synth:date | 74 | 3.5（0.2/0.5/2.8，0.0%） | 24.8（7.6/4.5/12.7，2.7%） | 33.1（16.9/1.4/14.7，6.8%） |
| synth:fast | 191 | 11.9（2.4/3.3/6.1，0.5%） | 29.3（6.3/6.8/16.3，3.7%） | 42.5（18.5/2.9/21.0，9.4%） |
| synth:intimate | 367 | 6.8（1.6/2.4/2.8，0.0%） | 22.5（4.5/5.6/12.4，0.3%） | 33.7（15.0/3.4/15.3，5.2%） |
| synth:real | 490 | 6.5（1.2/2.1/3.2，0.2%） | 23.8（5.1/5.8/12.9，2.2%） | 37.6（15.0/3.9/18.6，7.3%） |
| synth:travel | 165 | 12.0（3.9/3.0/5.0，0.0%） | 19.0（4.9/5.3/8.8，0.0%） | 33.5（13.3/4.0/16.3，1.8%） |
| real:全部 | 2440 | 12.6（4.1/2.2/6.3，0.5%） | 26.8（7.6/5.4/13.8，2.3%） | 38.9（15.7/3.7/19.5，5.8%） |
| synth:全部 | 1331 | 8.2（1.9/2.4/3.8，0.2%） | 23.4（5.1/5.7/12.6，1.6%） | 36.5（15.6/3.4/17.4，6.4%） |
| 全部 | 3771 | 11.3（3.4/2.3/5.6，0.4%） | 25.8（6.9/5.5/13.4，2.1%） | 38.2（15.7/3.6/18.9，6.0%） |

实时率 0.082（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 6.1 | 17.8 | 31.2 |
| B 人工转写 | 1070 | 17.8 | 35.0 | 45.6 |
| C 弱参考 | 270 | 18.6 | 31.4 | 44.1 |
| S 合成台词 | 1331 | 8.2 | 23.4 | 36.5 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.1（141） | 33.2（126） | 50.5（133） | 68.7（138） | 42.7（538） |
| 街道车流 | 18.3（140） | 29.1（148） | 34.3（149） | 58.5（128） | 34.6（565） |
| 公交地铁 | 16.5（155） | 23.8（122） | 28.2（102） | 40.4（122） | 26.8（501） |
| 音乐电视 | 21.5（136） | 43.9（162） | 66.8（131） | 90.6（122） | 54.2（551） |
| 风声雨声 | 18.4（141） | 20.3（131） | 29.4（129） | 44.7（135） | 28.6（536） |
| 室内底噪 | 17.7（139） | 28.2（156） | 36.9（118） | 48.8（125） | 32.5（538） |
| 人群嘈杂 | 19.4（146） | 33.1（139） | 56.0（128） | 82.4（129） | 47.0（542） |
| 全部 | 18.8 | 30.6 | 43.8 | 61.3 | 38.2 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.6%（10 句判错） | 99.9%（3 句判错） | 98.8%（28 句判错） |
| synth | 100.0%（0 句判错） | 99.6%（5 句判错） | 99.2%（11 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 83.2%，phone 68.1%，noisy 51.0%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | 89.3 | 80.1 | 9.2 | 41.9 / 32.1 | — / — | 723ms |
| real:covost_en_zh | phone | 400 | 89.3 | 65.9 | 23.4 | 41.9 / 20.7 | — / — | 752ms |
| real:covost_en_zh | noisy | 400 | 89.3 | 64.0 | 25.3 | 41.9 / 19.1 | — / — | 740ms |
| real:fleurs | clean | 343 | 88.8 | 86.3 | 2.5 | 38.8 / 33.9 | — / — | 1741ms |
| real:fleurs | phone | 343 | 88.8 | 81.4 | 7.4 | 38.8 / 30.2 | — / — | 1712ms |
| real:fleurs | noisy | 343 | 88.8 | 73.0 | 15.8 | 38.8 / 24.3 | — / — | 1667ms |
| synth:daily | clean | 44 | 83.5 | 79.4 | 4.1 | 31.9 / 24.7 | 90% / 82% | 1753ms |
| synth:daily | phone | 44 | 83.5 | 73.8 | 9.7 | 31.9 / 20.5 | 90% / 70% | 1776ms |
| synth:daily | noisy | 44 | 83.5 | 63.0 | 20.5 | 31.9 / 14.2 | 90% / 44% | 1599ms |
| synth:date | clean | 74 | 85.9 | 83.2 | 2.7 | 33.0 / 28.1 | 96% / 89% | 1519ms |
| synth:date | phone | 74 | 85.9 | 74.5 | 11.4 | 33.0 / 21.7 | 96% / 73% | 1487ms |
| synth:date | noisy | 74 | 85.9 | 68.5 | 17.4 | 33.0 / 17.6 | 96% / 56% | 1398ms |
| synth:fast | clean | 191 | 80.8 | 74.3 | 6.5 | 25.2 / 20.0 | 86% / 75% | 1947ms |
| synth:fast | phone | 191 | 80.8 | 66.1 | 14.7 | 25.2 / 15.3 | 86% / 60% | 1784ms |
| synth:fast | noisy | 191 | 80.8 | 60.8 | 20.0 | 25.2 / 12.2 | 86% / 45% | 1715ms |
| synth:intimate | clean | 367 | 81.0 | 77.2 | 3.8 | 32.1 / 26.6 | 87% / 79% | 1683ms |
| synth:intimate | phone | 367 | 81.0 | 70.7 | 10.3 | 32.1 / 21.2 | 87% / 62% | 1551ms |
| synth:intimate | noisy | 367 | 81.0 | 64.2 | 16.8 | 32.1 / 16.8 | 87% / 49% | 1423ms |
| synth:real | clean | 490 | 85.7 | 80.4 | 5.3 | 35.1 / 28.9 | 90% / 76% | 1451ms |
| synth:real | phone | 490 | 85.7 | 72.0 | 13.7 | 35.1 / 22.3 | 90% / 60% | 1376ms |
| synth:real | noisy | 490 | 85.7 | 65.0 | 20.7 | 35.1 / 16.5 | 90% / 46% | 1299ms |
| synth:travel | clean | 165 | 84.6 | 79.9 | 4.7 | 33.1 / 27.0 | 86% / 84% | 2167ms |
| synth:travel | phone | 165 | 84.6 | 76.2 | 8.4 | 33.1 / 25.2 | 86% / 79% | 1978ms |
| synth:travel | noisy | 165 | 84.6 | 67.1 | 17.4 | 33.1 / 20.3 | 86% / 55% | 1946ms |
| 方向 en→zh | clean | 743 | 89.1 | 82.9 | 6.1 | 40.5 / 33.0 | — / — | 1195ms |
| 方向 en→zh | phone | 743 | 89.1 | 73.0 | 16.0 | 40.5 / 25.1 | — / — | 1204ms |
| 方向 en→zh | noisy | 743 | 89.1 | 68.1 | 20.9 | 40.5 / 21.5 | — / — | 1175ms |
| 全部 | clean | 2074 | 85.5 | 80.2 | 5.3 | 35.3 / 28.8 | 88% / 79% | 1512ms |
| 全部 | phone | 2074 | 85.5 | 72.0 | 13.4 | 35.3 / 22.6 | 88% / 65% | 1444ms |
| 全部 | noisy | 2074 | 85.5 | 65.9 | 19.6 | 35.3 / 18.2 | 88% / 49% | 1376ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：5 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点不太确定。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of I don't know. I thin → 我有点不太清楚。我觉得我们或许干脆就等到明天吧。；en-real31-06@n/clean：I kind of I don't know. I thin → 我有点……我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/phone：I kind of I don't know. I thin → 我有点不太确定。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@n/noisy：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。）；另有 67 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 414/510 | 97% | 0/584 | 0/743 | 3/92 |
| en | 外放 | 428/510 | 352/510 | 82% | 0/584 | 0/743 | 2/92 |
| en | 嘈杂 | 428/510 | 276/510 | 64% | 0/584 | 1/743 | 1/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 26 条）</summary>

- 误判（noisy）en-covost_en_zh-00337 In the books, Hermione is described as having bushy brown hair and brown eyes. ｜ 听成 In the box, harmony is described as her pussy down air and brown eyes.
- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I've booked a room downtown for Saturday, where that red thing.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like make it till tomorrow.
- 听错带偏（clean）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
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
- 没进 en-real14-02@f Send nudes, I miss your body. ｜ 听成 Saint nudes, I miss your body.
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slot for me, aren't you?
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
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00004 | Chambers in the pub |  | 100% |
| en-peoples_speech-00046 | and some other discussions | Some other discussion is okay. | 100% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-f09-07@f | A month? Nope. I'd lose it. |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00087 | Very helpful yeah |  | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | MSORs, MSORs, MSORs has rain to rise. | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.22 | +0.3 |
| 英语 | COMET 从录音 noisy | 64.95 | 65.85 | +0.9 ✅ 提升 |
| 英语 | COMET 从录音 phone | 70.32 | 72.05 | +1.7 ✅ 提升 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 3 | +3.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 1 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 96.7 | +9.5 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 64.5 | +14.8 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 82.2 | +23.9 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.0 | +2.1 ✅ 提升 |
| 英语 | 关键信息命中 noisy | 44.4 | 48.6 | +4.2 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 64.9 | +9.3 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 5 | +2.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 1 | +1.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 high real:全部 clean | 12.6 | 12.6 | +0.0 |
| 英语 | 识别错误率 high real:全部 noisy | 39.0 | 38.9 | -0.1 |
| 英语 | 识别错误率 high real:全部 phone | 26.9 | 26.8 | -0.1 |
| 英语 | 识别错误率 high synth:全部 clean | 9.3 | 8.2 | -1.1 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 noisy | 38.0 | 36.5 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 high synth:全部 phone | 25.1 | 23.4 | -1.7 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.8 | -1.8 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 41.1 | -1.0 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 30.3 | -0.7 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.0 | -2.9 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 35.5 | -4.1 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 21.3 | -6.5 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.6 | -0.2 |
| 英语 | 语种判断 real noisy | 99.0 | 98.8 | -0.2 |
| 英语 | 语种判断 real phone | 99.8 | 99.9 | +0.1 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 99.2 | +0.1 |
| 英语 | 语种判断 synth phone | 99.8 | 99.6 | -0.2 |

退步 2 项：en 普通句按成人语境翻；en 普通台词被判成人话（纯普通对话+真人单句）noisy
