# 菲律宾语（代码 tl）

App 里只属于菲律宾语的代码在 `app/src/main/java/com/offlinetranslator/lang/tl/`，这里放它的电脑对照和测试。

## 现在用的

| 环节 | 用什么 | 说明 |
|---|---|---|
| 识别 | FastConformer 菲律宾语专用模型（两档都用它） | 只量化编码器，约 190 MB |
| 翻译 | 见 `docs/acceptance/delivery-log.md` 的 D-001IT | 按云端评测定 |
| 朗读 | Meta MMS 他加禄语 | 数字、钟点、百分号先写成读法（`TlSpoken`），它遇到阿拉伯数字不念 |
| 语种判断 | Whisper 语种判断（代码 tl） | 打字时按常用小词猜 |

## 选型数字（12-29，真人录音，安静）

识别（词错误率）：

| 候选 | 总 | 朗读 | 自由说话 | 口语句 | 网络视频口语 914 句 | 实时率 |
|---|---|---|---|---|---|---|
| FastConformer 菲律宾语（原版，2022 句） | 15.4% | 13.7～16.9% | 21.9% | 22.1% | 33.8% | 0.036 |
| 同上，只量化编码器（160 句，现用） | 16.1% | 12.0～16.5% | 22.0% | 24.1% | | |
| 同上，三份都量化（160 句） | 47% | | | | | 坏的，别用 |
| Omnilingual 300M（80 句） | 29.2% | | | 55% | | |

朗读回听（72 句，合成后让识别模型听回来的词错误率，只用来比候选）：

| 候选 | 总 | 带数字句 |
|---|---|---|
| MMS 他加禄语 + 数字先写成读法（现用） | 18.5% | 32.7% |
| MMS 他加禄语 | 22.2% | 64.0% |
| Supertonic 3 借印尼语 / 西班牙语音色 | 35.6～39.0% | 37～65% |

## 文件

- `tl_spoken.py`：朗读前数字读法的电脑对照（和 `TlSpoken.kt` 一致，`--gen` 生成 `app/src/test/resources/lang/tl/spoken_expected.json`）。钟点按当地习惯用西班牙语借词（alas-siyete kuwarenta）。
- 对话台词 97 句：`tests/speech_e2e/scripts/tl.jsonl`；字幕对照普通句 600 句：`tests/mt_fleurs/subs_tl`。
- 真人录音：FLEURS 菲律宾语、fsc 朗读/自由说话、magichub 口语句、yodas 网络视频（在 release `speech-e2e` 的 `real-tl.tar.gz`；数据包里叫 tl 不叫 fil）。
- 模型转存：`.github/workflows/mirror-idtl-models.yml`。

## 还没做的

夹英语的句子（当地人说话常夹英语）MMS 念不准；噪声/外放/小声、只有噪声时乱出字、长对话切段、模拟器整链路，按新语言统一测试标准补（见 `docs/acceptance/roadmap.md` “三之〇IT”）。
