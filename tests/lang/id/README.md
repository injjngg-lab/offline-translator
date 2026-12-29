# 印尼语（代码 id）

App 里只属于印尼语的代码在 `app/src/main/java/com/offlinetranslator/lang/id/`，这里放它的电脑对照和测试。

## 现在用的

| 环节 | 用什么 | 说明 |
|---|---|---|
| 识别 | 多语言识别包（Omnilingual 300M 标准档 / 1B 高质量档） | 和马来语共用同一份，不另下 |
| 翻译 | 见 `docs/acceptance/delivery-log.md` 的 D-001IT | 按云端评测定 |
| 朗读 | Supertonic 3（本来就带印尼语） | 数字、钟点、百分号先写成读法（`IdSpoken`） |
| 语种判断 | Whisper 语种判断（代码 id；和马来语同时选时各认各的） | 打字时按常用小词猜 |

## 选型数字（12-29，真人录音，安静，每语料 150 句）

| 候选 | 词错误率 | 字错误率 | 漏字 | 实时率 | 备注 |
|---|---|---|---|---|---|
| Omnilingual 1B | 14.9% | 5.1% | | 0.54 | 只跑完朗读 73 句 |
| Qwen3-ASR 0.6B | 17.8% | 7.1% | 3.0% | 0.55 | App 普通话高质量档已在用；和 1B 一样慢 |
| Dolphin small | 20.8% | 10.9% | 9.4% | 0.065 | 词错低但整词漏得多，App 还没接这种模型 |
| Omnilingual 300M（现用） | 25.7% | 6.6% | 4.7% | 0.23 | 601 句；错多在词的拼法，字错低 |
| 马来语专用 TDT（借用） | 26.6% | 11.2% | | | 不如通用包 |

词错误率看着高，主要是印尼语词长、差一个字母整词算错；按字看 300M 只有 6.6%。

朗读回听（合成后让识别模型听回来的词错误率，只用来比候选）：

| 候选 | 总 | 对话台词 | 带数字句 |
|---|---|---|---|
| Supertonic 3 印尼语 + 数字先写成读法（现用） | 7.4% | 18.8% | 5.1% |
| Supertonic 3 印尼语（不转数字） | 14.4% | 30.6% | 34.6% |
| MMS 印尼语 | 24.7% | 40.4% | 59.6% |

## 文件

- `id_spoken.py`：朗读前数字读法的电脑对照（和 `IdSpoken.kt` 一致，`--gen` 生成 `app/src/test/resources/lang/id/spoken_expected.json`）。
- 对话台词 97 句：`tests/speech_e2e/scripts/id.jsonl`；字幕对照普通句 600 句：`tests/mt_fleurs/subs_id`。
- 真人录音：FLEURS 印尼语、shunya 印尼语（在 release `speech-e2e` 的 `real-id.tar.gz`）。

## 还没做的

噪声/外放/小声、只有噪声时乱出字、长对话切段、模拟器整链路，按新语言统一测试标准补（见 `docs/acceptance/roadmap.md` “三之〇IT”）。
