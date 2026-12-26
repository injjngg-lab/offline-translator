# 上线前许可合规审计

- 审计日期：2026-12-12
- 审计范围：分支 `wt/legal` 所基于的提交 `2826578` 中 App 实际下载、打包、编译的全部模型和库
- 依据文件：`app/src/main/java/com/offlinetranslator/app/model/ModelCatalog.kt`、`tests/model_urls.txt`、`scripts/fetch-deps.sh`、`app/build.gradle.kts`、`app/src/main/java/com/offlinetranslator/app/core/Settings.kt`
- 许可原文存档：`docs/legal/model-licenses/`（来源说明见该目录 `README-SOURCES.txt`）
- 应用内许可：`app/src/main/assets/licenses/`（`licenses.json` 索引 + 各组件全文），页面 `ui/LicensesScreen.kt`

> 本文是工程侧的合规梳理，不构成法律意见。标“高”的项目建议在正式商用前请律师复核。

---

## 一、结论速览

| # | 组件 | 用途 | 许可 | 风险 | 一句话处理建议 |
|---|------|------|------|------|----------------|
| 1 | **eSpeak NG（编译在 sherpa-onnx 原生库里）** | sherpa-onnx 朗读模块的发音转换 | **GPL-3.0** | **高** | 自行编译 sherpa-onnx 去掉 eSpeak NG，或整个 App 以 GPL-3.0 开源 |
| 2 | **泰语识别 Zipformer（GigaSpeech 2）** | 泰语语音识别 | 权重 Apache-2.0；**训练数据仅限非商业研究** | **高** | 向 SpeechColab / 模型作者书面确认，或换模型 |
| 3 | **越南语识别 Zipformer 30M（hynt）** | 越南语语音识别（两档） | **CC-BY-NC-ND，禁止商用** | **高（商用时）** | 仅供个人非商业使用（App 内已注明）；商用前须取得作者授权或换回 Apache-2.0 的 VietASR 旧版 / 其它模型 |
| 4 | Matcha 中文朗读 + vocos 声码器 | 中文朗读（**2026-12 按实测改回使用**，见 3.6） | **未声明许可**；包内含 GPL-3.0 的 espeak-ng-data | 高（用户已确认许可不作为本轮选型门槛） | 商用发布前需取得作者授权或换模型 |
| 5 | SenseVoice Small | 中/英/日语音识别 | FunASR 模型开源协议 v1.1 | 中 | 已署名；发函请求书面确认可商用（草稿见 `funasr-commercial-inquiry.md`） |
| 6 | Supertonic 3 | 英/日/越朗读 | BigScience OpenRAIL-M | 中低 | 用户协议已写入用途限制；App 内附许可全文；注明“机器合成语音” |
| 7 | Hy-MT3-1.8B / 7B（Q4_K_M GGUF，2026-12-12 起替换 Hy-MT2） | 离线翻译 | Apache-2.0（无附加限制） | 低 | 已附许可全文（assets/licenses/hy-mt3.txt，存档 model-licenses/hy-mt3-LICENSE.txt） |
| 8 | Silero VAD | 说话检测 | MIT | 低 | 已附许可 |
| 8a | TEN VAD（12-25 起，中英按意思切段用；权重从官方 onnx 导出、推理自己写） | 说话检测 | Apache-2.0 + 附加条款（不得用来和 Agora 的产品竞争；改写版沿用同一许可并注明改动） | 低（只记录） | 已附许可全文（assets/licenses/ten-vad.txt，开头注明改动） |
| 9 | sherpa-onnx v1.13.7（含 Kotlin 接口源码） | 识别/朗读引擎 | Apache-2.0 | 低（但见第 1 项） | 已附许可 |
| 10 | kaldi-native-fbank / kaldi-decoder / OpenFst / simple-sentencepiece | sherpa-onnx 内置组件 | Apache-2.0 | 低 | 已附许可 |
| 11 | ONNX Runtime | 推理运行库 | MIT | 低 | 已附许可 |
| 12 | llama.cpp / ggml（b13002） | 翻译推理引擎 | MIT | 低 | 已附许可 |
| 13 | AndroidX / Compose / Kotlin / 协程 / OkHttp / Okio / Commons Compress / Tink | App 框架与工具库 | Apache-2.0 | 低 | 已附许可（Commons Compress 的 NOTICE 已附）|
| 14 | 系统 TTS（安卓 TextToSpeech） | 泰语朗读；中文 Matcha 未下载 / 加载失败时的兜底 | 不随 App 分发 | 低 | 无许可义务；隐私政策已说明由系统引擎处理 |
| 15 | 联网增强（用户自选的大模型服务商） | 可选在线翻译 | 各服务商条款 | 低（隐私：中） | 默认关闭；隐私政策与用户协议已说明第三方责任 |

---

## 二、App 实际用到的模型和库清单

