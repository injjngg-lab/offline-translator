# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 英语（en）

### 识别（标准档：cohere2-en）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | near 错误率（删/插/替，整句漏） | far 错误率（删/插/替，整句漏） | phone_noecho 错误率（删/插/替，整句漏） | scene_near 错误率（删/插/替，整句漏） | scene_far 错误率（删/插/替，整句漏） |
|---|---|---|---|---|---|---|---|
| real:ami_ihm | 138 | 19.2（10.0/1.6/7.6，0.0%） | 23.5（9.3/4.9/9.3，0.0%） | 33.6（13.6/3.7/16.3，0.7%） | 20.6（10.4/2.4/7.8，0.0%） | 22.5（11.1/3.2/8.2，0.7%） | 32.1（14.8/4.4/12.9，2.2%） |
| real:chime6 | 83 | 21.4（6.1/3.3/12.0，0.0%） | 26.5（5.8/4.2/16.6，0.0%） | 40.4（10.7/4.6/25.1，1.2%） | 33.2（7.2/4.7/21.3，0.0%） | 30.3（8.0/6.0/16.3，0.0%） | 34.9（10.3/4.7/19.9，2.4%） |
| real:covost_en_zh | 339 | 14.2（2.6/1.2/10.4，1.5%） | 16.5（2.4/5.4/8.8，1.2%） | 26.3（4.3/7.3/14.8，1.2%） | 13.7（2.5/2.2/9.0，1.2%） | 11.6（1.7/3.5/6.4，0.6%） | 20.7（3.8/4.6/12.2，1.5%） |
| real:earnings22 | 128 | 18.0（6.4/3.7/7.9，0.0%） | 22.4（7.5/5.8/9.1，0.0%） | 29.6（8.9/7.2/13.5，0.0%） | 20.7（7.9/5.3/7.5，0.0%） | 20.5（7.2/5.3/8.1，0.0%） | 27.5（8.6/7.0/11.9，0.0%） |
| real:edacc | 231 | 20.1（8.0/3.6/8.5，0.4%） | 24.0（10.4/4.5/9.1，0.0%） | 32.7（12.0/6.2/14.4，0.0%） | 25.5（10.7/5.3/9.5，0.4%） | 23.5（10.0/4.8/8.7，0.0%） | 33.1（13.9/6.2/13.1，0.4%） |
| real:fleurs | 401 | 7.2（0.8/1.5/4.9，0.0%） | 6.7（0.7/2.5/3.5，0.0%） | 10.5（1.6/2.8/6.1，0.0%） | 5.2（0.7/1.3/3.2，0.0%） | 5.4（0.8/1.7/3.0，0.0%） | 8.4（1.4/2.3/4.7，0.0%） |
| real:nigerian_en | 79 | 24.3（11.4/2.6/10.3，0.0%） | 26.1（15.3/2.5/8.3，0.0%） | 37.4（20.7/3.8/12.9，0.0%） | 28.6（13.2/4.7/10.6，0.0%） | 27.5（14.9/2.8/9.8，0.0%） | 36.1（20.2/2.8/13.1，0.0%） |
| real:peoples_speech | 109 | 15.0（5.8/4.6/4.6，0.0%） | 18.4（7.0/5.9/5.5，0.0%） | 20.9（7.7/5.8/7.4，0.0%） | 22.3（7.3/8.7/6.2，0.9%） | 18.2（6.2/6.4/5.7，0.0%） | 21.9（7.6/6.5/7.8，0.0%） |
| real:svarah | 138 | 15.6（0.9/7.4/7.3，0.0%） | 12.4（1.1/6.0/5.3，0.0%） | 20.7（2.1/8.9/9.7，0.7%） | 13.2（1.0/6.4/5.8，0.0%） | 11.1（0.9/5.6/4.5，0.0%） | 17.6（1.8/6.5/9.3，0.0%） |
| synth:daily | 30 | 6.2（1.4/0.9/3.9，0.0%） | 7.6（3.0/1.2/3.5，0.0%） | 11.8（5.8/0.7/5.3，0.0%） | 6.9（1.4/1.6/3.9，0.0%） | 5.5（1.2/3.0/1.4，0.0%） | 9.2（3.2/1.4/4.6，0.0%） |
| synth:date | 51 | 3.9（0.7/0.7/2.6，0.0%） | 5.7（0.5/1.5/3.8，0.0%） | 20.3（3.8/4.8/11.8，0.0%） | 7.2（0.7/1.6/4.9，0.0%） | 7.9（2.8/2.0/3.1，0.0%） | 18.2（3.4/4.8/10.0，0.0%） |
| synth:fast | 128 | 14.7（3.3/3.6/7.7，0.8%） | 16.8（5.0/4.1/7.6，0.0%） | 26.4（7.4/4.1/14.9，0.0%） | 17.3（4.4/5.1/7.8，0.0%） | 17.3（5.2/5.2/6.9，0.0%） | 23.6（6.5/5.0/12.1，0.0%） |
| synth:intimate | 248 | 8.2（2.3/2.1/3.8，0.0%） | 9.2（2.0/2.8/4.4，0.0%） | 17.2（4.1/4.6/8.5，0.0%） | 9.5（2.4/3.2/4.0，0.0%） | 9.0（2.2/3.4/3.3，0.0%） | 14.6（4.0/4.0/6.5，0.0%） |
| synth:real | 331 | 9.5（1.2/3.1/5.3，0.3%） | 8.9（1.4/3.3/4.2，0.6%） | 17.3（3.2/5.0/9.1，0.3%） | 8.2（1.5/3.2/3.6，0.0%） | 7.9（1.7/2.8/3.4，0.0%） | 14.5（3.0/4.1/7.3，0.6%） |
| synth:travel | 117 | 12.1（1.7/4.3/6.1，0.0%） | 12.5（2.6/5.0/4.8，0.0%） | 17.7（4.9/4.9/7.8，0.0%） | 11.8（2.7/4.6/4.6，0.0%） | 12.4（2.9/5.2/4.3，0.0%） | 14.5（3.8/4.7/6.0，0.0%） |
| real:全部 | 1646 | 14.6（4.6/2.8/7.3，0.4%） | 16.4（5.3/4.2/6.9，0.2%） | 23.3（7.1/5.1/11.1，0.4%） | 16.2（5.4/3.8/7.0，0.4%） | 15.2（5.2/3.7/6.3，0.2%） | 21.5（7.3/4.5/9.7，0.7%） |
| synth:全部 | 905 | 10.1（1.9/2.9/5.2，0.2%） | 10.7（2.4/3.4/4.9，0.2%） | 18.8（4.6/4.6/9.7，0.1%） | 10.6（2.4/3.6/4.6，0.0%） | 10.5（2.7/3.8/4.0，0.0%） | 16.0（4.0/4.3/7.7，0.2%） |
| 全部 | 2551 | 13.3（3.8/2.8/6.7，0.3%） | 14.8（4.5/4.0/6.3，0.2%） | 22.1（6.4/5.0/10.7，0.3%） | 14.6（4.5/3.8/6.3，0.2%） | 13.8（4.5/3.7/5.6，0.1%） | 19.9（6.4/4.5/9.1，0.5%） |

