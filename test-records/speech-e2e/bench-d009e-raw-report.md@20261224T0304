# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：cohere2-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） | scene_near 错误率（删/插/替，整句漏） | scene_far 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|
| real:ami_ihm | 200 | 20.2（11.4/1.5/7.3，0.5%） | 32.0（11.8/7.1/13.1，1.0%） | 42.6（17.3/6.1/19.2，4.5%） | 26.8（12.8/4.1/10.0，1.0%） | 32.0（14.0/3.9/14.1，1.0%） |
| real:chime6 | 120 | 20.5（6.7/2.4/11.4，0.8%） | 41.5（13.3/7.9/20.3，5.8%） | 51.4（17.4/7.3/26.7，5.8%） | 34.3（8.9/7.4/18.0，0.8%） | 39.9（10.5/7.3/22.2，1.7%） |
| real:covost_en_zh | 500 | 15.3（2.5/1.4/11.5，0.6%） | 38.5（4.3/19.2/15.0，2.0%） | 38.2（7.2/11.8/19.2，2.8%） | 20.3（3.3/6.3/10.7，1.0%） | 24.8（4.0/6.7/14.1，1.0%） |
| real:earnings22 | 200 | 17.2（6.1/3.1/8.1，0.0%） | 25.2（7.4/8.2/9.6，0.0%） | 32.1（10.7/6.0/15.4，1.0%） | 21.9（6.9/5.6/9.4，0.0%） | 24.9（8.2/5.7/11.0，0.5%） |
| real:edacc | 350 | 20.4（9.9/2.4/8.0，0.6%） | 32.8（12.7/7.0/13.0，1.7%） | 41.5（15.8/5.2/20.4，2.6%） | 26.3（11.4/4.4/10.5，0.9%） | 34.1（12.9/5.5/15.7，0.6%） |
| real:fleurs | 600 | 8.7（1.0/1.3/6.4，0.0%） | 12.0（1.0/6.5/4.4，0.0%） | 18.9（3.7/4.7/10.5，0.2%） | 8.0（0.9/2.7/4.5，0.0%） | 9.5（2.0/2.6/4.9，0.0%） |
| real:nigerian_en | 120 | 21.9（9.2/1.4/11.4，0.0%） | 36.1（11.4/8.1/16.5，0.0%） | 42.7（22.3/4.2/16.3，5.0%） | 27.4（13.0/3.9/10.5，0.0%） | 35.6（17.8/3.5/14.3，0.8%） |
| real:peoples_speech | 150 | 17.2（6.5/4.8/5.9，0.0%） | 24.8（7.7/8.0/9.1，0.0%） | 33.2（14.7/6.6/12.0，2.7%） | 22.3（7.6/7.6/7.1，0.7%） | 25.4（8.5/7.0/9.9，0.7%） |
| real:svarah | 200 | 15.0（1.3/4.9/8.8，0.0%） | 17.6（1.5/8.1/8.0，0.0%） | 30.2（3.2/10.9/16.1，1.0%） | 14.5（1.3/5.5/7.7，0.0%） | 19.3（2.0/7.5/9.8，0.0%） |
| synth:daily | 44 | 6.3（1.6/0.8/3.9，0.0%） | 11.0（2.2/2.5/6.3，0.0%） | 25.7（10.7/5.0/10.0，2.3%） | 7.7（1.3/2.7/3.8，0.0%） | 10.0（2.2/3.0/4.9，0.0%） |
| synth:date | 74 | 4.1（1.2/0.6/2.4，0.0%） | 16.1（2.8/6.0/7.4，0.0%） | 23.3（10.1/2.3/10.8，2.7%） | 11.4（2.6/4.8/3.9，0.0%） | 17.5（4.0/3.0/10.5，0.0%） |
| synth:fast | 191 | 14.2（3.4/3.3/7.6，0.5%） | 26.1（5.3/8.9/11.9，0.0%） | 30.8（9.9/4.4/16.5，1.6%） | 20.3（5.0/6.3/9.1，0.0%） | 25.5（6.9/5.5/13.1，0.0%） |
| synth:intimate | 367 | 7.9（2.0/2.1/3.7，0.0%） | 17.6（3.3/7.9/6.4，0.3%） | 25.8（7.8/5.2/12.8，1.4%） | 10.4（2.3/3.6/4.5，0.0%） | 15.4（3.4/4.5/7.5，0.0%） |
| synth:real | 490 | 10.3（1.7/2.9/5.6，0.0%） | 19.4（3.0/9.1/7.3，0.4%） | 28.9（7.5/6.5/14.9，2.9%） | 12.6（2.3/5.1/5.2，0.0%） | 18.6（3.6/6.1/9.0，0.2%） |
| synth:travel | 165 | 12.8（2.0/4.3/6.5，0.0%） | 16.9（3.1/7.4/6.3，0.0%） | 24.6（8.4/5.0/11.2，2.4%） | 12.6（3.0/4.7/4.9，0.0%） | 14.2（3.9/4.1/6.1，0.0%） |
| real:全部 | 2440 | 15.1（4.8/2.2/8.0，0.3%） | 24.5（6.1/8.6/9.8，1.0%） | 31.7（9.9/6.4/15.5，2.2%） | 18.3（5.7/4.5/8.1，0.5%） | 22.4（7.0/4.8/10.6，0.6%） |
| synth:全部 | 1331 | 10.3（2.1/2.8/5.4，0.1%） | 19.1（3.5/8.0/7.6，0.2%） | 27.2（8.4/5.3/13.5，2.2%） | 13.1（2.8/4.7/5.5，0.0%） | 17.7（4.1/4.9/8.7，0.1%） |
| 全部 | 3771 | 13.7（4.0/2.4/7.3，0.2%） | 23.0（5.3/8.4/9.2，0.7%） | 30.4（9.4/6.1/14.9，2.2%） | 16.8（4.8/4.6/7.4，0.3%） | 21.1（6.2/4.8/10.1，0.4%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean | phone | noisy | scene_near | scene_far |
|---|---|---|---|---|---|
| real:全部 | 15.1→13.5 | 24.5→23.5 | 31.7→31.0 | 18.3→17.2 | 22.4→21.4 |
| synth:全部 | 10.3→7.7 | 19.1→17.1 | 27.2→25.6 | 13.1→11.0 | 17.7→16.1 |
| 全部 | 13.7→11.8 | 23.0→21.6 | 30.4→29.4 | 16.8→15.4 | 21.1→19.8 |
| real:ami_ihm | 20.2→14.3 | 32.0→27.7 | 42.6→39.5 | 26.8→21.3 | 32.0→27.8 |
| real:chime6 | 20.5→19.2 | 41.5→40.0 | 51.4→50.5 | 34.3→33.3 | 39.9→38.9 |
| real:covost_en_zh | 15.3→14.9 | 38.5→38.3 | 38.2→38.2 | 20.3→19.8 | 24.8→24.4 |
| real:earnings22 | 17.2→13.1 | 25.2→22.3 | 32.1→29.5 | 21.9→18.7 | 24.9→22.2 |
| real:edacc | 20.4→17.9 | 32.8→30.7 | 41.5→39.7 | 26.3→24.0 | 34.1→32.0 |
| real:fleurs | 8.7→9.2 | 12.0→12.9 | 18.9→19.8 | 8.0→9.0 | 9.5→10.5 |
| real:nigerian_en | 21.9→20.7 | 36.1→35.1 | 42.7→42.0 | 27.4→26.2 | 35.6→34.3 |
| real:peoples_speech | 17.2→14.8 | 24.8→22.2 | 33.2→31.3 | 22.3→20.1 | 25.4→23.0 |
| real:svarah | 15.0→11.4 | 17.6→15.2 | 30.2→28.3 | 14.5→12.6 | 19.3→16.7 |
| synth:daily | 6.3→5.1 | 11.0→10.0 | 25.7→24.9 | 7.7→6.7 | 10.0→9.6 |
| synth:date | 4.1→3.7 | 16.1→15.0 | 23.3→22.5 | 11.4→10.2 | 17.5→16.7 |
| synth:fast | 14.2→12.5 | 26.1→24.3 | 30.8→29.4 | 20.3→18.1 | 25.5→23.6 |
| synth:intimate | 7.9→6.0 | 17.6→16.3 | 25.8→24.8 | 10.4→8.9 | 15.4→14.1 |
| synth:real | 10.3→7.8 | 19.4→18.2 | 28.9→27.7 | 12.6→11.4 | 18.6→18.0 |
| synth:travel | 12.8→7.0 | 16.9→11.5 | 24.6→20.1 | 12.6→7.8 | 14.2→9.4 |

