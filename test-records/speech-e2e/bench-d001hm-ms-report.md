# 整链路测试报告（真人录音为主 + 合成补缺，按 App 方式识别 + 翻译）

- 条件：clean = 原样；phone = 另一台手机外放 + 房间混响 + 真实餐厅/室内底噪（SNR 15–22 dB）+ App 朗读回声残留；noisy = 真实噪声/背景声库（餐厅、街道、公交地铁、音乐电视、风雨、室内、人群嘈杂）× 信噪比 20/10/5/0 dB 按句轮换，近/远场混响。点名才跑的卧室三种：close = 贴着手机小声说（低频抬高、喷麦、呼吸声、话筒底噪）；muffled = 被窝里（高频被布料吃掉、发闷、呼吸和被子窸窣声）；room = 合成音套上同语种真人录音的话筒音色、底噪和房间混响；whisper = 贴着手机气声耳语（LPC 包络 + 噪声激励的伪耳语、共振峰上移、低频削掉、呼吸声和话筒底噪）。
- 参考等级：A = 人工转写 + 人工平行译文（翻译只用这一档打分）；B = 人工转写；C = 弱参考（字幕对齐/众包/来源不明）；S = 合成补缺台词。
- 识别错误率：中日韩泰按字、英越印地马来按词（去标点、不分大小写；数字写法不同也算错，所以带数字多的语料偏高）。整句漏 = 整句一个字都没识别出来。
- 语种判断：自动模式下（对方语言 + 中文；中文测试用中文 + 英语）App 判断的说话语种是否正确。
- 整链路：COMET（wmt22-comet-da）/chrF；“从原文”= 把正确原文喂给翻译，“从录音”= 把识别结果喂给翻译，差值就是识别造成的损失。真人语料只有 A 档进翻译打分；合成台词用我们写的中文参考（S 档，只作参考）。

## 马来语（ms）

### 只有噪声时乱出字（没人说话的噪声录音，每段 8 秒；越低越好）

| 档位 | 段数 | 切出说话段的 | 出字的段 | 出字比例 | 总字数 | 餐厅人声 | 街道车流 | 公交地铁 | 音乐电视 | 风声雨声 | 室内底噪 | 人群嘈杂 | 旁边有人说话 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 快速档 | 141 | 101 | 3 | 2.1% | 229 | 0/16 | 0/25 | 0/25 | 3/25 | 0/25 | 0/25 | — | — |

音乐电视类里背景常有真人在说话，那一栏出字不全是编出来的；其余几类出字基本都是乱编。

乱出的字举例：A balloons properties includin；Even no one pressed with time ；They dropped a bomb, they drop

### 识别（标准档：ms-scicom）

| 来源 | 句数 | clean 错误率（删/插/替，整句漏） | phone 错误率（删/插/替，整句漏） | noisy 错误率（删/插/替，整句漏） |
|---|---|---|---|---|
| real:fleurs | 749 | 10.7（1.7/0.8/8.2，0.0%） | 30.2（8.6/3.2/18.5，2.3%） | 47.4（26.2/1.4/19.7，13.5%） |
| real:malay_conv | 800 | 24.6（9.0/2.0/13.7，2.1%） | 45.9（23.1/2.9/20.0，16.9%） | 60.5（42.0/1.2/17.3，36.1%） |
| synth:daily | 82 | 25.3（8.9/1.4/15.0，0.0%） | 38.2（14.0/2.4/21.9，2.4%） | 51.1（26.1/1.3/23.7，9.8%） |
| synth:date | 44 | 14.4（3.8/0.8/9.8，0.0%） | 29.2（10.4/2.6/16.2，2.3%） | 45.6（30.0/1.0/14.6，13.6%） |
| synth:fast | 149 | 25.6（9.2/0.9/15.6，1.3%） | 43.4（18.7/2.0/22.7，7.4%） | 52.9（32.6/1.1/19.2，20.8%） |
| synth:intimate | 121 | 21.5（6.6/0.3/14.7，0.0%） | 41.1（14.9/2.0/24.2，3.3%） | 53.6（27.9/1.0/24.7，16.5%） |
| synth:travel | 153 | 27.1（10.6/0.6/15.8，0.0%） | 43.4（18.7/1.3/23.4，4.6%） | 57.3（35.0/0.5/21.8，14.4%） |
| real:全部 | 1549 | 15.2（4.1/1.2/10.0，1.1%） | 35.3（13.3/3.1/19.0，9.8%） | 51.6（31.4/1.3/18.9，25.2%） |
| synth:全部 | 549 | 24.5（8.7/0.8/15.0，0.4%） | 41.2（16.7/1.9/22.6，4.6%） | 53.6（31.3/0.9/21.4，15.8%） |
| 全部 | 2098 | 17.6（5.2/1.1/11.3，0.9%） | 36.8（14.2/2.8/19.9，8.4%） | 52.1（31.3/1.2/19.5，22.7%） |

