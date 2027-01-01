# 整链路测试：真人录音数据集汇总

每种语言打包为 release `speech-e2e` 下的 `real-{lang}.tar.gz`（解开是 `{lang}/manifest.jsonl`、`{lang}/voices.jsonl`、`{lang}/wav/...`）。全部为母语者真人录音 + 人工转写，16 kHz 单声道 wav，长于 30 秒、短于 1 秒的已丢弃。抽样种子固定（20261214），可重复。

| 语言 | 句数 | 小时 | 音色参考 | 风格分布 |
|---|---|---|---|---|
| 中文 zh | 2544 | 5.36 | 16（female:8, male:8） | read 1344, conversational 500, accented 400, spontaneous 300 |
| 英语 en | 2487 | 4.96 | 16（female:8, male:8） | read 1147, accented 670, conversational 200, phone 200, spontaneous 150, noisy 120 |
| 日语 ja | 1499 | 3.72 | 16（female:8, male:8） | read 1050, spontaneous 400, conversational 49 |
| 越南语 vi | 2000 | 4.68 | 16（female:8, male:8） | read 1000, spontaneous 500, accented 200, conversational 150, noisy 150 |
| 泰语 th | 1861 | 4.15 | 16（female:8, male:8） | read 1411, noisy 300, accented 150 |
| 印地语 hi | 2017 | 4.69 | 16（female:8, male:8） | read 917, conversational 450, spontaneous 350, accented 300 |
| 韩语 ko | 1406 | 3.03 | 16（female:8, male:8） | read 806, conversational 350, spontaneous 250 |
| 马来语 ms | 1549 | 3.07 | 16（female:8, male:8） | conversational 800, read 749 |
| 老挝语 lo | 3262 | 11.18 | 16（female:13, male:3） | read 2382, accented 680, spontaneous 200 |
| 俄语 ru | 缺 | | | |
| 西班牙语 es | 1857 | 5.02 | 16（female:8, male:8） | read 1357, spontaneous 500 |
| 葡萄牙语 pt | 1914 | 4.46 | 16（female:8, male:8） | read 1314, spontaneous 600 |
| 法语 fr | 缺 | | | |
| 德语 de | 缺 | | | |
| 阿拉伯语 ar | 缺 | | | |
| 印尼语 id | 缺 | | | |
| 菲律宾语 tl | 缺 | | | |

## 中文（zh）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 944 | 183.9 | read 944 | — | male 661, female 283 | — | 0 | 944 |
| wenetspeech_net | 300 | 17.8 | spontaneous 300 | — | ? 300 | — | 0 | 0 |
| wenetspeech_meeting | 250 | 26.8 | conversational 250 | — | ? 250 | — | 0 | 0 |
| kespeech | 400 | 37.9 | accented 400 | 263 | ? 400 | 9 | 0 | 0 |
| magicdata_ramc | 250 | 14.9 | conversational 250 | 78 | female 111, male 139 | 1 | 0 | 0 |
| covost_zh_en | 400 | 40.3 | read 400 | 293 | ? 400 | — | 0 | 400 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `wenetspeech_net`：TwinkStart/WenetSpeech — WenetSpeech test_net：网络视频/播客，多场景含噪
- `wenetspeech_meeting`：TwinkStart/WenetSpeech — WenetSpeech test_meeting：真实会议远场
- `kespeech`：TwinkStart/KeSpeech — KeSpeech：8 大方言区口音普通话（东北/西南/江淮/中原/冀鲁/兰银/胶辽/北京）
- `magicdata_ramc`：EaseZh/magicdata_ramc — MagicData-RAMC：手机录制的自由对话（EaseZh 转存）
- `covost_zh_en`：fixie-ai/covost2 — CoVoST 2 中→英：Common Voice 中文朗读 + 专业人工英文译文（中文作源语言的人工参考）