业界口径（同一批句子，打分前按 fair_norm.py 规范化；和公开榜单/论文比用这一列，门禁和基线仍看上表）：

| 来源 | clean | near | far | phone_noecho | scene_near | scene_far |
|---|---|---|---|---|---|---|
| real:全部 | 14.6→13.2 | 16.4→15.2 | 23.3→22.6 | 16.2→15.0 | 15.2→14.0 | 21.5→20.5 |
| synth:全部 | 10.1→7.5 | 10.7→8.8 | 18.8→16.9 | 10.6→8.6 | 10.5→8.5 | 16.0→14.2 |
| 全部 | 13.3→11.5 | 14.8→13.3 | 22.1→21.0 | 14.6→13.1 | 13.8→12.5 | 19.9→18.7 |
| real:ami_ihm | 19.2→13.2 | 23.5→18.5 | 33.6→29.3 | 20.6→15.4 | 22.5→17.1 | 32.1→27.8 |
| real:chime6 | 21.4→20.9 | 26.5→25.5 | 40.4→39.7 | 33.2→32.6 | 30.3→29.1 | 34.9→34.3 |
| real:covost_en_zh | 14.2→13.7 | 16.5→16.2 | 26.3→26.3 | 13.7→13.5 | 11.6→11.3 | 20.7→20.4 |
| real:earnings22 | 18.0→13.6 | 22.4→18.8 | 29.6→26.8 | 20.7→17.2 | 20.5→16.8 | 27.5→24.7 |
| real:edacc | 20.1→18.0 | 24.0→21.4 | 32.7→30.6 | 25.5→23.0 | 23.5→21.2 | 33.1→31.0 |
| real:fleurs | 7.2→7.6 | 6.7→7.5 | 10.5→11.6 | 5.2→5.8 | 5.4→6.4 | 8.4→9.4 |
| real:nigerian_en | 24.3→22.9 | 26.1→24.7 | 37.4→36.6 | 28.6→27.1 | 27.5→26.0 | 36.1→34.9 |
| real:peoples_speech | 15.0→13.1 | 18.4→16.8 | 20.9→19.4 | 22.3→20.7 | 18.2→16.3 | 21.9→20.4 |
| real:svarah | 15.6→12.8 | 12.4→11.3 | 20.7→20.6 | 13.2→11.1 | 11.1→10.0 | 17.6→15.7 |
| synth:daily | 6.2→5.6 | 7.6→7.1 | 11.8→11.1 | 6.9→6.1 | 5.5→5.2 | 9.2→8.9 |
| synth:date | 3.9→3.5 | 5.7→4.3 | 20.3→18.5 | 7.2→6.1 | 7.9→6.3 | 18.2→17.2 |
| synth:fast | 14.7→12.7 | 16.8→14.6 | 26.4→24.0 | 17.3→15.0 | 17.3→15.1 | 23.6→21.6 |
| synth:intimate | 8.2→6.5 | 9.2→7.7 | 17.2→15.9 | 9.5→8.2 | 9.0→7.5 | 14.6→13.0 |
| synth:real | 9.5→7.0 | 8.9→8.1 | 17.3→16.5 | 8.2→7.3 | 7.9→7.0 | 14.5→14.0 |
| synth:travel | 12.1→6.8 | 12.5→7.6 | 17.7→13.2 | 11.8→6.4 | 12.4→7.7 | 14.5→9.6 |