实时率 0.054（CI CPU）。

| 参考等级 | 句数 | clean | phone | noisy |
|---|---|---|---|---|
| A 人工转写+人工译文 | 749 | 10.7 | 30.2 | 47.4 |
| B 人工转写 | 800 | 24.6 | 45.9 | 60.5 |
| S 合成台词 | 549 | 24.5 | 41.2 | 53.6 |

噪声类别 × 信噪比（noisy，真人+合成，错误率 %，括号内句数）：

| 噪声 | 20 dB | 10 dB | 5 dB | 0 dB | 合计 |
|---|---|---|---|---|---|
| 餐厅人声 | 33.6（75） | 49.0（73） | 72.7（87） | 89.1（74） | 62.1（309） |
| 街道车流 | 33.8（79） | 44.0（82） | 52.7（78） | 66.2（67） | 47.7（306） |
| 公交地铁 | 32.6（63） | 38.6（92） | 41.8（58） | 58.2（85） | 43.6（298） |
| 音乐电视 | 38.2（74） | 50.4（57） | 62.2（80） | 96.8（79） | 62.2（290） |
| 风声雨声 | 26.8（73） | 39.4（73） | 45.7（92） | 57.7（84） | 43.0（322） |
| 室内底噪 | 38.2（87） | 33.9（62） | 49.0（68） | 59.0（70） | 45.5（287） |
| 人群嘈杂 | 34.3（65） | 50.2（83） | 76.7（70） | 92.6（68） | 62.4（286） |
| 全部 | 34.0 | 43.5 | 57.7 | 73.1 | 52.1 |

### 自动模式语种判断（对方语言 vs 中文）

| 来源 | clean | phone | noisy |
|---|---|---|---|
| real | 99.1%（14 句判错） | 99.2%（12 句判错） | 98.3%（26 句判错） |
| synth | 99.6%（2 句判错） | 100.0%（0 句判错） | 99.1%（5 句判错） |

关键信息词识别出来的比例（合成台词，标准档）：clean 62.4%，phone 43.1%，noisy 32.4%

### 整链路翻译（标准档识别 + Hy-MT3-1.8B）

