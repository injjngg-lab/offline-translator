# 中英夹杂在“中文 + 英语”自动模式下的语种判断（CS-Dialogue 测试集，SenseVoice + App pick_lang）

每格 = 判成中文的比例 %（句数）· SenseVoice 混合错误率 %（汉字按字、英文按词）。
native_en = 英语母语者真人录音（对照，判成中文就是错）；zh = 只有中文，mix = 中文为主夹英文词（重点），en = 英文为主（判成英语才对），short = 两个字/词以内的应答（嗯、哦、对、OK）。

| 类别 | clean | phone | noisy |
|---|---|---|---|
| zh | — | — | — |
| mix | — | — | — |
| en | — | — | — |
| short | — | — | — |
| native_en | 0.2（500）· 0.0 | 0.0（500）· 0.0 | 0.6（500）· 0.0 |

## 中文为主却判成英语的例子（clean / phone）

（没有）

## SenseVoice 标签分布（clean）

native_en:<|en|> 497, native_en:<|ko|> 2, native_en:<|zh|> 1