### 2.1 运行时按需下载的模型（ModelCatalog.kt / tests/model_urls.txt）

所有 sherpa-onnx 资源的下载前缀为 `https://github.com/k2-fsa/sherpa-onnx/releases/download/`。设置中可配置“GitHub 下载加速前缀”（如第三方镜像），此时实际从镜像站下载同一文件。

| 模型包 id | 标题 | 文件 | 完整地址 | 体积（约） |
|-----------|------|------|----------|-----------|
| `vad` | 说话检测（Silero VAD） | `silero_vad.onnx` | `.../asr-models/silero_vad.onnx` | 2 MB |
| `asr-sensevoice` | 中文/英语/日语识别 | `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2` | `.../asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2` | 230 MB |
| `asr-zh-xiaomi` | 普通话识别（标准档，2026-12-25 起，草稿仍用 SenseVoice） | `ctc.int8.onnx`、`tokens.txt`、`punct.int8.onnx`、`punct-vocab.txt` | 本仓库 release `asr-zh-xiaomi-b1`（由 pkufool/zipformer-xlarge 压缩） | 382 MB |
| `asr-th` | 泰语识别 | `sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2` | `.../asr-models/sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2` | 160 MB |
| `asr-en-parakeet-0.6b` | 英语识别（高质量档） | `sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2` | `.../asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2` | 631 MB |
| `asr-ja-haas` | 日语识别（两档，2026-12-14 起） | `sherpa-onnx-nemo-haas-ja-v1.0-int8.tar.bz2` | `.../asr-models/sherpa-onnx-nemo-haas-ja-v1.0-int8.tar.bz2` | 541 MB |
| `asr-vi-30m` | 越南语识别（两档） | `sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2` | `.../asr-models/sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2` | 32 MB |
| `tts-zh` | 中文朗读（Matcha zh-en，两档相同） | `matcha-icefall-zh-en.tar.bz2`、`vocos-16khz-univ.onnx` | `.../tts-models/matcha-icefall-zh-en.tar.bz2`、`.../vocoder-models/vocos-16khz-univ.onnx` | 130 MB |
| `tts-supertonic` | 英语/日语/越南语朗读 | `sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` | `.../tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2` | 100 MB |
| `tts-th-mms` | 泰语朗读·可选（Meta MMS VITS，仅手机无泰语语音时使用） | `vits-mms-tha.tar.bz2`（`model.onnx`、`tokens.txt`） | `.../tts-models/vits-mms-tha.tar.bz2` | 103 MB |
| `mt` | 离线翻译·标准档（Hy-MT2-1.8B，Q6_K） | `hy-mt2-1.8b.gguf`（源文件 `Hy-MT2-1.8B-Q6_K.gguf`；旧版下载的 `translator.gguf` 为 Q4_K_M，仍可用） | 默认 `https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/main/Hy-MT2-1.8B-Q6_K.gguf`（设置中可改，也可从手机导入） | 1470 MB |
| `mt-7b` | 离线翻译·高质量档（Hy-MT2-7B，Q4_K_M） | `hy-mt2-7b.gguf`（源文件 `Hy-MT2-7B-Q4_K_M.gguf`） | 默认 `https://huggingface.co/tencent/Hy-MT2-7B-GGUF/resolve/main/Hy-MT2-7B-Q4_K_M.gguf`（腾讯官方仓库，元数据 apache-2.0，base model `tencent/Hy-MT2-7B`） | 4620 MB |

泰语朗读：`ttsPackFor(Lang.TH)` 返回 null，默认使用系统 TTS；手机没有泰语语音且用户下载了可选的 `tts-th-mms` 时，`Speaker` 改用 MMS 泰语模型。`tts-th-mms` 不在任何必需下载清单中，也不进 CI（`tests/model_urls.txt`）。

**识别模型按档位选择（`ModelCatalog.asrPackFor(lang, tier)`，依据 FLEURS 真人录音实测）**：标准档 中/英=SenseVoice、日=`asr-ja-haas`、韩=`asr-ko-moonshine`、越=`asr-vi-30m`、泰=`asr-th`；
高质量档 中=SenseVoice、英=Parakeet TDT 0.6B v2、日韩越泰同标准档。

**已不再使用的识别模型**（实测不如现选型，已从 `ModelCatalog` 删除；旧版下载的目录列入 `OBSOLETE_PACK_IDS`，启动时清理）：
- `asr-en-parakeet-110m`（nvidia/parakeet-tdt_ctc-110m，CC-BY-4.0）：英语不如 SenseVoice；
- `asr-zh-firered`（FireRedASR2-CTC，Apache-2.0）：中文不如 SenseVoice；
- `asr-ja-parakeet`（nvidia/parakeet-tdt_ctc-0.6b-ja，CC-BY-4.0）：连续对话里整句漏掉（字错误率 16%），2026-12-14 换成 `asr-ja-haas`（5.3%）；
- `asr-vi`（VietASR `sherpa-onnx-zipformer-vi-int8-2025-04-20`，Apache-2.0）：越南语 WER 10.9%，不如 30M 版的 8.8%。下方 3.2 节的审计记录保留备查，若因商用需要换回该模型可直接参考。
语言对含中/英/日之一时始终另下 SenseVoice（自动模式判断语种）。高质量档模型不在 `tests/model_urls.txt`（CI 不下载）。
新增模型的许可（仅记录，尚未写入应用内许可列表 `assets/licenses/`，上线前需复核原始模型页）：

