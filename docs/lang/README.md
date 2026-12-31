# 各语言代码怎么放（结构和接口约定）

加一种新语言的整套步骤、各语言的验收门槛、搬迁后怎么保证原来的语言不变差：见 [ADD-A-LANGUAGE.md](ADD-A-LANGUAGE.md)。

用户 12-29 定的两条：

- “注意各语言直接解耦，考虑之后的更改，维护，免得麻烦”——每种语言的识别、翻译、朗读、切段、词表、后处理各自一块，靠统一接口接进 App；改、加、删一种语言不牵动别的语言，测试也一种语言一套。
- “可以共用的资源，别重复复制”——代码按语言分开，模型等共用资源只存一份；手机上共用模型只下载一次；删语言时还有别的语言在用就留着，没人用了才删。

## 1. 目录

```
app/src/main/java/com/offlinetranslator/app/
  lang/
    LangModule.kt      接口：一种语言要提供什么（每个钩子都有默认值）
    LangUi.kt          给对方看的按钮/提示文字（用该语言本身写）
    Langs.kt           登记处：Lang → 模块。加语言只在这里加一行
    shared/            几种语言共用的规则（同一文字系统、共用读数字表等），只存一份
    zh/ ZhModule.kt ZhUi.kt   以及只属于中文的类（以后 ZhPunct、ZhNumbers 等逐步搬进来）
    en/ ja/ vi/ th/ ko/ lo/ hi/ ms/ ar/ ru/ …   同上，一种语言一个目录
app/src/main/assets/lang/<代码>/   只属于这种语言的资源（热词表、词表切片、切段小模型等）
app/src/main/assets/lang/shared/   几种语言共用的资源
tests/lang/<代码>/                 这种语言的测试脚本、期望值、测试集清单（Python 对照实现也放这里）
docs/lang/<代码>.md                这种语言的选型、数字、坑（可选，短）
```

目录名用 `Lang.code`（zh、en、vi…），Kotlin 包名同名：`com.offlinetranslator.app.lang.vi`。

## 2. 接口（LangModule）

公共代码（core/ asr/ mt/ tts/ cut/ ui/）只写 `Langs.of(lang).某钩子`，不写 `when (lang)`、`lang == Lang.XX`。

现在有的钩子（默认值 = 这语言没有特殊处理）：

| 钩子 | 用在哪 | 已搬进来的 |
|---|---|---|
| `ui: LangUi` | 对方半屏、全屏卡片的按钮提示 | 11 种语言全部（原 core/Lang.kt 里 20 段 when） |
| `rtl` | 从右往左排版 | 阿拉伯语 |
| `pauseSeconds` | 停顿多久算说完的默认值 | 普英 0.8、韩 0.7、日越泰老 0.6（原 PauseDefaults） |
| `afterAsr(text)` | 识别结果最后一道后处理（SpeechRecognizer 所有出口都会过） | 还没有，各语言线新写的放这里 |
| `beforeMt(text)` | 本语言作原文、送翻译前清理 | 中文去口吃、英语去 uh/um（原 Translators.forMt） |
| `afterMt(out, src, from)` | 本语言作译文、显示前整理（标点、写法、残留外文） | 还没有，各语言线新写的放这里 |
| `ttsText(text)` | 交给离线朗读前把数字/字母写成读法 | 英中日韩越泰老挝、阿拉伯、俄（原 Speaker.spoken） |
| `ttsLangCode` | 多语朗读模型的语言代码 | 马来语借 "id" |
| `assetDir` | 本语言资源目录 | 默认 `lang/<代码>` |
| `openSeconds` | 整轮重识别窗口最多几秒 | 普英越日 10 秒，其他 20（原 TurnWindow.openSecondsFor，第二批） |
| `noSpaces` | 词间不空格、按字对齐 | 中日泰老（原 TurnWindow.tight） |
| `joinWithoutSpace` | 两段译文直接接 | 中日（泰语仍空格，R96） |
| `charsPerUnit` | 只留结尾 N 个单位时一个单位几个字符 | 中日泰 1、老挝 3（原 TurnWindow.tail / 翻译上文 tail） |
| `negation` / `atomicNegation` | 重识别把关的否定词 / 按字对齐不能拆的否定词 | 英中日韩越泰老俄（原 TurnWindow.NEGATION / TIGHT_NEGATION） |
| `finishMt(out)` | 译文最后一道（整句、逐段都走） | 默认中文数字 + 中日全角标点；老挝换写泰文（原 ZhOut.finish） |
| `formalityNote(formality)` | 中→本语言“口气”礼貌/随意加的提示 | 日、韩（原 formalityNote） |
| `greeting` | 预热打分小模型的招呼 | 中日韩越泰老俄（原 WARM_SAMPLE） |
| `asrPack(tier)` / `ttsPack()` | 识别主模型 / 离线朗读模型 | 全部语言（原 ModelCatalog.asrPackFor / ttsPackFor 的表，第三批） |
| `senseVoiceLang` / `whisperLid` / `whisperAssist` / `whisperNear` | 自动模式谁判语种 | 中英日韩 SenseVoice；老挝印地马来阿俄西葡法德印尼菲 Whisper；越泰复核（原 SENSEVOICE_LANGS 等，第三批） |
| `asrForeignChars` / `asrRawFix` / `asrPromptEcho` / `asrTidy` / `asrKeepCase` | 识别结果去外文、统一写法、去提示词残片、整理、不改大小写 | 中日韩泰老俄马来印地（原 SpeechRecognizer.cleanup / FOREIGN，第三批） |
| `scriptRanges` / `resolveScript` / `guessWords` / `guessMarks` / `guessWordPattern` / `guessSureMarks` / `guessSharedMarks` | 打字猜语言 | 有独立字母的语言 + 拉丁字母 11 种（原 core/TextLang 的表，第三批） |