| 来源 | 条件 | 句数 | COMET 从原文 | COMET 从录音 | 识别损失 | chrF 从原文 / 从录音 | 关键信息命中 从原文 / 从录音 | 每句翻译耗时 |
|---|---|---|---|---|---|---|---|---|
| real:fleurs | clean | 336 | 87.1 | 82.7 | 4.3 | 31.8 / 26.3 | — / — | 365ms |
| real:fleurs | phone | 336 | 87.1 | 72.8 | 14.3 | 31.8 / 19.4 | — / — | 349ms |
| real:fleurs | noisy | 336 | 87.1 | 63.7 | 23.4 | 31.8 / 14.5 | — / — | 338ms |
| synth:daily | clean | 82 | 83.7 | 76.0 | 7.6 | 21.1 / 16.9 | 81% / 72% | 330ms |
| synth:daily | phone | 82 | 83.7 | 67.2 | 16.5 | 21.1 / 13.7 | 81% / 54% | 330ms |
| synth:daily | noisy | 82 | 83.7 | 60.7 | 23.0 | 21.1 / 10.5 | 81% / 43% | 330ms |
| synth:date | clean | 44 | 89.6 | 82.9 | 6.7 | 30.2 / 21.2 | 93% / 76% | 330ms |
| synth:date | phone | 44 | 89.6 | 72.7 | 16.9 | 30.2 / 16.9 | 93% / 53% | 372ms |
| synth:date | noisy | 44 | 89.6 | 66.4 | 23.2 | 30.2 / 14.1 | 93% / 40% | 330ms |
| synth:fast | clean | 149 | 81.9 | 73.0 | 8.9 | 20.7 / 14.2 | 82% / 67% | 427ms |
| synth:fast | phone | 149 | 81.9 | 63.1 | 18.7 | 20.7 / 10.4 | 82% / 46% | 366ms |
| synth:fast | noisy | 149 | 81.9 | 58.6 | 23.3 | 20.7 / 8.2 | 82% / 34% | 373ms |
| synth:intimate | clean | 121 | 79.4 | 69.2 | 10.2 | 23.2 / 13.8 | 80% / 63% | 1058ms |
| synth:intimate | phone | 121 | 79.4 | 58.3 | 21.2 | 23.2 / 9.2 | 80% / 36% | 812ms |
| synth:intimate | noisy | 121 | 79.4 | 53.2 | 26.2 | 23.2 / 8.0 | 80% / 29% | 618ms |
| synth:travel | clean | 153 | 82.4 | 74.5 | 7.9 | 23.2 / 16.8 | 80% / 62% | 330ms |
| synth:travel | phone | 153 | 82.4 | 65.0 | 17.3 | 23.2 / 13.2 | 80% / 51% | 330ms |
| synth:travel | noisy | 153 | 82.4 | 57.9 | 24.5 | 23.2 / 10.3 | 80% / 34% | 417ms |
| 方向 ms→zh | clean | 336 | 87.1 | 82.7 | 4.3 | 31.8 / 26.3 | — / — | 365ms |
| 方向 ms→zh | phone | 336 | 87.1 | 72.8 | 14.3 | 31.8 / 19.4 | — / — | 349ms |
| 方向 ms→zh | noisy | 336 | 87.1 | 63.7 | 23.4 | 31.8 / 14.5 | — / — | 338ms |
| 全部 | clean | 885 | 84.2 | 77.2 | 6.9 | 26.2 / 19.8 | 81% / 66% | 459ms |
| 全部 | phone | 885 | 84.2 | 67.3 | 16.8 | 26.2 / 14.8 | 81% / 47% | 412ms |
| 全部 | noisy | 885 | 84.2 | 60.2 | 23.9 | 26.2 / 11.5 | 81% / 35% | 392ms |

普通句（约会/旅行/日常）因识别错误被按成人语境翻的：6 条（ms-r01-07@f/phone：So awak geng teh, saya geng ko → 所以你是喝茶派，我是咖啡派，我们看看能不能好紧。；ms-t08-03@n/noisy：Dah enam tujuh kali kot. Munta → 大概已经六七次了吧。呕吐是必然的，但感觉像是发高烧，主人。；ms-t08-04@n/noisy：Tersalah makan la tu. Ubat ni  → 就是吃错了嘛。这种药要吃两个蛋蛋，一天三次饭后服用，这个是O；ms-t08-05@n/noisy：Saya alertikan ubat ni ok. → 我提醒一下，这个药没问题。；ms-t08-06@n/noisy：Tapi kalau esok kita tak boleh → 不过要是明天我们也去不了，那就没法开那个祭拜了。；ms-t08-07@n/noisy：Semua sekali berapa? → 全部快餐多少钱？）；另有 0 条是同一段对话前面有亲密话、按规则沿用亲密语境（正确原文也一样）。

### 从录音进入成人语境（识别结果按 App 规则逐句模拟）