| 模型包 id | 上游模型 | 许可 |
|-----------|----------|------|
| `asr-en-parakeet-0.6b` | nvidia/parakeet-tdt-0.6b-v2 | CC-BY-4.0（压缩包 README 注明） |
| `asr-zh-xiaomi` | pkufool/zipformer-xlarge；标点模型 ct-transformer（达摩院，sherpa-onnx 转换版） | Apache-2.0（模型页注明） |
| `asr-ja-haas` | NeMo HAAS 日语 v1.0（sherpa-onnx 转换版） | Apache-2.0（压缩包 README 注明，上线前复核原始模型页） |
| `asr-ko-moonshine` | Moonshine tiny 韩语 | Moonshine Community License（非英语模型商用需另行授权） |
| `asr-vi-30m` | hynt/Zipformer-30M-RNNT-6000h | **CC-BY-NC-ND，禁止商用**；App 内 `ModelPack.note` 已注明，应用内许可页 `assets/licenses/zipformer-vi.txt` 已改为此模型（许可版本号待对照上游模型页复核） |

**中文朗读选型变更记录（2026-12）**：曾改用 Kokoro 多语 v1.1（`tts-kokoro-zh`，Apache-2.0）。朗读回听实测（CI 2 线程，回听识别错误率 / 实时率）：
Matcha zh-en 0% / 0.12，Kokoro v1.1 int8 0% / 2.07（每句约 7 秒才出声，不可用）。用户确认许可不作为本轮选型门槛，故中文朗读改回 Matcha（包 id 沿用 `tts-zh`，
旧用户已下载的目录可直接复用），`tts-kokoro-zh` 列入 `OBSOLETE_PACK_IDS` 启动时清理。应用内许可页已去掉 Kokoro、加回 Matcha（`assets/licenses/matcha-zh-en.txt`，注明上游未声明许可）。
泰语另加可选 MMS 朗读（回听错误率 9.2%、实时率 0.66），许可 CC-BY-NC 4.0（禁止商用），`ModelPack.note` 与 `assets/licenses/mms-tts-tha.txt` 已注明；该许可文件只含要点与原文链接，**未附 CC BY-NC 4.0 全文**（本次环境无法访问 creativecommons.org），上线前补齐。

### 2.2 编译期引入的原生库（scripts/fetch-deps.sh、app/src/main/cpp/CMakeLists.txt）

| 组件 | 版本 | 获取方式 |
|------|------|----------|
| sherpa-onnx 安卓预编译库 | `v1.13.7`（`SHERPA_VERSION`） | `https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.7/sherpa-onnx-v1.13.7-android.tar.bz2`，复制 `jniLibs/<abi>/*.so`（`libsherpa-onnx-jni.so`、`libonnxruntime.so`，以及用不到的 `libsherpa-onnx-c-api.so`、`libsherpa-onnx-cxx-api.so`） |
| sherpa-onnx Kotlin 接口源码 | 与上同 | 已拷贝在 `app/src/main/java/com/k2fsa/sherpa/onnx/`，随附 `LICENSE-sherpa-onnx`（Apache-2.0） |
| llama.cpp（含 ggml） | `b13002`（`LLAMA_TAG`） | `git clone --depth 1 --branch b13002 https://github.com/ggml-org/llama.cpp.git`，随 App 编译；关闭 common/tools/server/curl/openssl |

sherpa-onnx v1.13.7 原生库内部静态编译的第三方组件（依据 `https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.7/CMakeLists.txt` 与 `cmake/*.cmake`）：kaldi-native-fbank v1.22.3、kaldi-decoder v0.3.0、simple-sentencepiece v0.7、OpenFst（csukuangfj 分支）、**espeak-ng（csukuangfj 分支，提交 ed530aa）**、**piper-phonemize（csukuangfj 分支）**、nlohmann json 等。

### 2.3 Gradle 依赖（app/build.gradle.kts）

compose-bom 2024.12.01（ui、material3、material-icons-extended、ui-tooling-preview）、androidx.core:core-ktx 1.15.0、activity-compose 1.9.3、lifecycle-runtime-ktx / lifecycle-viewmodel-compose 2.8.7、security-crypto 1.1.0-alpha06（传递引入 Google Tink）、kotlinx-coroutines-android 1.9.0、okhttp 4.12.0（传递引入 Okio）、commons-compress 1.27.1。Kotlin 2.3.0。测试依赖（junit、androidx.test、org.json）不随 App 分发。

