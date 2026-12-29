# 加一种新语言：固定步骤

用户 12-29：“各语言框架，流程，以后添加新语言也能标准化，也方便，还有就是弄好以后之前的语言确保没问题，表现没变差”；补充“也不是都必须同一个标准，你来判断”。

所以：**步骤每种语言都一样，验收门槛按语言分档**（第三节的表）。代码放哪、接口长什么样见 [README.md](README.md)。

## 一、十步（每种语言一样）

| 步 | 做什么 | 用什么 | 做完留下什么 |
|---|---|---|---|
| 0 查资料 | 先读以往教训清单和这门语言的调研：模型候选（先找去审查版）、语料、别家做法；有现成好办法就不自己造 | 项目记忆 `seven-new-langs-research.md`、`accent-testing.md`；`docs/acceptance/roadmap.md` 资料与取舍 | roadmap 里一段：查了什么、选了什么、为什么 |
| 1 建测试集 | 按统一的测试集标准建：只用母语者真人录音，清洗、核对参考、定主表，日常口语至少一半，主表 ≥1000 句 | `tests/speech_e2e/NEWLANG-STANDARD.md`（取数、清洗、核对参考、打分口径、条件栏都在里面）、`fetch_real.py`、`ref_check.py` | release speech-e2e 的 `real-<代码>.tar.gz`、`conv-<代码>`；清单和核对报告 |
| 2 选识别模型 | 候选先用每个语料前几十句快筛，明显差的不再全量；剩下的跑全量，按条件栏（安静/外放/嘈杂/小声/只有噪声/长段）比；快速档候选比现用慢 3 倍以上不考虑 | `hims_asr.py bench/report`、`e2e_bench.py` | 选型报告进 `test-records/`；结论写 `docs/lang/<代码>.md` |
| 3 选翻译路由 | 这门语言↔中文两个方向分别比（快速档小模型、混元、MiLMMT 等），先看整句意思对不对、再看地道；每方向成人、普通各 ≥5000 句 | `tests/mt_big/`、`mt-big-eval.yml`、地道尺子 `tests/natural/` | 两个方向各用哪个模型、为什么 |
| 4 朗读 | 每语固定 200 句回听，必须含数字、时间、英文词；数字先写成读法再念 | `tests/bench/newlang_tts.py`、`NumberSpoken` | 选哪个朗读模型、回听错误率 |
| 5 接进 App | 建 `lang/<代码>/`（模块 + 对方按钮文字），在 `lang/Langs.kt` 登记，`core/Lang.kt` 加一行；用到的多语模型直接引用已有的包，专用模型在 ModelCatalog 加一个包；本语言的规则写在模块钩子里，不往公共代码加 `when (lang)` | [README.md](README.md) 第 2、4 节；下面第二节的模板 | `lang_coupling.py` 不报新分支；同一模型没定义两次 |
| 6 单测和快照 | 模块钩子的单测放 `app/src/test/.../lang/<代码>/`；跑一次 `tests/lang/make_snapshot_samples.py <代码>` 备样例句，云端单测跑完后 `tests/lang/fetch_snapshot.py <运行编号> <代码>` 录这门语言的快照 | `LangSnapshotTest` | `lang_samples/<代码>.txt`、`lang_snapshot/<代码>.tsv` |
| 7 整机测试 | 模拟器上按 App 的方式整条走一遍（收音→切段→识别→翻译→朗读）：把代码写进 `tests/ci/run-lang-chain.txt`，分支加进工作流 push 列表 | `LangChainDeviceTest` + `lang-chain-device.yml`（所有语言共用一套，别各抄一份） | 整机测试报告 |
| 8 整链路和验收 | 整链路测试（真人录音，按 App 切段识别+翻译）和翻译大测都跑全量，对照第三节门槛表 | `speech-e2e-*.yml`、`check_gates.py` | 交付记录写每项数字和证据；`status.md` 自动出现这一行 |
| 9 收尾 | 结论、坑写进项目记忆这门语言的专题文件；需求台账加一行；先检查→快测→完整测都过才交合批 | `sync_records.py`、`case_history.py` | 记忆文件、交付记录 |

每一步都按“先检查 → 快测（几十句）→ 全量”的顺序（用户 12-25 规则），快测没过不跑全量。

## 二、模板

`lang/<代码>/XxModule.kt`：