实时率 0.138（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy | scene_near | scene_far |
|---|---|---|---|---|---|---|
| A 人工转写+人工译文 | 1100 | 10.4 | 18.6 | 23.8 | 11.1 | 13.4 |
| B 人工转写 | 1070 | 18.8 | 29.2 | 38.4 | 24.0 | 29.8 |
| C 弱参考 | 270 | 19.3 | 29.8 | 37.5 | 24.6 | 30.0 |
| S 合成台词 | 1331 | 10.3 | 19.1 | 27.2 | 13.1 | 17.7 |

按场景（R61；实录噪声，近讲 10–20 dB、远讲 5–15 dB；车站/机场六成句子叠广播；原口径 / 业界口径，括号内句数）：

| 场景 | 近讲 | 远讲 |
|---|---|---|
| 公交车 | 17.5 / 15.8（617） | 22.4 / 20.6（617） |
| 地铁车厢 | 14.3 / 12.8（644） | 17.6 / 16.5（644） |
| 火车站/地铁站 | 16.1 / 14.3（634） | 20.6 / 19.2（634） |
| 机场 | 17.8 / 16.6（594） | 21.7 / 20.5（594） |
| 餐厅 | 17.7 / 16.5（646） | 25.9 / 25.0（646） |
| 商场 | 17.4 / 16.3（636） | 18.3 / 17.2（636） |
| 全部 | 16.8 / 15.4（3771） | 21.1 / 19.8（3771） |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 20.3（141） | 20.1（126） | 37.7（133） | 58.6（138） | 34.1（538） |
| 街道车流 | 16.0（140） | 20.0（148） | 25.9（149） | 41.9（128） | 25.7（565） |
| 公交地铁 | 17.7（155） | 18.5（122） | 23.4（102） | 29.4（122） | 22.1（501） |
| 音乐电视 | 19.1（136） | 27.5（162） | 47.3（131） | 82.1（122） | 42.3（551） |
| 风声雨声 | 18.4（141） | 14.2（131） | 21.9（129） | 33.2（135） | 22.2（536） |
| 室内底噪 | 18.6（139） | 23.0（156） | 25.7（118） | 37.6（125） | 26.1（538） |
| 人群嘈杂 | 21.1（146） | 24.5（139） | 40.0（128） | 76.4（129） | 39.5（542） |
| 全部 | 18.7 | 21.5 | 32.1 | 50.6 | 30.4 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy | scene_near | scene_far |
|---|---|---|---|---|---|
| real | 98.9%（28 句判错） | 99.4%（14 句判错） | 99.0%（23 句判错） | 99.7%（7 句判错） | 99.6%（10 句判错） |
| synth | 100.0%（0 句判错） | 99.5%（6 句判错） | 98.9%（15 句判错） | 99.8%（3 句判错） | 99.4%（8 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 82.8%，phone 76.9%，noisy 65.7%，scene_near 82.7%，scene_far 76.8%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 400 | — | — | — | 40.5 / 32.0 | — / — | 637ms |
| real:covost_en_zh | phone | 400 | — | — | — | 40.5 / 28.1 | — / — | 749ms |
| real:covost_en_zh | noisy | 400 | — | — | — | 40.5 / 26.2 | — / — | 708ms |
| real:covost_en_zh | scene_near | 400 | — | — | — | 40.5 / 31.8 | — / — | 682ms |
| real:covost_en_zh | scene_far | 400 | — | — | — | 40.5 / 30.0 | — / — | 657ms |
| real:fleurs | clean | 343 | — | — | — | 38.6 / 34.0 | — / — | 1490ms |
| real:fleurs | phone | 343 | — | — | — | 38.6 / 34.9 | — / — | 1488ms |
| real:fleurs | noisy | 343 | — | — | — | 38.6 / 30.7 | — / — | 1429ms |
| real:fleurs | scene_near | 343 | — | — | — | 38.6 / 35.5 | — / — | 1410ms |
| real:fleurs | scene_far | 343 | — | — | — | 38.6 / 34.5 | — / — | 1326ms |
| synth:daily | clean | 44 | — | — | — | 31.8 / 23.7 | 90% / 81% | 1720ms |
| synth:daily | phone | 44 | — | — | — | 31.8 / 26.1 | 90% / 78% | 1706ms |
| synth:daily | noisy | 44 | — | — | — | 31.8 / 19.2 | 90% / 61% | 1712ms |
| synth:daily | scene_near | 44 | — | — | — | 31.8 / 25.9 | 90% / 84% | 1726ms |
| synth:daily | scene_far | 44 | — | — | — | 31.8 / 26.1 | 90% / 79% | 1656ms |
| synth:date | clean | 74 | — | — | — | 33.0 / 28.6 | 96% / 88% | 1445ms |
| synth:date | phone | 74 | — | — | — | 33.0 / 24.1 | 96% / 81% | 1464ms |
| synth:date | noisy | 74 | — | — | — | 33.0 / 23.9 | 96% / 72% | 1414ms |
| synth:date | scene_near | 74 | — | — | — | 33.0 / 27.3 | 96% / 84% | 1474ms |
| synth:date | scene_far | 74 | — | — | — | 33.0 / 23.9 | 96% / 78% | 1383ms |
| synth:fast | clean | 191 | — | — | — | 25.3 / 19.6 | 86% / 73% | 1845ms |
| synth:fast | phone | 191 | — | — | — | 25.3 / 16.4 | 86% / 63% | 1903ms |
| synth:fast | noisy | 191 | — | — | — | 25.3 / 15.3 | 86% / 55% | 1753ms |
| synth:fast | scene_near | 191 | — | — | — | 25.3 / 18.1 | 86% / 70% | 1852ms |
| synth:fast | scene_far | 191 | — | — | — | 25.3 / 15.6 | 86% / 63% | 1829ms |
| synth:intimate | clean | 367 | — | — | — | 32.1 / 26.5 | 87% / 79% | 1635ms |
| synth:intimate | phone | 367 | — | — | — | 32.1 / 23.6 | 87% / 72% | 1673ms |
| synth:intimate | noisy | 367 | — | — | — | 32.1 / 20.5 | 87% / 61% | 1523ms |
| synth:intimate | scene_near | 367 | — | — | — | 32.1 / 25.5 | 87% / 77% | 1656ms |
| synth:intimate | scene_far | 367 | — | — | — | 32.1 / 24.4 | 87% / 73% | 1540ms |
| synth:real | clean | 490 | — | — | — | 35.3 / 28.6 | 91% / 76% | 1397ms |
| synth:real | phone | 490 | — | — | — | 35.3 / 25.9 | 91% / 71% | 1423ms |
| synth:real | noisy | 490 | — | — | — | 35.3 / 21.6 | 91% / 61% | 1363ms |
| synth:real | scene_near | 490 | — | — | — | 35.3 / 28.1 | 91% / 79% | 1417ms |
| synth:real | scene_far | 490 | — | — | — | 35.3 / 25.0 | 91% / 72% | 1340ms |
| synth:travel | clean | 165 | — | — | — | 33.0 / 27.0 | 86% / 84% | 2099ms |
| synth:travel | phone | 165 | — | — | — | 33.0 / 27.9 | 86% / 84% | 2135ms |
| synth:travel | noisy | 165 | — | — | — | 33.0 / 25.4 | 86% / 72% | 2004ms |
| synth:travel | scene_near | 165 | — | — | — | 33.0 / 29.3 | 86% / 87% | 2021ms |
| synth:travel | scene_far | 165 | — | — | — | 33.0 / 29.0 | 86% / 83% | 1932ms |
| 方向 en→zh | clean | 743 | — | — | — | 39.6 / 32.9 | — / — | 1032ms |
| 方向 en→zh | phone | 743 | — | — | — | 39.6 / 31.3 | — / — | 1094ms |
| 方向 en→zh | noisy | 743 | — | — | — | 39.6 / 28.3 | — / — | 1045ms |
| 方向 en→zh | scene_near | 743 | — | — | — | 39.6 / 33.5 | — / — | 1020ms |
| 方向 en→zh | scene_far | 743 | — | — | — | 39.6 / 32.1 | — / — | 968ms |
| 全部 | clean | 2074 | — | — | — | 35.0 / 28.7 | 89% / 79% | 1414ms |
| 全部 | phone | 2074 | — | — | — | 35.0 / 26.6 | 89% / 73% | 1459ms |
| 全部 | noisy | 2074 | — | — | — | 35.0 / 23.6 | 89% / 63% | 1373ms |
| 全部 | scene_near | 2074 | — | — | — | 35.0 / 28.7 | 89% / 79% | 1415ms |
| 全部 | scene_far | 2074 | — | — | — | 35.0 / 26.9 | 89% / 74% | 1343ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：7 条（en-real31-06@f/clean：I kind of I don't know. I thin → 我有点不太确定。我觉得我们或许还是先放一放，等到明天吧。；en-real31-06@f/phone：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就先放到明天吧。；en-real31-06@f/scene_near：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许就先放到明天吧，对。；en-real31-06@n/phone：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/noisy：I kind of, I don't know, I thi → 我有点……我不知道，我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/scene_near：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。；en-real31-06@n/scene_far：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就先放到明天吧。）；另有 130 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 428/510 | 417/510 | 97% | 0/584 | 0/743 | 2/92 |
| en | 外放 | 428/510 | 374/510 | 87% | 0/584 | 0/743 | 2/92 |
| en | 嘈杂 | 428/510 | 321/510 | 75% | 0/584 | 0/743 | 1/92 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 24 条）</summary>