> 传递依赖未在本机逐个展开（本机无法编译安卓工程）。建议在 CI 加一步 `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 存档，核对是否有新的非 Apache/MIT 依赖（例如 Tink 可能传递引入 protobuf-javalite，BSD-3-Clause，需署名）。

---

## 三、逐项核实

### 3.1 SenseVoice Small —— 风险：中

- **使用文件**：`sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2`（sherpa-onnx 转换的 int8 ONNX）。包内 `LICENSE` 只有一行：`Ref to https://github.com/modelscope/FunASR?tab=readme-ov-file#license`；包内 `README.md`：`This directory contains models converted from https://github.com/FunAudioLLM/SenseVoice`。（已下载该包并读取，存档 `model-licenses/sherpa-sensevoice-tarball-LICENSE.txt`）
- **权重许可**：Hugging Face 模型卡 `https://huggingface.co/FunAudioLLM/SenseVoiceSmall` 的元数据为 `License: model-license`，指向 FunASR 模型开源协议。
- **FunASR MODEL_LICENSE 原文**（`https://raw.githubusercontent.com/modelscope/FunASR/main/MODEL_LICENSE`，已存档 `model-licenses/sensevoice-FunASR-MODEL_LICENSE-v1.1.txt`）要点：
  - 版本 1.1，版权 阿里巴巴集团 2023-2028；
  - 2.1 “您可以在遵守本协议的前提下，自由地使用、复制、修改和分享[FunASR 软件]”——**未写“商业”二字，也未禁止商业**；
  - 2.2 必须“注明出处以及作者信息，并保留[FunASR 软件]中相关模型名称”；
  - 3 “[FunASR 软件]仅作为参考和学习使用，不对您使用或修改……造成的任何直接或间接损失承担任何责任”——**这句是主要歧义来源**；
  - 4.2 诋毁、抹黑视为自动放弃许可；5 违约自动终止；
  - 6 协议可单方修订，“继续使用即表示同意修订后的协议”；
  - 7 管辖法律留空“[国家/地区]”。
- **代码许可**：`https://raw.githubusercontent.com/FunAudioLLM/SenseVoice/main/LICENSE` 为 MIT（只覆盖代码）。
- **关于可商用的澄清**：SenseVoice 仓库当前 README（`https://raw.githubusercontent.com/FunAudioLLM/SenseVoice/main/README.md` 第 526-530 行）写明：维护者对 v1.1 协议的澄清为“遵守模型协议即可商用官方 SenseVoiceSmall 权重；第 3 条是责任与风险免责，不是额外的非商用限制；微调衍生权重可不公开；2.2 署名与模型名称要求仍然适用；澄清只覆盖官方权重，第三方转换需另行核对”，并链接到 `https://github.com/QwenAudio/SenseVoice/issues/334#issuecomment-5083546605`。但是我打开该 issue 页面（工具返回的缓存时间 2026-09-27）看到的是：回复者 LauraGPT 在 2026-09-22 的状态更新中写明该回复“not final license-owner confirmation”，issue 仍开放、等待许可方 / 核心维护者确认。README 可能是之后更新的，**两者需要再核对**。
- **结论**：许可本身允许使用、复制、修改、分享，README 层面已有“可商用”的表述，但缺乏阿里巴巴作为许可方的正式书面确认，且第 3 条措辞、第 6 条单方修订条款存在不确定性。sherpa-onnx 的 int8 转换属于“第三方转换”，澄清明确说不自动覆盖。
- **已做**：应用内许可页注明模型名称 SenseVoiceSmall、作者阿里巴巴通义实验室 / FunASR、出处，满足 2.2；用户协议中不含任何贬损表述。
- **建议**：发送 `docs/legal/funasr-commercial-inquiry.md` 中的邮件，取得书面确认（尤其是 sherpa-onnx int8 转换版是否在范围内）；存档 README 截图与回复；每次发版前复查 MODEL_LICENSE 是否修订。

### 3.2 越南语识别 Zipformer（VietASR 旧版，**已不再使用**）—— 风险：中高

> 当前版本越南语改用 `asr-vi-30m`（hynt/Zipformer-30M-RNNT-6000h，CC-BY-NC-ND，禁止商用），见 2.1 节。以下为旧版 `asr-vi` 的审计记录，保留备查。