## 英语（en）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 647 | 106.5 | read 647 | — | female 412, male 235 | — | 646 | 0 |
| edacc | 350 | 43.9 | accented 350 | 32 | female 217, male 133 | 15 | 0 | 0 |
| ami_ihm | 200 | 13.1 | conversational 200 | 12 | ? 200 | — | 0 | 0 |
| earnings22 | 200 | 26.3 | phone 200 | 14 | ? 200 | — | 0 | 0 |
| svarah | 200 | 22.2 | accented 200 | — | ? 200 | 1 | 0 | 0 |
| nigerian_en | 120 | 17.7 | accented 120 | 120 | ? 120 | 1 | 0 | 0 |
| peoples_speech | 150 | 15.4 | spontaneous 150 | — | ? 150 | — | 0 | 0 |
| chime6 | 120 | 4.8 | noisy 120 | — | ? 120 | — | 0 | 0 |
| covost_en_zh | 500 | 47.7 | read 500 | 500 | ? 500 | — | 500 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `edacc`：edinburghcstr/edacc — EdAcc：40+ 种口音英语的自然对话（视频通话）
- `ami_ihm`：edinburghcstr/ami — AMI 会议（头戴麦）
- `earnings22`：distil-whisper/earnings22 — Earnings-22：全球公司财报电话会，多国口音
- `svarah`：Bhargav0044/svarah1 — Svarah（印度 65 地区口音英语；ai4bharat 原版 gated，用公开转存）
- `nigerian_en`：benjaminogbonna/nigerian_accented_english_dataset — 尼日利亚口音英语朗读
- `peoples_speech`：MLCommons/peoples_speech — People's Speech：公开演讲/访谈录音
- `chime6`：addyo07/noisy-hinglish-asr — CHiME-6 家庭聚餐真实噪声对话（addyo07 汇编）
- `covost_en_zh`：fixie-ai/covost2 — CoVoST 2 英→中：Common Voice 英语朗读（多口音）+ 专业人工中文译文

## 日语（ja）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 650 | 141.9 | read 650 | — | male 571, female 79 | — | 649 | 650 |
| reazonspeech | 400 | 41.1 | spontaneous 400 | — | ? 400 | — | 0 | 0 |
| commonvoice | 250 | 21.2 | read 250 | — | ? 250 | — | 0 | 0 |
| hth_casual | 49 | 4.9 | conversational 49 | 4 | female 40, male 9 | — | 0 | 0 |
| jsut_jvs_cv | 150 | 14.4 | read 150 | — | ? 150 | — | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `reazonspeech`：japanese-asr/ja_asr.reazonspeech_test — ReazonSpeech：电视节目真人语音
- `commonvoice`：japanese-asr/ja_asr.common_voice_8_0 — Common Voice 8 日语朗读
- `hth_casual`：HTH-inc/japanese-casual-conversational-speech-golden-dataset-preview — 日常口语（含方言），说话人带性别/年龄
- `jsut_jvs_cv`：sin2piusc/CSS10_jsss_jvs_cv — JSUT/JSSS/JVS/CV 混合朗读

## 越南语（vi）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 850 | 176.3 | read 850 | — | male 850 | — | 848 | 850 |
| bud500 | 250 | 10.7 | spontaneous 250 | — | ? 250 | — | 0 | 0 |
| gigaspeech2 | 250 | 36.0 | spontaneous 250 | — | ? 250 | — | 0 | 0 |
| lsvsc | 200 | 22.8 | accented 200 | — | female 72, male 93, ? 35 | 5 | 0 | 0 |
| vietmed | 150 | 15.8 | conversational 150 | 27 | ? 150 | — | 0 | 0 |
| fpt_fosd | 150 | 9.9 | noisy 150 | — | ? 150 | — | 0 | 0 |
| vivos | 150 | 9.1 | read 150 | — | ? 150 | — | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `bud500`：Nampfiev1995/viet_bud500-opus — Bud500：播客/YouTube，南北中口音（原版 gated，用公开 opus 转存）
- `gigaspeech2`：doof-ferb/gigaspeech2_vie — GigaSpeech2 越南语测试集（YouTube，人工校对）
- `lsvsc`：doof-ferb/LSVSC — LSVSC：标注南/北/中方言、性别
- `vietmed`：doof-ferb/VietMed_labeled — VietMed：医疗场景真实对话
- `fpt_fosd`：doof-ferb/fpt_fosd — FPT Open Speech：自然环境录音
- `vivos`：nam24082003/viet_vivos — VIVOS 安静环境朗读