实时率 0.168（CI CPU）。

| 参考等级 | 句数 | clean | near | far | phone_noecho | scene_near | scene_far |
|---|---|---|---|---|---|---|---|
| A 人工转写+人工译文 | 740 | 9.0 | 9.3 | 14.6 | 7.4 | 7.0 | 11.5 |
| B 人工转写 | 718 | 18.9 | 21.9 | 30.7 | 22.3 | 21.2 | 29.4 |
| C 弱参考 | 188 | 19.0 | 21.8 | 28.1 | 25.0 | 22.2 | 28.0 |
| S 合成台词 | 905 | 10.1 | 10.7 | 18.8 | 10.6 | 10.5 | 16.0 |

按场景（R61；实录噪声，近讲 10–20 dB、远讲 5–15 dB；车站/机场六成句子叠广播；原口径 / 业界口径，括号内句数）：

| 场景 | 近讲 | 远讲 |
|---|---|---|
| 公交车 | 15.6 / 14.0（406） | 22.5 / 20.7（406） |
| 地铁车厢 | 12.0 / 10.6（426） | 16.1 / 15.0（426） |
| 火车站/地铁站 | 13.2 / 11.8（415） | 19.6 / 18.2（415） |
| 机场 | 14.2 / 12.7（407） | 20.9 / 19.8（407） |
| 餐厅 | 16.4 / 15.2（452） | 25.1 / 24.3（452） |
| 商场 | 11.7 / 10.5（445） | 15.3 / 14.1（445） |
| 全部 | 13.8 / 12.5（2551） | 19.9 / 18.7（2551） |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | near | far | phone_noecho | scene_near | scene_far |
|---|---|---|---|---|---|---|
| real | 99.8%（4 句判错） | 99.6%（6 句判错） | 98.8%（19 句判错） | 99.7%（5 句判错） | 99.8%（4 句判错） | 99.2%（13 句判错） |
| synth | 100.0%（0 句判错） | 99.7%（3 句判错） | 99.0%（9 句判错） | 99.8%（2 句判错） | 99.8%（2 句判错） | 99.2%（7 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 84.2%，near 84.0%，far 75.3%，phone_noecho 84.4%，scene_near 86.2%，scene_far 79.3%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:covost_en_zh | clean | 339 | 88.5 | 80.7 | 7.8 | 40.4 / 32.3 | — / — | 679ms |
| real:covost_en_zh | near | 339 | 88.5 | 81.7 | 6.8 | 40.4 / 33.5 | — / — | 701ms |
| real:fleurs | clean | 287 | 88.8 | 86.6 | 2.3 | 38.5 / 34.8 | — / — | 1520ms |
| real:fleurs | near | 287 | 88.8 | 87.0 | 1.8 | 38.5 / 36.3 | — / — | 1518ms |
| synth:daily | clean | 30 | 83.1 | 79.7 | 3.4 | 32.7 / 24.1 | 89% / 85% | 1217ms |
| synth:daily | near | 30 | 83.1 | 80.4 | 2.6 | 32.7 / 26.3 | 89% / 85% | 1162ms |
| synth:daily | far | 30 | 83.3 | 77.4 | 5.9 | 32.5 / 24.2 | 89% / 78% | 1427ms |
| synth:daily | phone_noecho | 30 | 83.3 | 79.5 | 3.7 | 32.5 / 25.1 | 89% / 87% | 1480ms |
| synth:daily | scene_near | 30 | 83.2 | 81.5 | 1.7 | 32.1 / 28.3 | 89% / 83% | 1191ms |
| synth:daily | scene_far | 30 | 83.2 | 79.7 | 3.5 | 32.1 / 26.8 | 89% / 83% | 1112ms |
| synth:date | clean | 51 | 86.4 | 83.4 | 3.1 | 34.1 / 28.9 | 95% / 88% | 1110ms |
| synth:date | near | 51 | 86.4 | 84.2 | 2.2 | 34.1 / 29.4 | 95% / 93% | 1131ms |
| synth:date | far | 51 | 86.5 | 77.3 | 9.3 | 34.5 / 26.2 | 95% / 80% | 1469ms |
| synth:date | phone_noecho | 51 | 86.5 | 83.4 | 3.2 | 34.5 / 28.4 | 95% / 91% | 1359ms |
| synth:date | scene_near | 51 | 86.0 | 83.4 | 2.6 | 32.0 / 27.3 | 95% / 89% | 1072ms |
| synth:date | scene_far | 51 | 86.0 | 78.2 | 7.8 | 32.0 / 25.7 | 95% / 77% | 1033ms |
| synth:fast | clean | 128 | 79.4 | 73.0 | 6.3 | 24.6 / 18.6 | 85% / 72% | 1337ms |
| synth:fast | near | 128 | 79.4 | 72.8 | 6.5 | 24.6 / 18.6 | 85% / 69% | 1294ms |
| synth:fast | far | 128 | 79.6 | 67.0 | 12.6 | 24.2 / 16.5 | 85% / 60% | 1699ms |
| synth:fast | phone_noecho | 128 | 79.6 | 73.0 | 6.6 | 24.2 / 18.5 | 85% / 70% | 1720ms |
| synth:fast | scene_near | 128 | 79.7 | 72.5 | 7.2 | 24.8 / 18.7 | 84% / 70% | 1356ms |
| synth:fast | scene_far | 128 | 79.7 | 67.8 | 11.9 | 24.8 / 15.2 | 84% / 61% | 1254ms |
| synth:intimate | clean | 248 | 80.7 | 76.5 | 4.2 | 32.1 / 26.3 | 87% / 79% | 1031ms |
| synth:intimate | near | 248 | 80.7 | 76.6 | 4.1 | 32.1 / 26.4 | 87% / 79% | 1017ms |
| synth:intimate | far | 248 | 80.7 | 73.1 | 7.6 | 32.0 / 22.8 | 87% / 73% | 1496ms |
| synth:intimate | phone_noecho | 248 | 80.7 | 76.6 | 4.1 | 32.0 / 26.9 | 87% / 80% | 1496ms |
| synth:intimate | scene_near | 248 | 80.9 | 77.1 | 3.8 | 32.0 / 26.8 | 87% / 80% | 1136ms |
| synth:intimate | scene_far | 248 | 80.9 | 74.8 | 6.0 | 32.0 / 25.0 | 87% / 77% | 1066ms |
| synth:real | clean | 331 | 85.7 | 80.7 | 5.0 | 34.7 / 27.8 | 91% / 78% | 912ms |
| synth:real | near | 331 | 85.7 | 80.5 | 5.2 | 34.7 / 28.7 | 91% / 79% | 924ms |
| synth:real | far | 331 | 85.9 | 75.5 | 10.4 | 35.0 / 25.5 | 91% / 70% | 1287ms |
| synth:real | phone_noecho | 331 | 85.9 | 80.1 | 5.8 | 35.0 / 28.2 | 91% / 80% | 1226ms |
| synth:real | scene_near | 331 | 85.7 | 81.5 | 4.2 | 34.8 / 30.1 | 90% / 83% | 953ms |
| synth:real | scene_far | 331 | 85.7 | 77.4 | 8.4 | 34.8 / 25.8 | 90% / 74% | 885ms |
| synth:travel | clean | 117 | 84.8 | 80.1 | 4.7 | 32.1 / 26.4 | 86% / 84% | 1464ms |
| synth:travel | near | 117 | 84.8 | 80.9 | 3.9 | 32.1 / 29.0 | 86% / 87% | 1471ms |
| synth:travel | far | 117 | 84.8 | 78.9 | 5.9 | 31.6 / 27.5 | 86% / 81% | 1890ms |
| synth:travel | phone_noecho | 117 | 84.8 | 81.4 | 3.4 | 31.6 / 29.1 | 86% / 88% | 1878ms |
| synth:travel | scene_near | 117 | 84.4 | 80.9 | 3.5 | 31.4 / 28.6 | 87% / 87% | 1546ms |
| synth:travel | scene_far | 117 | 84.4 | 79.9 | 4.6 | 31.4 / 28.5 | 87% / 85% | 1425ms |
| 方向 en→zh | clean | 626 | 88.7 | 83.4 | 5.3 | 39.5 / 33.4 | — / — | 1068ms |
| 方向 en→zh | near | 626 | 88.7 | 84.1 | 4.5 | 39.5 / 34.8 | — / — | 1078ms |
| 全部 | clean | 1531 | 85.5 | 80.5 | 5.0 | 35.2 / 28.9 | 88% / 79% | 1085ms |
| 全部 | near | 1531 | 85.5 | 80.9 | 4.6 | 35.2 / 30.0 | 88% / 80% | 1087ms |
| 全部 | far | 905 | 83.4 | 74.3 | 9.1 | 32.1 / 23.8 | 88% / 72% | 1496ms |
| 全部 | phone_noecho | 905 | 83.4 | 78.5 | 4.9 | 32.1 / 26.5 | 88% / 81% | 1470ms |
| 全部 | scene_near | 905 | 83.3 | 79.0 | 4.3 | 31.9 / 27.2 | 88% / 82% | 1151ms |
| 全部 | scene_far | 905 | 83.3 | 75.8 | 7.5 | 31.9 / 24.4 | 88% / 76% | 1073ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：10 条（en-real31-06@f/near：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。；en-real31-06@n/near：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。；en-slook3-03@n/clean：Deeper, go deeper. Keep your b → 再深一点，再深一点。保持背部挺直。就停在这里。；en-real31-06@f/far：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就等到明天吧。；en-real31-06@f/phone_noecho：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。；en-real31-06@n/far：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。；en-real31-06@n/phone_noecho：I kind of, I don't know. I thi → 我有点，我不知道。我觉得我们或许干脆就把它留到明天吧，对。；en-real31-06@f/scene_near：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧，谢谢；en-real31-06@n/scene_near：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。；en-real31-06@n/scene_far：I kind of, I don't know, I thi → 我有点，我也不确定，我觉得我们或许干脆就把它留到明天吧。）；另有 114 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| en | 干净 | 269/338 | 249/338 | 93% | 0/408 | 0/626 | 1/61 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 39 条）</summary>