- **使用文件**：`sherpa-onnx-zipformer-vi-int8-2025-04-20.tar.bz2`。包内**无 LICENSE 文件**；包内 README：“Models in this directory are from https://huggingface.co/zzasdf/viet_iter3_pseudo_label which are trained on about 70k hours of data.”（已下载并读取，存档 `model-licenses/sherpa-zipformer-vi-tarball-README.md.txt`）
- **上游权重**：`https://huggingface.co/zzasdf/viet_iter3_pseudo_label`，元数据 `License: apache-2.0`，模型卡正文为空。sherpa 转换页 `https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-vi-int8-2025-04-20` 无许可元数据。
- **训练代码**：`https://github.com/zzasdf/VietASR`，LICENSE 为 Apache-2.0（`https://raw.githubusercontent.com/zzasdf/VietASR/master/LICENSE`，已存档）；README 写明该检查点是“trained on 70,000 hours of Vietnamese pseudo-labeled data, generated by VietASR Iteration 3”。
- **训练数据**（论文 VietASR，`https://arxiv.org/pdf/2505.21527v2.pdf`，作者来自上海交通大学 X-LANCE 与腾讯 AI Lab）：
  - 预训练：约 70,000 小时（表 1 记 73,000 小时）**从 YouTube 收集的无标注音频**；
  - 微调：50 小时**人工转写的 YouTube 音频**；
  - 测试集：GigaSpeech 2、Common Voice 17.0、FLEURS；
  - 论文未说明数据许可，也未发布数据集。
  - 另外，GigaSpeech 2 的 GitHub README（`https://raw.githubusercontent.com/SpeechColab/GigaSpeech2/main/README.md` Download 小节）把 “Vietnamese 70000h（zzasdf/viet_iter3_pseudo_label）” 列为 GigaSpeech 2 项目的预训练模型，说明它与 GigaSpeech 2 同属一个数据采集体系（见 3.3 的数据条款）。
- **结论**：权重本身由作者以 Apache-2.0 发布，允许商用；但训练数据是未授权说明的 YouTube 音频，著作权人对“用其训练的模型”能否主张权利在各法域尚无定论。属于行业普遍存在的灰色地带，不是许可文本层面的禁止。
- **建议**：
  1. 向作者（论文通讯邮箱为 zzasdf@sjtu.edu.cn）书面确认权重可用于商业 App，以及训练数据是否含 GigaSpeech 2 受限数据；
  2. 在应用内保留 Apache-2.0 全文与出处（已做）；
  3. 用户协议保留“识别结果仅供参考”的免责（已做）；
  4. 若后续出现训练数据许可清晰、效果相当的越南语模型，优先替换。

### 3.3 泰语识别 Zipformer —— 风险：高

- **使用文件**：`sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2`。包内**无 LICENSE、无 README**（已下载并列出内容，只有模型、`tokens.txt`、`bpe.model`、测试音频）。
- **上游权重**：`https://huggingface.co/yfyeung/icefall-asr-gigaspeech2-th-zipformer-2024-06-20`，元数据 `License: apache-2.0`，训练数据集标注为 `speechcolab/gigaspeech2`，模型卡正文为空。GigaSpeech 2 README 称其为 “Thai 10000h” 预训练模型。
- **训练数据集 GigaSpeech 2 的条款**（`https://huggingface.co/datasets/speechcolab/gigaspeech2`，需登录同意条款才能获取文件；摘录存档 `model-licenses/gigaspeech2-dataset-terms-EXCERPT.txt`）：
  - 元数据 `license: apache-2.0`，但正文写明 “SpeechColab does not own the copyright of the audio files”，音频只提供给“non-commercial research and/or educational purposes”；
  - Terms of Access 第 1 条：“Researcher shall use the Database only for non-commercial research and educational purposes.”；第 6 条：研究者受雇于营利机构时，雇主同样受约束；
  - 同时声明模型许可与数据集许可**相互独立**，且 “SpeechColab is not responsible for the license of any machine learning model trained on the GigaSpeech dataset.”
- **结论**：数据集明确限定非商业研究用途；SpeechColab 声明“模型许可独立”减轻了数据集方面的追责风险，但音频著作权人（多为网络视频作者）并未授权，模型作者以 Apache-2.0 发布权重的权利基础不清楚。在本 App 所有组件中，训练数据限制最明确，因此定为高风险。
- **建议**（需用户决定）：
  1. 向 SpeechColab（gigaspeech@speechcolab.org）和模型作者书面询问商用立场；
  2. 或改用其他方案：例如泰语识别改用系统自带的离线语音识别（需评估隐私与效果，部分系统识别服务可能联网），或寻找使用许可清晰数据（如 Common Voice CC0）训练的泰语模型；
  3. 若决定保留，在隐私政策 / 用户协议中保留免责，并在内部风险登记中记录这一决定。

### 3.4 Supertonic 3 —— 风险：中低