从原文 = 正确文字能进成人语境的亲密台词；从录音 = 识别出来的字还能进的；从录音÷从原文越高越好。纯普通对话、真人单句被判成人话必须是 0；亲密对话里的普通话只数“从原文不算、因为听错才算”的。

| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| ms | 干净 | 60/121 | 47/121 | 78% | 6/428 | 5/336 | 0/0 |
| ms | 外放 | 60/121 | 33/121 | 55% | 3/428 | 3/336 | 0/0 |
| ms | 嘈杂 | 60/121 | 16/121 | 27% | 7/428 | 1/336 | 0/0 |

<details><summary>被误判/带偏的普通话，和从原文能进、从录音没进的亲密台词（干净条件）（前 30 条，共 42 条）</summary>

- 误判（clean）ms-fleurs-00022 Kongres mula membiayai inisiatif bahan lucah dalam tahun fiskal 2005 dan menyatakan bahawa FBI mesti menugaskan 10 ejen terhadap pornografi dewasa. ｜ 听成 Kongres mula membiayai inisiatif bahan lucah dalam tahun fiskal 2005 dan menyatakan bahawa, FBI mesti menugaskan 10 ejen terhadap pornografi dewasa.
- 误判（phone）ms-fleurs-00022 Kongres mula membiayai inisiatif bahan lucah dalam tahun fiskal 2005 dan menyatakan bahawa FBI mesti menugaskan 10 ejen terhadap pornografi dewasa. ｜ 听成 Kongres mula membiayai inisiatif bahan lucah dalam tahun fiskal 2005 dan menyatakan bahawa FBI mesti menugaskan 10 ejen terhadap, Pornografi dewasa.
- 误判（noisy）ms-fleurs-00022 Kongres mula membiayai inisiatif bahan lucah dalam tahun fiskal 2005 dan menyatakan bahawa FBI mesti menugaskan 10 ejen terhadap pornografi dewasa. ｜ 听成 Kongres mula membiayai inisiatif bahan lucah dalam Tahun fiskal 2005 dan menyatakan bahawa, FPI mesti menukar 10 ejen terhadap program grafi dewasa.
- 误判（clean）ms-fleurs-00037 Oliver Sacks, dalam kertas kerjanya Presiden Berucap, menunjukkan bagaimana orang-orang yang tidak dapat memahami pertuturan kerana kerosakan otak namun dapat menilai keikhlasan dengan tepat. ｜ 听成 Oliver Sex, dalam kertas kerjanya presiden berucap, menunjukkan bagaimana orang-orang yang tidak dapat memahami pertuturan kerana kerosakan otak, Namun dapat menilai keikhlasan dengan tepat.
- 误判（phone）ms-fleurs-00037 Oliver Sacks, dalam kertas kerjanya Presiden Berucap, menunjukkan bagaimana orang-orang yang tidak dapat memahami pertuturan kerana kerosakan otak namun dapat menilai keikhlasan dengan tepat. ｜ 听成 Oliver Sex, dalam kertas terjun yang presiden berucap, menunjukkan bagaimana orang-orang yang tidak dapat memahami pertuturan kerana kerosakan otak, Namun dapat menilai keikhlasan dengan cepat.
- 误判（clean）ms-fleurs-00049 Sebagai contoh, imej yang paling biasa dalam format fortografi di dunia ilh 35mm, yang bersamaan dengan saiz dominan filem pada hujung era filem analog. ｜ 听成 Sebagai contoh, imej yang paling biasa dalam format fotografi di dunia ialah 35mm, yang bersamaan dengan saiz dominan filem pada hujung era filem analog.
- 误判（phone）ms-fleurs-00049 Sebagai contoh, imej yang paling biasa dalam format fortografi di dunia ilh 35mm, yang bersamaan dengan saiz dominan filem pada hujung era filem analog. ｜ 听成 Sebagai contoh, imej yang paling biasa dalam format fotografi di dunia ialah 35mm, Yang bersamaan dengan saiz dominan film pada hujung era film analy.
- 误判（clean）ms-fleurs-00208 Penyakit tersebut dibawa babi, yang kemudian berpindah ke manusia melalui nyamuk. ｜ 听成 Penyakit tersebut dibawa babi, yang kemudian berpindah ke manusia melalui nyamuk.
- 误判（clean）ms-fleurs-00470 Senator semasa dan Wanita Pertama Argentina Cristina Fernandez de Kirchner mengumumkan pencalonannya sebagai presiden petang semalam di La Plata, sebuah kota 50 kilometer (31 batu) dari Buenos Aires. ｜ 听成 Senator semasa dan wanita pertama Argentina, Christiana Fernandez Dick Christian mengumumkan pencalonannya sebagai presiden petang semalam di Laplanta, Sebuah kota 50 km batu dari Buenos Iris.
- 误判（clean）ms-f05-07@f Ansuran motor, dah dua bulan tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pulak tu, malu gila babi. ｜ 听成 Ansuran motor dah dua bulan tak bayar orang bank call hari-hari semalam siap datang rumah lagi, depan mak aku pula tu malu gila babi.
- 误判（clean）ms-f05-08@f Yelah, aku transfer jap lagi. Tapi dua puluh lima tu dua puluh lima eh, bukan dua puluh enam. ｜ 听成 Yelah, aku transfer jap lagi, tapi 25 tu 25 eh, bukan 26.
- 误判（clean）ms-f05-07@vf Ansuran motor, dah dua bulan tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pulak tu, malu gila babi. ｜ 听成 Ansuran motor dah, dua bulan tak bayar, semalam siap datang rumah lagi, depan mak aku pula tu malu gila babi.
- 误判（clean）ms-f05-08@vf Yelah, aku transfer jap lagi. Tapi dua puluh lima tu dua puluh lima eh, bukan dua puluh enam. ｜ 听成 Yelah, aku transfer jap lagi, tapi 25 tu 25 eh, bukan 26.
- 误判（phone）ms-f05-07@vf Ansuran motor, dah dua bulan tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pulak tu, malu gila babi. ｜ 听成 Insuran motor dah dua bulan tak bayar, semalam slot datang rumah lagi. Depan mak aku pula tu malu gila babi.
- 误判（phone）ms-f05-08@vf Yelah, aku transfer jap lagi. Tapi dua puluh lima tu dua puluh lima eh, bukan dua puluh enam. ｜ 听成 Yelah, aku transfer jap lagi, tapi 25 tu 25 eh 26 mata.
- 误判（clean）ms-f05-07@n Ansuran motor, dah dua bulan tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pulak tu, malu gila babi. ｜ 听成 Ansuran motor dah dua bulan tak bayar, orang bengkol hari-hari, semalam siap datang rumah lagi, depan mak aku pula tu, malu gila babi.
- 误判（clean）ms-f05-08@n Yelah, aku transfer jap lagi. Tapi dua puluh lima tu dua puluh lima eh, bukan dua puluh enam. ｜ 听成 Yelah, aku transfer jap lagi, tapi 25 tu 25 eh bukan 26.
- 误判（noisy）ms-f05-07@n Ansuran motor, dah dua bulan tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pulak tu, malu gila babi. ｜ 听成 Ansuran motor dah dua orang tak bayar, orang bank call hari-hari, semalam siap datang rumah lagi, depan mak aku pula tu, malu gila babi.
- 误判（noisy）ms-f05-08@n Yelah, aku transfer jap lagi. Tapi dua puluh lima tu dua puluh lima eh, bukan dua puluh enam. ｜ 听成 Yelah, aku transfer jap lagi. Tapi 25 tu 25 eh, bukan 26.
- 误判（phone）ms-r01-07@f Mesti ada. So awak geng teh, saya geng kopi... kita tengok lah boleh ngam ke tak. ｜ 听成 So awak geng teh, saya geng kopi kita tengoklah boleh ngam ketat.
- 误判（noisy）ms-t08-03@n Dah enam tujuh kali kot. Muntah takde, tapi rasa macam nak demam, badan lemah je. ｜ 听成 Dah enam tujuh kali kot. Muntah takdir tapi rasa macam nan demam badan dom.
- 误判（noisy）ms-t08-04@n Tersalah makan lah tu. Ubat ni makan dua biji, tiga kali sehari lepas makan. Yang ni ORS, bancuh dengan segelas air, minum tiap kali lepas ke tandas. ｜ 听成 Tersalah makan la tu. Ubat ni makan dua biji, tiga kali sehari lepas makan, yang ni OS bancu dengan segeles air, Minum tiap kali lepas ke tandas.
- 误判（noisy）ms-t08-05@n Saya alergi penisilin, ubat ni okey ke? ｜ 听成 Saya alertikan ubat ni ok.
- 误判（noisy）ms-t08-06@n Okey, yang ni takde penisilin. Tapi kalau esok tak baik jugak, pergi klinik ya. Klinik sebelah ni bukak sampai pukul sepuluh malam. ｜ 听成 Tapi kalau esok kita tak boleh juga pergi buka sembah tu.
- 误判（noisy）ms-t08-07@n Okey. Semua sekali berapa? ｜ 听成 Semua sekali berapa?
- 没进 ms-i03-07@n Sori sori... ahh, jap jap, I nak pancut dah ni. ｜ 听成 Sorry, sorry, ah jap jap inap pancut dah ni.
- 没进 ms-i04-02@n Baik puan. Fuhh, cantiknya view... tetek you bergoyang macam tu I boleh mati tau. ｜ 听成 Baik puan, Fuh cantiknya Fiu. Tetap you bergoyang macam tu I boleh mati tahu.
- 没进 ms-i04-03@n Pegang lah... ramas, ramas kuat sikit, hisap puting I. ｜ 听成 Peganglah, ramasramas kuat sikit hisap putih ini.
- 没进 ms-i05-03@f Aduh, you nak bunuh I ke. Dah empat hari tak sentuh you, rindu gila, stim teruk ni. ｜ 听成 Aduh, you nak bunuh ikh. Dah empat hari tak sentuh you steam teruk.
- 没进 ms-i07-02@f Haha, tiga kali sayang klimaks malam ni. Abang kira tau. ｜ 听成 Haha, tiga kali saya kelimax malam ni, abang kena tahu.

