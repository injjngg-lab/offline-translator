# 法语朗读回听（54 句：日常/旅行/播报 39、亲密 9、带数字 6；2 线程 CPU）

回听错误率 = 合成语音交给 Parakeet TDT 0.6B v3 识别回来、和原文比的词错误率（两边数字都写成词；越低越清楚）。

| 念法 | 回听错误率 | 其中带数字句 | 其中亲密句 | 每句耗时 s | 实时率 |
|---|---|---|---|---|---|
| Supertonic 3 原样念 | 8.4% | 23.4% | 2.1% | 1.00 | 0.227 |
| Supertonic 3 + 数字先写成词 | 6.1% | 10.4% | 4.2% | 0.97 | 0.219 |

## 带数字的句子识别回来的样子

**Supertonic 3 原样念**

- Le vol AF128 pour Shanghai part à 7:40 du terminal 2E. → Le vol AF-128 pour Shanghai part a 7 forum du terminal 2E.
- Ça fait 12,50 €, vous payez par carte ? → Ça fait 120 cents, vous payez par carte.
- Rendez-vous le 15 mars à 18h30 devant la sortie 3. → Rendez-vous le 15 mars à 18h30 devant la sortie 3.
- J'ai 38,5 de fièvre depuis 2 jours. → J'ai 385 de fièvre depuis deux jours.
- La chambre 407 coûte 120 euros la nuit. → La chambre K 167 coûte 120 euros la nuit.
- Il y a 1 250 personnes et 80 % sont déjà arrivées. → Il y a une douceur 150 personnes et quelqu'un pourcent sont déjà arrivées.

**Supertonic 3 + 数字先写成词**

- Le vol AF128 pour Shanghai part à 7:40 du terminal 2E. → Le vol F 128 pour Shanghai Pad a 7h42 terminal 2.
- Ça fait 12,50 €, vous payez par carte ? → Ça fait 12,50 euros, vous payez par carte.
- Rendez-vous le 15 mars à 18h30 devant la sortie 3. → Rendez-vous le 15 mars à 18h30 devant la sortie 3.
- J'ai 38,5 de fièvre depuis 2 jours. → J'ai 38,5 de fièvre depuis deux jours.
- La chambre 407 coûte 120 euros la nuit. → La chambre 407 coûte 120 euros la nuit.
- Il y a 1 250 personnes et 80 % sont déjà arrivées. → Il y a 1250 personnes et 80% sont déjà arrivés.