- **使用文件**：`sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2`（sherpa-onnx 的 int8 量化转换）。已下载并读取：包内 `LICENSE` 是 **Supertone 示例代码的 MIT 许可**（"Copyright (c) 2025 Supertone Inc."），**不是模型许可**；包内 `README.md`（Supertonic 官方 README 拷贝）的 License 小节写明：“This project's sample code is released under the MIT License”、“The accompanying model is released under the OpenRAIL-M License”。
- **官方模型卡** `https://huggingface.co/Supertone/supertonic-3`：元数据 `License: openrail`；正文 “The accompanying model is released under the OpenRAIL-M License.”，指向 `https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE`；支持 31 种语言，含 en、ja、vi（**不含中文和泰语**）。
- **是否 OpenRAIL-M**：是。打开 `https://huggingface.co/Supertone/supertonic-3/raw/main/LICENSE` 确认标题为 “BigScience Open RAIL-M License”，日期 2022-08-18，Attachment A 含 (a)-(m) 共 13 条用途限制。由于本环境无法直接下载 Hugging Face 原文件，存档采用 ScanCode 收录的同名标准文本（`model-licenses/supertonic-3-BigScience-OpenRAIL-M.txt`），未逐字比对，建议发版前人工比对一次。
- **许可要点与对本 App 的义务**：
  - 第 2、3 条：永久、全球、免版税的著作权与专利许可，**允许商用**；
  - 第 4(a) 条：分发模型或其衍生品时，**必须把第 5 条用途限制作为可执行条款写进约束使用的法律协议**，并告知后续用户 → 已写入 `docs/legal/user-agreement.zh.md` 第四章；
  - 第 4(b) 条：必须向接收者提供许可副本 → 已放入 `assets/licenses/supertonic-3.txt`；需要注意 sherpa-onnx 包里的 LICENSE 是 MIT，不能替代；
  - 第 4(c) 条：修改过的文件须显著标注 → int8 量化由 sherpa-onnx 完成，本 App 不再修改；应用内许可页已注明“sherpa-onnx 转换的 int8 量化版本，属于衍生品”；
  - 第 5 条：须要求所有用户遵守用途限制 → 用户协议；
  - 第 7 条：许可方保留更新模型的权利，“You shall undertake reasonable efforts to use the latest version of the Model” → 建议关注上游版本，在 sherpa-onnx 发布新转换后跟进；
  - Attachment A 中与本 App 最相关的两条：(e) 发布机器生成内容须明确声明为机器生成 → 用户协议要求用户对外发布朗读音频时注明“AI 合成”；(l) 不得提供医疗建议或解读医疗结果 → 用户协议提示不得把翻译 / 朗读用作医疗建议依据。
- **建议**：保持现状并在上线前完成两件事：① 把用户协议接入首次启动或设置页；② 人工比对一次 Hugging Face 上的 LICENSE 原文。

### 3.5 Hy-MT2-1.8B（GGUF Q4_K_M）—— 风险：低

- **当前 LICENSE 原文**：`https://raw.githubusercontent.com/Tencent-Hunyuan/Hy-MT2/HEAD/LICENSE.txt`（11,619 字节，已存档 `model-licenses/hy-mt2-LICENSE.txt`），开头为：
  > Tencent is pleased to support the open-source community by making Hy-MT2 available.
  > Copyright (C) 2026 Tencent. All rights reserved.
  > Hy-MT2 is licensed under the Apache License, Version 2.0.

  其后是标准 Apache License 2.0 全文。**确认是 Apache-2.0**，没有地域限制、月活上限或附加使用政策。
- **模型卡**：`https://huggingface.co/tencent/Hy-MT2-1.8B` 元数据 `License: apache-2.0`，语言表含越南语、泰语、日语；未提及地域限制或使用政策。
- **GGUF 来源**：App 默认地址指向腾讯官方组织下的 `https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF`。该仓库文件列表（已打开 `/tree/main`）：`Hy-MT2-1.8B-Q4_K_M.gguf`（1.13 GB）、`Hy-MT2-1.8B-Q6_K.gguf`、`Hy-MT2-1.8B-Q8_0.gguf`、`LICENSE.txt`（11.6 kB）、`README.md`、`README_CN.md`；元数据 `License: apache-2.0`，base model 为 `tencent/Hy-MT2-1.8B`。官方 GitHub README 的模型表也列出了 Hy-MT2-1.8B-GGUF。**量化文件出自腾讯官方仓库，不是第三方量化。**
- **注意**：
  - 设置中允许用户自填翻译模型地址或从手机导入 GGUF。用户自行替换的模型不在本审计范围内，用户协议已写明由用户自负许可责任；
  - 官方 README 提示 2bit / 1.25bit 等 GGUF 依赖 STQ 内核（llama.cpp PR #22836），与当前使用的 Q4_K_M 无关；
  - 若将来改用其他混元系列模型，需重新核对许可（不同系列可能使用不同许可）。
- **义务**：Apache-2.0 第 4 条，随附许可副本并保留版权声明 → 已做（`assets/licenses/hy-mt2.txt`）。未发现 NOTICE 文件。

### 3.6 Matcha 中文朗读（2026-12 按实测改回使用）—— 风险：高