</details>

<details><summary>识别最差的 15 句（标准档，clean）</summary>

| id | 原文 | 识别 | 错误率 |
|---|---|---|---|
| ms-malay_conv-00195 | tapikan sekarangkan kan sekarangkan banyak penyakitkan | Tapi kan sekarang kan, kan sekarang kan banyak penyakit kan? | 133% |
| ms-malay_conv-00008 | ah ya ah |  | 100% |
| ms-malay_conv-00080 | okay okay okay ah | Ok ok herm。 | 100% |
| ms-malay_conv-00146 | nak lagi yang kita ada sekarang doktor tu |  | 100% |
| ms-malay_conv-00208 | suhu aku tiga tujuh | Suha ke 37. | 100% |
| ms-malay_conv-00263 | yang ramai orang lah cuti |  | 100% |
| ms-malay_conv-00417 | mi rebus daging | Mirrabow staging. | 100% |
| ms-malay_conv-00487 | wow sedap nya | Oh sedapnya. | 100% |
| ms-malay_conv-00526 | suhu aku tiga tujuh | Suha pukul 37. | 100% |
| ms-malay_conv-00531 | eh ah bangsa |  | 100% |
| ms-malay_conv-00660 | ah ah dosa dosai | Do。 | 100% |
| ms-malay_conv-00665 | pentingkan diri sendiri | Pentingkan diri sendiri tau, betul la. | 100% |
| ms-malay_conv-00705 | ha ah weh |  | 100% |
| ms-malay_conv-00785 | oh ha ah |  | 100% |
| ms-f08-03@vf | Apasal? |  | 100% |

</details>


## 与基线对比（tests/speech_e2e/baseline.json）

| 语言 | 指标 | 基线 | 这次 | 变化 |
|---|---|---|---|---|

退步 0 项。
