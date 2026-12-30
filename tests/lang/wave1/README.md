# 第一拨扩充语言：土耳其、意大利、波斯、孟加拉、乌尔都

12-30 接进 App（低优先，排在原有十六种语言之后）。每种语言一个独立模块 `app/src/main/java/com/offlinetranslator/app/lang/<代码>/`，
结构约定见 `docs/lang/README.md`，加语言步骤见 `docs/lang/ADD-A-LANGUAGE.md`。

## App 里现在用什么

| 语言 | 识别（快速档） | 识别（高质量档） | 朗读 | Whisper 判语种 |
|---|---|---|---|---|
| 土耳其 tr | ufakzeka-kulak TDT（int8，34MB 下载） | 同快速档 | Supertonic 3（App 现有） | tr/az/tk |
| 意大利 it | Parakeet v3（和西葡法德俄共用一份） | 同快速档 | Supertonic 3（App 现有） | it/la |
| 波斯 fa | Shenava-Koochik v1.5 CTC 支（NeMo 导出 int8，94MB） | 同快速档 | MMS fas | fa/ps/tg |
| 孟加拉 bn | IndicConformer 单语 120M（94MB） | 同快速档 | MMS ben | bn/as |
| 乌尔都 ur | IndicConformer 单语 120M（94MB） | 同快速档 | MMS urd | ur（和印地语按所选语言二选一） |

- 模型转存在 release `model-mirror`（工作流 `mirror-wave1-models.yml`，转存时会各识别一句、合成一句检查不空）。
- 这几个专用包先不进 CI 模型清单 `tests/model_urls.txt`，不占主力语言模拟器测试的下载和缓存。
- 翻译：先用 App 现有路由（混元）；是否改用 MiLMMT-46-4B 等翻译简单测试打完分再定。
- 拍照认字：波斯、乌尔都用阿拉伯文模型；孟加拉文暂无专用模型。
- 数字读法：五种语言共用骨架 `lang/shared/SpokenCore.kt` ↔ `tests/lang/shared/spoken_core.py`，各语言规则在 `lang/<代码>/XxSpoken.kt` ↔ `tests/lang/<代码>/<代码>_spoken.py`，
  `--gen` 生成 `app/src/test/resources/lang/<代码>/spoken_expected.json`，Kotlin 单测逐条对照（门禁 G-mirror）。

## 识别简单测试（每语料 40 句真人录音，干净）

| 语言 | 快速档首选 | 词错误率 | 实时率 | 大小 | 备选 / 高质量档 | 现有通用模型（Omni 300M） |
|---|---|---|---|---|---|---|
| 土耳其 | ufakzeka-kulak TDT | 10.2%（3.1） | 0.03 | 43MB | kulak CTC 13.1% | 28.7% |
| 意大利 | Parakeet v3（和西葡法德俄共用） | 11.9% | — | 已有 | — | 21.5% |
| 波斯 | Shenava-Koochik v1.5 CTC | 26.4%（6.2） | 0.03 | 132MB | 高质量档 Nava 16.4%（1GB，实时率 0.6）；Omni 1B 23.2% | 33.2% |
| 孟加拉 | IndicConformer 单语 120M | 23.7%（7.4） | 0.13 | 138MB | IndicConformer 600M 20.9% | 42.4% |
| 乌尔都 | IndicConformer 单语 120M | 21.6%（9.4） | 0.11 | 138MB | IndicConformer 600M 18.1% | 38.2% |

说明
- 波斯语口语集 PSRB、孟加拉/乌尔都的 YouTube 口语明显更难（孟加拉 ic600 口语 39.8%、乌尔都 21.8%），下一步小规模测试会按日常口语为主重新看。
- Whisper large-v3-turbo 原版在波斯、孟加拉语会反复复读（错词超过 100%），不能用；乌尔都 29.5%。
- IndicConformer 600M 第三方包每种语言一份 659MB（编码器重复），要接就改成共用一份编码器。
- 句数还少（每语 80～160 句），只用来筛掉明显差的；小规模、大规模测试再定。

## 朗读简单测试（12-30）

每语 30 句（FLEURS 一半、字幕对白一半），朗读后用识别模型听回来。回听模型自己也有错（真人录音上：土耳其 kulak 10%、意大利 Parakeet 12%、孟加拉/乌尔都 IndicConformer 120M 约 22～24%、波斯 Omni 300M 33%），所以只比同一语言内高低；回听错误率接近回听模型在真人录音上的水平，就说明念得基本清楚。

| 语言 | 候选 | 回听词错（字错） | 实时率（2 线程） | 结论 |
|---|---|---|---|---|
| 意大利 | Supertonic 3（App 现有） | 3.3%（0.8） | 0.23 | 首选，不用另下 |
| 土耳其 | Supertonic 3（App 现有） | 10.8%（1.8） | 0.26 | 首选，不用另下 |
| 波斯 | MMS fas | 53.2%（19.3） | 0.42 | 暂用；回听模型太弱，等用 Koochik 重听 |
| 孟加拉 | MMS ben | 31.5%（9.6） | 0.44 | 首选 |
| 孟加拉 | coqui 女声 | 34.5%（11.8） | 0.56 | 备选 |
| 乌尔都 | MMS urd | 23.6%（11.2） | 0.39 | 首选 |

Piper（土耳其、意大利、波斯各音色）和 mimic3 孟加拉语要靠 eSpeak 读音前端，App 现用的 sherpa-onnx 2.0.4 已经去掉了，念出来是空的，所以没测。自然度还要盲听。

## 下一步

小规模测试（每语几百句、日常口语为主）→ 大规模测试；翻译路由按 FLEURS + 字幕对白的打分定；波斯朗读用 Koochik 重听。