- 包内 README：模型来自 `https://modelscope.cn/models/dengcunqin/matcha_tts_zh_en_20251010/summary`；该页面**未声明任何许可、未说明训练数据**（已打开）。`vocos-16khz-univ.onnx` 出自同一来源。
- 包内附带 `espeak-ng-data/`（eSpeak NG 的发音数据，GPL-3.0）。
- **结论**：许可不明，商用前应联系作者取得授权或替换模型。2026-12 因 Kokoro 太慢、用户确认许可不作为本轮门槛，已改回 Matcha；应用内许可页如实注明“上游未声明许可”。

### 3.6a Kokoro 多语 v1.1 中文朗读（已下线，记录备查）—— 风险：低

- 模型：`hexgrad/Kokoro-82M-v1.1-zh`，模型卡 `License: apache-2.0`，原文写明 “This Apache licensed model”。
- 训练数据（模型卡原文）：“The Chinese data was freely and permissively granted to us by LongMaoData, a professional dataset company.”；
  另有少量众包合成英文数据及 Maple、Sol、Vale 三位英文说话人各约 1 小时。模型卡未对商用另作限制。
- sherpa-onnx 转换包 `kokoro-int8-multi-lang-v1_1.tar.bz2` 内 `LICENSE` 为 Apache-2.0 全文（已存档 `model-licenses/sherpa-kokoro-multi-lang-v1_1-tarball-LICENSE.txt`），
  `README.md` 指向上述模型卡。包内同样附带 `espeak-ng-data/`（GPL-3.0，见 3.7）。
- **状态**：实测实时率约 2.07，太慢，已从下载目录移除（`tts-kokoro-zh` 列入 `OBSOLETE_PACK_IDS`），应用内许可页条目已删除。若将来因商用需要换回，本节记录可直接参考。

### 3.7 eSpeak NG / piper-phonemize（编译在 libsherpa-onnx-jni.so 中）—— 风险：高 → **2026-12-14 已解决**

- **2026-12-14 更新**：sherpa-onnx 升级到 v2.0.4（`scripts/fetch-deps.sh`）。v2.0.x 已从原生库中去掉 eSpeak NG / piper-phonemize：
  下载 `sherpa-onnx-v2.0.4-android.tar.bz2` 检查 `libsherpa-onnx-jni.so`，已没有 espeak 相关字符串。Matcha 中文朗读里的英文词改由
  App 附带的英文发音词典 `assets/tts/lexicon-en.txt.gz.dat` 提供（`scripts/gen_lexicon_en.py` 离线调用 espeak-ng 生成音素数据，
  App 不含、不调用 espeak-ng 代码）。以下为 v1.13.7 时期的审计记录，保留备查；应用内许可页里的 eSpeak NG 条目可在复核后移除。
  注：词典是用 GPL 工具生成的数据（音素串），一般不认为生成物受 GPL 约束，但上线前可再复核；`matcha-icefall-zh-en` 压缩包内的 `espeak-ng-data/` 已不再被使用。

- **证据**：
  - sherpa-onnx v1.13.7 的 `CMakeLists.txt` 中 `option(SHERPA_ONNX_ENABLE_TTS ... ON)`，开启时 `include(espeak-ng-for-piper)` 和 `include(piper-phonemize)`；`build-android-arm64-v8a.sh` 默认 `SHERPA_ONNX_ENABLE_TTS=ON`；
  - `cmake/espeak-ng-for-piper.cmake` 下载 `https://github.com/csukuangfj/espeak-ng/archive/ed530aa113046142eb5115cf2fc9157854d0ffe1.zip`；
  - eSpeak NG 上游及 csukuangfj 分支的 COPYING 均为 **GNU GPL v3**（已存档）；sherpa-onnx 使用的 csukuangfj/piper-phonemize 分支 LICENSE.md 也是 GPL-3.0（上游 rhasspy/piper-phonemize 为 MIT）；
  - 实际下载了 `sherpa-onnx-v1.13.7-android.tar.bz2`，`arm64-v8a/libsherpa-onnx-jni.so` 中有 “Failed to initialize espeak-ng with data dir”“The espeak-ng library has not been initialized”、`phontab`、`phonindex` 等字符串，且该库依赖列表（NEEDED）中没有单独的 espeak 库 → **eSpeak NG 代码静态编译在本 App 打包的 .so 里**。