```kotlin
package com.offlinetranslator.app.lang.xx

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.LangModule

/** X 语这一块（结构约定见 docs/lang/README.md）。只写和默认不一样的。 */
object XxModule : LangModule {
    override val lang = Lang.XX
    override val ui = XX_UI
    // override val pauseSeconds = 0.6f                         // 量过母语者句内停顿再填，没量就用默认 0.8
    // override fun afterAsr(text: String) = XxAsrFix.fix(text)  // 识别后：补标点、统一写法
    // override fun beforeMt(text: String) = XxClean.clean(text) // 送翻译前：去口吃、语气词
    // override fun afterMt(out: String, src: String, from: Lang) = XxPunct.fix(out)  // 作译文：标点、写法
    // override fun ttsText(text: String) = NumberSpoken.verbalize(text, "xx")       // 朗读前：数字读法
}
```

`lang/<代码>/XxUi.kt`：照 `lang/en/EnUi.kt` 填 20 条对方看的文字（用这种语言本身写，请母语水平的模型或人核一遍）。

`docs/lang/<代码>.md`（短）：现在用的识别/翻译/朗读模型和为什么、关键数字、已知短板、试过不行的。

## 三、验收门槛（按语言分档，不是一刀切）

各档的理由：中英和第一档语言是用户的重点，目标定最高；西葡法德俄现成模型强，起步就能要求高；印地、马来、阿拉伯、印尼、菲律宾公开好模型少、真人口语语料少，先定“能用”的门槛，再一轮轮往目标推。目标（识别 1%、翻译 95 分）对所有语言不变，下面是**这一轮能合进来的底线**。

| 档 | 语言 | 识别（安静·清楚朗读 / 安静·日常口语） | 翻译（整链路安静，COMET） | 速度（云端） |
|---|---|---|---|---|
| 第一档 | 中、英、越、泰、老挝、日、韩 | 不比 `status.md` 现值差（见第四节） | 不比现值差 | 不比现值慢 |
| 强模型档 | 俄、西、葡、法、德 | ≤ 8% / ≤ 15% | ≥ 80，且“原文直接翻” ≥ 85 | 快速档识别每秒录音 ≤ 0.10 秒；每句翻译 ≤ 2 秒 |
| 起步档 | 印地、马来、阿拉伯、印尼、菲律宾 | ≤ 15% / ≤ 25% | ≥ 75，且“原文直接翻” ≥ 82 | 同上 |

另外每种语言都要过：只有噪声时不乱出字（空输出该是空）；一个字没出的句数单列报告；普通对话不进成人语境（G-general，外溢 0）。哪门语言实测离门槛太远、又查不到更好的模型，在交付记录写清楚数字和原因，先合“能用”的版本并标“未达门槛”，排进下一轮，不卡住其他语言（用户 12-22：“卡的太久，难以提升也可以优先提升容易的”）。

门槛定了以后跟着实测调：哪档普遍轻松超过就收紧，普遍够不着就查原因，不默默放宽；改门槛写进交付记录和这张表。

## 四、搬到新框架后，原来的语言不许变差

两层把关：

1. **行为快照（每次单测都跑，秒级）**：`LangSnapshotTest` 给每种语言录一份快照：几百句样例句过一遍各段按语言不同的文字处理，加上选哪个识别/朗读模型、要下哪些模型、停顿默认、对方按钮文字。把代码从公共文件搬进 `lang/<代码>/` 时，**所有语言的快照必须一字不差**，有一处不同就不合并。某条语言线有意改了自己语言的行为时，只重录自己那一份；别的语言的快照跟着变了，说明改动漏到了别的语言，要查。
2. **整套测试复测（每批搬迁一次）**：每批搬完、合并前，受影响的语言用搬之前的同一套测试再跑一遍：整链路测试（识别错误率、翻译分）、快速档翻译回归、模拟器时间线（出字快慢），和 `status.md` / 上一次留档比。允许的差（云端机器快慢、模型采样的随机波动）：识别错误率差 ≤ 0.3 个点、翻译分差 ≤ 0.5、速度差 ≤ 10%（速度先比同一次运行里的参照项，见项目记忆 screen-jump-and-local-compile）。超出就不合，先查原因。纯搬家的改动结果应该完全一样，有差先当成搬错了查。

第一批（按钮文字、停顿默认、送翻译前清理、朗读读法）是纯搬家，`LangModulesTest` 逐项核对了和搬前一样；快照从这一批开始录，之后每批都拿它比。