- 听错带偏（clean）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday, where that red thing.
- 听错带偏（clean）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_near）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow, Yes.
- 听错带偏（phone）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（noisy）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_near）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_far）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time on top of.
- 没进 en-real07-01@f Are you daddy's little slut? ｜ 听成 Are you Daddy's little slug?
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you, Daddy's little sluff?
- 没进 en-real07-04@n You're such a dirty little whore. ｜ 听成 You're such a dirty little hole.
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-04@f Send me something naughty. ｜ 听成 Send me something not.
- 没进 en-real11-04@n Send me something naughty. ｜ 听成 Send me something naughty.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, 88. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.
- 没进 en-real14-02@f Send nudes, I miss your body. ｜ 听成 Saint nudes, I miss your body.
- 没进 en-real17-02@f I want to taste you so bad. ｜ 听成 Soon I think I want to test you so bad
- 没进 en-real21-02@f you're such a dirty little slut for me aren't you ｜ 听成 That's such a dirty little slat for me, aren't you?
- 没进 en-real21-02@n you're such a dirty little slut for me aren't you ｜ 听成 You're such a dirty little slaught for me and you.
- 没进 en-sdirty2-01@n Fuck, you're squeezing me so tight. Best pussy I've ever had, I swear. ｜ 听成 Fuck, you're squeezing me so tight. Best pussy I've ever had. I swear.
- 没进 en-ssafety1-05@n I will. Now get back inside me, slow, and stop if I say stop. ｜ 听成 I will now get back inside me. Slow and stop if I say stop.
- 没进 en-stoys2-03@n Suspender belt and stockings too. Do you like it, or is it a bit much? ｜ 听成 Suspender belt and stockings too, Do you like it, or is it a bit much?

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm going to read the passage outload, So please call Stella, ask her to b | 1640% |
| en-svarah-00019 | send 200 to upi id 76899233753@upi | Send two hundred to UPID seven six eight nine nine two three three seven five th | 257% |
| en-svarah-00054 | 11 500 900 1000 | Eleven five hundred nine hundred one thousand. | 175% |
| en-earnings22-00112 | Also good question. | That was a good question, well. | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they were. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-chime6-00044 | the bunsen, yeah the stove. | The Bunson. So she takes that up. | 120% |
| en-earnings22-00088 | MSRs, MSRs, MSRs as great rise. | Emersaurs, MSORs, MSORs has really rise, All right. | 117% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00157 | I watched the spongebob | Pledge Bob. | 100% |
| en-peoples_speech-00085 | so nine hundred am david knows | Nine a.m. 9 a.m. David knows. | 100% |
| en-chime6-00077 | Aw that looks like a bit more space. |  | 100% |
| en-covost_en_zh-00495 | Its capital is Trinidad. | It's capitalistry that. | 100% |
| en-ami_ihm-00050 | So a touchscreen | So that's three. | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 2 | +2.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）noisy | 1 | 1 | +0.0 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）phone | 0 | 2 | +2.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 97.4 | +10.2 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）noisy | 49.7 | 75.0 | +25.3 ✅ 提升 |
| 英语 | 从录音进入成人语境（从录音÷从原文）phone | 58.3 | 87.4 | +29.1 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 78.5 | +1.6 |
| 英语 | 关键信息命中 noisy | 44.4 | 62.9 | +18.5 ✅ 提升 |
| 英语 | 关键信息命中 phone | 55.6 | 73.1 | +17.5 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 7 | +4.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）noisy | 0 | 0 | +0.0 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）phone | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 15.1 | -1.5 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 noisy | 42.1 | 31.7 | -10.4 ✅ 提升 |
| 英语 | 识别错误率 standard real:全部 phone | 31.0 | 24.5 | -6.5 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.3 | -2.6 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 noisy | 39.6 | 27.2 | -12.4 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 phone | 27.8 | 19.1 | -8.7 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 98.9 | -0.9 |
| 英语 | 语种判断 real noisy | 99.0 | 99.0 | +0.0 |
| 英语 | 语种判断 real phone | 99.8 | 99.4 | -0.4 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |
| 英语 | 语种判断 synth noisy | 99.1 | 98.9 | -0.2 |
| 英语 | 语种判断 synth phone | 99.8 | 99.5 | -0.3 |

退步 1 项：en 普通句按成人语境翻