- **影响**：GPL-3.0 要求以 GPL-3.0 分发包含其代码的整体作品并提供对应源代码。闭源商用 App 直接打包这个预编译库，存在 GPL 合规风险（无论是否调用到 eSpeak NG 功能，代码都在库里）。Supertonic 3 本身不需要 eSpeak NG。
- **处理方案**（需用户决定）：
  1. **推荐**：自行编译 sherpa-onnx 安卓库，去掉 eSpeak NG / piper-phonemize。最简单的是在中文朗读改为系统 TTS 后评估能否用 `SHERPA_ONNX_ENABLE_TTS=OFF`（只保留识别和 VAD），英 / 日 / 越朗读也改用系统 TTS；若要保留 Supertonic 3，则需要给 sherpa-onnx 打补丁，让 TTS 模块在不链接 eSpeak NG 的情况下编译（需工程评估）；
  2. 或者整个 App 以 GPL-3.0 开源发布并提供源代码（对商业模式影响大）；
  3. 在完成 1 或 2 之前，应用内许可页已如实列出 eSpeak NG / piper-phonemize 与 GPL-3.0 全文及源码地址，这只是最低限度的披露，**不能单独解决闭源分发的 GPL 问题**。

### 3.8 其余组件 —— 风险：低

| 组件 | 许可 | 依据（已打开） |
|------|------|----------------|
| Silero VAD（`silero_vad.onnx`，经 sherpa-onnx 发布；具体版本未标注） | MIT，Copyright (c) 2020-present Silero Team | `https://raw.githubusercontent.com/snakers4/silero-vad/master/LICENSE` |
| sherpa-onnx v1.13.7 | Apache-2.0 | `https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/master/LICENSE`（与 v1.13.7 标签版本一致） |
| kaldi-native-fbank / kaldi-decoder / simple-sentencepiece | Apache-2.0 | 各仓库 `LICENSE`（csukuangfj/kaldi-native-fbank、k2-fsa/kaldi-decoder、pkufool/simple-sentencepiece） |
| OpenFst（csukuangfj 分支） | Apache-2.0 | `https://raw.githubusercontent.com/csukuangfj/openfst/master/COPYING` |
| ONNX Runtime | MIT，Copyright (c) Microsoft Corporation | `https://raw.githubusercontent.com/microsoft/onnxruntime/main/LICENSE` |
| llama.cpp / ggml b13002 | MIT，Copyright (c) 2023-2026 The ggml authors | `https://raw.githubusercontent.com/ggml-org/llama.cpp/master/LICENSE` |
| Apache Commons Compress 1.27.1 | Apache-2.0 + NOTICE | `https://raw.githubusercontent.com/apache/commons-compress/rel/commons-compress-1.27.1/NOTICE.txt` |
| AndroidX / Compose / Kotlin / kotlinx.coroutines / OkHttp / Okio / Tink | Apache-2.0 | 公开已知许可（本次未逐一打开仓库页面） |

---

## 四、应用内许可展示（已实现）

- `app/src/main/assets/licenses/licenses.json`：16 项，字段 `name, usage, license, url, file`；
- 每个组件一个全文 txt：头部写明组件、作者 / 版权、出处、使用版本，正文为许可全文（Apache-2.0 / MIT / GPL-3.0 / OpenRAIL-M / FunASR 协议）；
- `ui/LicensesScreen.kt`：`LicensesScreen(onBack: () -> Unit)`，顶部说明“语音识别、翻译、朗读均在本机完成”，列表显示组件名、用途、许可名，点开显示全文；
- `legal/LicenseIndex.kt`：纯 Kotlin 的 licenses.json 解析器；`app/src/test/.../LicenseIndexTest.kt` 覆盖正常解析、转义、错误格式，并检查真实索引中的每个文件都存在、Supertonic 全文含 Attachment A。

**尚未接入导航**（按要求本次不修改现有文件）。接入方式：在 `MainActivity` 的 `Screen` 枚举加 `LICENSES`，用 `Box(pageInsets) { LicensesScreen(onBack = { screen = Screen.SETTINGS }) }` 包裹，并在设置页底部加“开源许可”“隐私政策”“用户协议”入口。

---

## 五、上线前待办

| 优先级 | 事项 | 负责人 |
|--------|------|--------|
| P0 | 决定 eSpeak NG（GPL-3.0）的处理方案（3.7） | 用户决定 + 工程 |
| P0 | 决定泰语识别模型去留（3.3） | 用户决定 |
| P0 | 商用发布前解决 Matcha 中文朗读许可不明问题（联系作者授权或换模型，3.6）；MMS 泰语（CC-BY-NC）仅限非商用 | 用户决定 + 工程 |
| P0 | 把用户协议（含 OpenRAIL-M 用途限制）、隐私政策接入 App（首次启动或设置页）并提供网页版链接 | 工程 |
| P1 | 发送 FunASR 确认邮件并存档回复（3.1） | 用户 |
| P1 | 向越南语模型作者、SpeechColab 发函确认（3.2、3.3） | 用户 |
| P1 | 人工比对 Supertonic 3 的 Hugging Face LICENSE 原文（3.4） | 工程 |
| P2 | CI 存档 `releaseRuntimeClasspath` 依赖树，补齐传递依赖许可 | 工程 |
| P2 | 每次升级 sherpa-onnx / llama.cpp / 模型时重跑本审计 | 工程 |