## 泰语（th）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 1011 | 199.4 | read 1011 | — | female 1011 | — | 1009 | 1011 |
| lotusdis | 300 | 9.4 | noisy 300 | 61 | male 177, female 123 | — | 0 | 0 |
| commonvoice | 250 | 20.6 | read 250 | 250 | ? 224, female 14, male 12 | — | 0 | 0 |
| gowajee | 150 | 7.1 | read 150 | — | ? 150 | — | 0 | 0 |
| thai_elderly | 150 | 12.6 | accented 150 | — | ? 150 | 1 | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `lotusdis`：nectec/LOTUSDIS — LOTUSDIS：远场麦克风自然对话
- `commonvoice`：fixie-ai/common_voice_17_0 — Common Voice 17 众包朗读（fixie-ai 转存，非 gated）
- `gowajee`：huangjianbyte2024/thai_gowajee_corpus — Gowajee：语音助手指令
- `thai_elderly`：huangjianbyte2024/thai_Elderly_Speech_dataset — 泰国老年人语音（医疗/智能家居）

## 印地语（hi）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 417 | 80.0 | read 417 | — | female 208, male 209 | — | 416 | 417 |
| mucs_hinglish | 350 | 40.5 | spontaneous 350 | 30 | ? 350 | 1 | 0 | 0 |
| indicvoices_conv | 300 | 30.6 | conversational 300 | 279 | ? 300 | — | 0 | 0 |
| lahaja | 300 | 41.3 | accented 300 | 252 | male 164, female 136 | 18 | 0 | 0 |
| indicvoices_r | 150 | 22.4 | conversational 150 | 150 | male 83, female 67 | — | 0 | 0 |
| csfleurs_hineng | 200 | 38.1 | read 200 | — | ? 200 | 1 | 0 | 0 |
| commonvoice | 200 | 16.1 | read 200 | 17 | ? 72, male 106, female 22 | — | 0 | 0 |
| shrutilipi | 100 | 12.4 | read 100 | — | ? 100 | — | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `mucs_hinglish`：dianavdavidson/MUCS-Hinglish — MUCS 2021 印地语-英语夹杂
- `indicvoices_conv`：addyo07/noisy-hinglish-asr — IndicVoices 测试集即兴/对话（addyo07 汇编，干净版）
- `lahaja`：tiny-aya-translate/lahaja-eval — Lahaja：印度各邦口音印地语（原版 gated，用公开转存）
- `indicvoices_r`：SPRINGLab/IndicVoices-R_Hindi — IndicVoices-R 印地语（即兴+朗读）
- `csfleurs_hineng`：Trelis/cs-fleurs-hineng-read-test — CS-FLEURS 印英夹杂朗读
- `commonvoice`：fixie-ai/common_voice_17_0 — Common Voice 17 众包朗读（fixie-ai 转存，非 gated）
- `shrutilipi`：cmeraki/shrutilipi_hi — Shrutilipi：全印广播电台新闻

## 韩语（ko）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 382 | 80.1 | read 382 | — | female 119, male 263 | — | 380 | 382 |
| ksponspeech_clean | 350 | 22.6 | conversational 350 | — | ? 350 | — | 0 | 0 |
| ksponspeech_other | 250 | 22.0 | spontaneous 250 | — | ? 250 | — | 0 | 0 |
| zeroth | 300 | 46.3 | read 300 | 10 | ? 300 | — | 0 | 0 |
| commonvoice | 124 | 10.9 | read 124 | 14 | ? 39, female 32, male 53 | 2 | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `ksponspeech_clean`：jubang0219/KsponSpeech — KsponSpeech 评测集：自由对话（clean）
- `ksponspeech_other`：jubang0219/KsponSpeech — KsponSpeech 评测集：自由对话（other，难）
- `zeroth`：kresnik/zeroth_korean — Zeroth 韩语朗读
- `commonvoice`：fixie-ai/common_voice_17_0 — Common Voice 17 众包朗读（fixie-ai 转存，非 gated）

