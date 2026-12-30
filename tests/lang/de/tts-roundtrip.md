# 德语朗读回听（54 句：日常/旅行/播报 39、亲密 9、带数字 6；2 线程 CPU）

回听错误率 = 合成语音交给 Parakeet TDT 0.6B v3 识别回来、和原文比的词错误率（两边数字都写成词；越低越清楚）。

| 念法 | 回听错误率 | 其中带数字句 | 其中亲密句 | 每句耗时 s | 实时率 |
|---|---|---|---|---|---|
| Supertonic 3 原样念 | 5.9% | 28.6% | 1.1% | 1.02 | 0.216 |
| Supertonic 3 + 数字先写成词 | 4.2% | 9.5% | 1.1% | 1.00 | 0.211 |

## 带数字的句子识别回来的样子

**Supertonic 3 原样念**

- Der Flug LH728 nach Shanghai startet um 7:40 Uhr von Terminal 2. → Der Flug LH 727 nach Shanghai startet um 47, Uvon Terminal 2.
- Das macht 12,50 €, zahlen Sie mit Karte? → Das macht 12,50. Zahlen Sie mit Karte.
- Wir treffen uns am 15. März um 18:30 Uhr am Ausgang 3. → Wir treffen uns am 15. März um 18.30 Uhr Uhr am Ausgang 3.
- Ich habe seit 2 Tagen 38,5 Fieber. → Ich habe seit zwei Tagen als Deitrumpf Fieber.
- Zimmer 407 kostet 120 Euro pro Nacht. → Zimmer Firus A7 kostet 22 Euro pro Nacht.
- Es sind 1.250 Leute da und 80 % sind schon angekommen. → Es sind 1,52 Leute da und 80% sind schon angekommen.

**Supertonic 3 + 数字先写成词**

- Der Flug LH728 nach Shanghai startet um 7:40 Uhr von Terminal 2. → Der Flug LH 728 nach Shanghai startet um 7.40 Uhr von Terminal 2.
- Das macht 12,50 €, zahlen Sie mit Karte? → Das macht 12,50 Euro. Zahlen Sie mit Karte?
- Wir treffen uns am 15. März um 18:30 Uhr am Ausgang 3. → Wir treffen uns am 15. März um 18.30 Uhr am Ausgang 3.
- Ich habe seit 2 Tagen 38,5 Fieber. → Ich habe seit zwei Tagen 38,5 Fieber.
- Zimmer 407 kostet 120 Euro pro Nacht. → Zimmer 407 kostet 120 Euro pro Nacht.
- Es sind 1.250 Leute da und 80 % sind schon angekommen. → Es sind 1250 Leute da und 80% sind schon angekommen.