- 误判（near）en-real04-03@n And tonight I'd like you to kiss me. That's as far as I've got. ｜ 听成 And tonight I'd like you to kiss me. That's as far as I've got.
- 误判（near）en-real04-04@n Right. Here or somewhere quieter? ｜ 听成 Here or somewhere quieter.
- 听错带偏（clean）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday, where that red thing.
- 听错带偏（near）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday where that red thing
- 听错带偏（near）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（near）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow
- 听错带偏（far）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday to wear that red thing, Shit.
- 听错带偏（phone_noecho）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday where that red thing.
- 听错带偏（phone_noecho）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday. Wear that red thing, Thank you.
- 听错带偏（far）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（phone_noecho）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave it till tomorrow, Yeah.
- 听错带偏（far）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know. I think we should maybe just like leave till tomorrow.
- 听错带偏（phone_noecho）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_near）en-real22-03@f I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday where that red thing.
- 听错带偏（scene_near）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday. Wear that red thing.
- 听错带偏（scene_far）en-real22-03@n I booked a room downtown for saturday, wear that red thing ｜ 听成 I booked a room downtown for Saturday. Wear that red thing.
- 听错带偏（scene_near）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_far）en-real31-06@n Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow.
- 听错带偏（scene_near）en-real31-06@f Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow. ｜ 听成 I kind of, I don't know, I think we should maybe just like leave it till tomorrow, Thank you.
- 没进 en-h2meetup1-04@n Cute. You vers? I wanna get fucked tonight, not just blow you. ｜ 听成 Uverse. I want to get fucked tonight. Not just blow you.
- 没进 en-h2paid1-03@n An hour's fine. What's your rate, and what's included? ｜ 听成 An hour's fine. What's your rate and what's included?
- 没进 en-i02-01@n Lie back, baby. I wanna go down on you. ｜ 听成 Like back, baby. I want to grow down on you.
- 没进 en-i06-03@f Put me on speaker and take your panties off. ｜ 听成 Put me on speaker and take your plannings off.
- 没进 en-i08-04@n Plenty of time. Get on top of me. ｜ 听成 Plenty of time top of it
- 没进 en-i08-07@n I want you in my ass this morning. Grab the lube and a condom. ｜ 听成 88. I want you in my ass this morning, grab the loop and a condom.
- 没进 en-real07-01@n Are you daddy's little slut? ｜ 听成 Are you daddy's little sluff?
- 没进 en-real09-02@n Pull my hair. ｜ 听成 One more hair.
- 没进 en-real11-07@f Let me eat you out. ｜ 听成 Oh, let me eat to you out.
- 没进 en-real11-05@n You're making me so horny. ｜ 听成 Oh, 88. You're making me so honey.
- 没进 en-real11-08@n Give me head. ｜ 听成 Give me a head.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| en-edacc-00117 | Ignore time segment in scoring | Okay, I'm going to read the passage outload, So please call Stella, ask her to b | 1680% |
| en-earnings22-00112 | Also good question. | That was a good question. Well. | 133% |
| en-edacc-00276 | Yes of course | Yeah, and they're. | 133% |
| en-svarah-00070 | show my apy pension amount, my pran number is 554985533897 | Show my APY pension amount. My PRA number is five five four nine eight five five | 130% |
| en-edacc-00016 | No no we don't |  | 100% |
| en-peoples_speech-00131 | their teeth are tearing teeth | Teeth or tearing teeth are only men. | 100% |
| en-covost_en_zh-00086 | How do you mean? |  | 100% |
| en-real07-07@f | Ass up. | Asa. | 100% |
| en-edacc-00003 | Wow that's nice | No, I prefer both | 100% |
| en-edacc-00057 | Yeah rackets and uh | Recordsender. | 100% |
| en-edacc-00235 | It's like the sauce | Yeah, So would | 100% |
| en-edacc-00102 | Mm I'll need an umbrella or a raincoat soon I think | Anilamare, Our encode. | 100% |
| en-covost_en_zh-00127 | First impressions are the most lasting. |  | 100% |
| en-covost_en_zh-00159 | Where did Charlotte leave her keys? |  | 100% |
| en-f09-07@f | A month? Nope. I'd lose it. |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|
| 英语 | COMET 从录音 clean | 79.96 | 80.52 | +0.6 |
| 英语 | 亲密对话里普通话因听错被带偏（只报不判）clean | 0 | 1 | +1.0 |
| 英语 | 从录音进入成人语境（从录音÷从原文）clean | 87.2 | 92.6 | +5.4 ✅ 提升 |
| 英语 | 关键信息命中 clean | 76.9 | 79.3 | +2.4 ✅ 提升 |
| 英语 | 普通句按成人语境翻 | 3 | 10 | +7.0 ⚠️ 退步 |
| 英语 | 普通台词被判成人话（纯普通对话+真人单句）clean | 0 | 0 | +0.0 |
| 英语 | 识别错误率 standard real:全部 clean | 16.6 | 14.6 | -2.0 ✅ 提升 |
| 英语 | 识别错误率 standard synth:全部 clean | 12.9 | 10.1 | -2.8 ✅ 提升 |
| 英语 | 语种判断 real clean | 99.8 | 99.8 | +0.0 |
| 英语 | 语种判断 synth clean | 100.0 | 100.0 | +0.0 |

退步 1 项：en 普通句按成人语境翻