## 马来语（ms）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 749 | 135.8 | read 749 | — | male 749 | — | 746 | 749 |
| malay_conv | 800 | 48.4 | conversational 800 | 10 | male 320, female 480 | 1 | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `malay_conv`：malaysia-ai/malay-conversational-speech-corpus — 马来西亚人自由对话（MagicData 开源，malaysia-ai 转存）

## 老挝语（lo）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 2382 | 544.9 | read 2382 | — | male 1303, female 1079 | — | 2373 | 2352 |
| lao_thesis | 600 | 93.0 | accented 600 | 3 | female 200, male 400 | 3 | 0 | 0 |
| lao_thesis_dev | 80 | 13.9 | accented 80 | 6 | male 18, female 62 | 3 | 0 | 0 |
| lao_stt | 200 | 19.0 | spontaneous 200 | — | ? 200 | — | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `lao_thesis`：SiangLao/lao-asr-thesis-dataset — SiangLao 老挝语 ASR 数据集测试集：南/中/北口音、说话人标注、人工转写
- `lao_thesis_dev`：SiangLao/lao-asr-thesis-dataset — SiangLao 老挝语 ASR 数据集 dev 集
- `lao_stt`：KitTzk/lao_stt_training_data — KitTzk 老挝语 STT 数据（口语句子，来源未说明，弱参考）

## 西班牙语（es）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 907 | 184.9 | read 907 | — | male 604, female 303 | — | 905 | 907 |
| commonvoice | 450 | 44.4 | read 450 | 388 | female 73, male 265, ? 112 | 49 | 0 | 0 |
| ciempiess | 500 | 72.1 | spontaneous 500 | 20 | male 255, female 245 | 1 | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `commonvoice`：fixie-ai/common_voice_17_0 — Common Voice 17 众包朗读（fixie-ai 转存，非 gated）
- `ciempiess`：ciempiess/ciempiess_test — CIEMPIESS 测试集：墨西哥电台节目里的自发对话（人工转写，无标点小写），CC BY-SA 4.0

## 葡萄牙语（pt）

| 来源 | 句数 | 分钟 | 风格 | 说话人 | 性别 | 口音种类 | 有中文参考 | 有英文参考 |
|---|---|---|---|---|---|---|---|---|
| fleurs | 914 | 191.7 | read 914 | — | male 914 | — | 911 | 914 |
| commonvoice | 400 | 34.2 | read 400 | 317 | male 127, female 10, ? 263 | 54 | 0 | 0 |
| coraa_mupe | 600 | 41.9 | spontaneous 600 | 18 | female 230, male 370 | 13 | 0 | 0 |

- `fleurs`：google/fleurs — FLEURS 测试集全部（朗读，跨语言平行，带中/英参考译文）
- `commonvoice`：fixie-ai/common_voice_17_0 — Common Voice 17 众包朗读（fixie-ai 转存，非 gated）
- `coraa_mupe`：nilc-nlp/CORAA-MUPE-ASR — CORAA-MUPE：巴西各州出生的普通人口述访谈（只取受访者，按出生州轮转），人工转写

说话人数“—”表示该来源没有说话人标注（FLEURS 只有性别）。
成人向真人语料本轮未纳入：唯一可公开下载的成人向带转写语料是动画/美少女游戏配音（joujiboi/japanese-anime-speech-v2 nsfw），角色年龄无法核实，按“拿不准宁可不用”排除；过滤词表 MINOR_TERMS 已写在 fetch_real.py，以后加入成人来源会自动套用。