**需要一个新的“按语言不同”的点时**：在 `LangModule` 里加一个带默认值的钩子，公共代码在那一处调用它，各语言模块按需覆盖。一个钩子一行，别把语言判断写回公共代码。

下一批要加的钩子（搬迁时按需加，名字先定好免得各线各起各的）：

- 识别：`asrPack(tier)`、`draftPack`、`quietPack`/`noisyPack`、`hotwordsFile`、`noiseOnly(text)`（只有噪声时乱出的字）、`ownScript`（本语言文字范围，丢外文用）、`whisperCodes`（语种判断时算作本语言的代码）
- 翻译：`mtRoute(to/from 中文, 档位, 场景)`（快速档/高质量档走哪个模型）、`spokenNumbers(text)`
- 切段：`earlyPauseSeconds`、`sentenceEndModel`、`smartCut` 参数
- 词表：本语言的专名、新词、成人词表切片位置

## 3. 共用的东西只存一份

- **模型**：一个模型包（`ModelPack`）只定义一次，放 `model/ModelCatalog.kt` 的公共区（翻译三模型、SenseVoice、Supertonic、Omnilingual、Parakeet 多语版等）；语言模块只引用它，不复制、不另起一个指向同一文件的包。`tests/acceptance/lang_coupling.py` 会查同一个下载文件是否被定义了两次。
- **下载和删除**：按模型包 id 去重。`LanguagePacks.toDownload` 只下这门语言比已有语言多出来的包；`LanguagePacks.removablePacks` 删语言时保留其他常用语言还在用的包。新语言线接模型时只要在“这语言用哪些包”里列出来，不要自己写下载/删除逻辑。
- **规则**：两种以上语言共用的（泰/老挝读数字表、拉丁字母语言的大小写、阿拉伯文字范围）放 `lang/shared/`，各语言模块调用它。

## 4. 新加一种语言要动哪几处

1. `core/Lang.kt` 加一行枚举（代码、名字、Locale）。
2. 新建 `lang/<代码>/`：`XxModule.kt`（`object XxModule : LangModule`，至少填 `lang`、`ui`）和 `XxUi.kt`。
3. `lang/Langs.kt` 的列表里加 `XxModule`。
4. 用到的模型：公共模型直接引用；专用模型在 ModelCatalog 加一个包，并在该语言的模型选择里返回它。
5. 资源放 `assets/lang/<代码>/`，测试放 `tests/lang/<代码>/`。
6. 还没登记模块的语言不会闪退：`Langs.of` 给一个“界面借英语、其余默认”的临时模块。

删一种语言反过来删这几处；公共代码不用改。

## 5. 测试一种语言一套

- 单元测试：`app/src/test/.../lang/<代码>/`，只测这语言模块的钩子（例：`ViModuleTest`）。
- 整链路、翻译、朗读测试集按语言分目录（`tests/lang/<代码>/`），跑的时候能只跑这一种。
- `LangModulesTest` 查每个 `Lang` 都登记了模块、按钮文字齐全、搬迁前后数值不变。
- `LangSnapshotTest` 给每种语言录一份行为快照（`app/src/test/resources/lang_snapshot/<代码>.tsv`），搬迁时所有语言必须一字不差；改自己语言时只重录自己那份（`tests/lang/fetch_snapshot.py`）。
- 整机（模拟器）整链路：所有语言共用一套按语言代码传参的测试 `LangChainDeviceTest`（俄语线 PR 219 做的，工作流 `lang-chain-device.yml`）。要测哪门语言就把代码写进 `tests/ci/run-lang-chain.txt`，并把自己的分支加进工作流的 push 分支列表；录音取 release speech-e2e 的 `real-<语言>.tar.gz`。不要每门语言各抄一份整机测试。
- 模型包的显示名字：多种语言共用的包写“多语言”，不列语言名单（列了每加一门语言都要改、还要补六种界面译文）；只给一门语言用的包才写语言名。

## 6. 检查和搬迁节奏

- `python3 tests/acceptance/lang_coupling.py`：公共代码里 `Lang.XX` 引用逐文件计数，和 `docs/lang/coupling-baseline.json` 比，只许变少。12-31 第三批起验收流水线**硬拦**：公共文件里 `Lang.XX` 多一处就不过，要么写进语言模块的钩子，要么在提交说明写理由再 `--update --force`。搬完一批跑 `--update` 把基线改小。
- 已有语言的分支（开工 449 处，第三批后 368 处，剩下大头在 SpeechRecognizer 的中英专门处理、Translators 的翻译路由）分批搬，每批先和正在改这些文件的语言线对好再动，搬一批“先检查→快测→完整测”，行为不变才合。
- 各语言线从现在起：**新写的本语言代码直接放 `lang/<代码>/`**，经上面的钩子接入；实在要在公共文件里加分支（钩子还没有），在 PR 说明里写一句，搬迁时一并收走。
