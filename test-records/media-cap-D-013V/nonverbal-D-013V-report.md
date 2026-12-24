# 实时字幕：没有内容的声音会不会出字幕

数据 OpenSLR 99（只取成年说话人），流程同 App 字幕：说话检测 → 识别 → 去填充词 → isNoise。
“检测”= 说话检测认成有人说话（会去识别）；“识别出字”= 滤之前有文字；“误出字幕”= 滤之后仍会出一行并送翻译（越低越好）。

| 语言 | 声音 | 条数 | 检测 | 识别出字 | 误出字幕 |
|---|---|---|---|---|---|
| en | panting | 35 | 74% | 6% | 0% |
| en | moaning | 41 | 95% | 78% | 5% |
| en | screaming | 43 | 35% | 19% | 9% |
| en | sighing | 45 | 58% | 24% | 7% |
| en | crying | 24 | 100% | 38% | 0% |
| en | laughing | 21 | 86% | 19% | 0% |
| en | yawning | 39 | 79% | 56% | 0% |
| en | coughing | 45 | 42% | 13% | 7% |
| en | throat-clearing | 46 | 89% | 43% | 7% |
| en | sneezing | 44 | 82% | 39% | 36% |
| en | nose-blowing | 41 | 59% | 17% | 7% |
| **en** | **合计** | 424 | 71% | 33% | **8%** |
| zh | panting | 35 | 74% | 74% | 0% |
| zh | moaning | 41 | 95% | 95% | 15% |
| zh | screaming | 43 | 35% | 35% | 9% |
| zh | sighing | 45 | 58% | 58% | 9% |
| zh | crying | 24 | 100% | 100% | 12% |
| zh | laughing | 21 | 86% | 86% | 5% |
| zh | yawning | 39 | 79% | 79% | 8% |
| zh | coughing | 45 | 42% | 42% | 9% |
| zh | throat-clearing | 46 | 89% | 89% | 0% |
| zh | sneezing | 44 | 82% | 82% | 32% |
| zh | nose-blowing | 41 | 59% | 59% | 7% |
| **zh** | **合计** | 424 | 71% | 71% | **10%** |
| ja | panting | 35 | 74% | 57% | 6% |
| ja | moaning | 41 | 95% | 78% | 44% |
| ja | screaming | 43 | 35% | 28% | 12% |
| ja | sighing | 45 | 58% | 29% | 13% |
| ja | crying | 24 | 100% | 62% | 29% |
| ja | laughing | 21 | 86% | 86% | 0% |
| ja | yawning | 39 | 79% | 64% | 15% |
| ja | coughing | 45 | 42% | 33% | 11% |
| ja | throat-clearing | 46 | 89% | 74% | 28% |
| ja | sneezing | 44 | 82% | 52% | 39% |
| ja | nose-blowing | 41 | 59% | 22% | 7% |
| **ja** | **合计** | 424 | 71% | 51% | **19%** |

## 误出字幕的样子（每语言前 30 条）

- en：moaning→“Mhm.”；moaning→“Mhm.”；screaming→“Wow!”；screaming→“Yeah.”；screaming→“Yeah.”；screaming→“Yeah.”；sighing→“Hey.”；sighing→“Yeah.”；sighing→“Hi.”；coughing→“Yeah.”；coughing→“Yeah.”；coughing→“Yeah.”；throat-clearing→“Mm-hmm.”；throat-clearing→“Yeah.”；throat-clearing→“Okay.”；sneezing→“Okay.”；sneezing→“Okay.”；sneezing→“Thank you.”；sneezing→“Yeah.”；sneezing→“I mean.”；sneezing→“Yeah.”；sneezing→“Hush.”；sneezing→“Hutch.”；sneezing→“Hut!”；sneezing→“Hut!”；sneezing→“I said.”；sneezing→“It's”；sneezing→“What?”；sneezing→“What?”；sneezing→“Twelve.”
- zh：moaning→“응.”；moaning→“Yeah.”；moaning→“嗯 응 응。”；moaning→“응.”；moaning→“我.”；moaning→“我.”；screaming→“Yeah.”；screaming→“Yeah.”；screaming→“Yeah.”；screaming→“Yeah. | Yeah.”；sighing→“我。”；sighing→“Yeah.”；sighing→“No.”；sighing→“Yeah.”；crying→“うへう。”；crying→“응 응 응 응 응 응 응 응 응 응 응 응。”；crying→“응.”；laughing→“No.”；yawning→“He.”；yawning→“Oh唉。”；yawning→“Yeah.”；coughing→“Yeah.”；coughing→“Yeah。”；coughing→“Com.”；coughing→“Okay. | Yeah.”；sneezing→“Look.”；sneezing→“Yes.”；sneezing→“Thank you.”；sneezing→“Yeah.”；sneezing→“Yeah.”
- ja：panting→“はあ、”；panting→“すん、すん、すっごく。”；moaning→“くす”；moaning→“うん。”；moaning→“はむ。”；moaning→“うむ”；moaning→“もぐもぐ。”；moaning→“うん。”；moaning→“ふむ。”；moaning→“くん。”；moaning→“はあ。”；moaning→“うん。”；moaning→“うん。”；moaning→“うん。”；moaning→“うん。”；moaning→“うん。 | うん。”；moaning→“うん。”；moaning→“キュッ。”；moaning→“はあ。”；moaning→“うん”；screaming→“la”；screaming→“キャッ!”；screaming→“きゃああああああああああああああ!”；screaming→“キャー!”；screaming→“kaa!”；sighing→“はあ。”；sighing→“うん”；sighing→“はあ。”；sighing→“はあ”；sighing→“はあ。”
