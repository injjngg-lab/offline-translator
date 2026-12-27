# 现状总表（自动生成，勿手改）

各语言现在的识别、翻译、速度水平。由 `python3 tests/acceptance/status_table.py` 从已留档的测试记录算出，同步测试记录（`sync_records.py`）时自动重算；想换“现用”的那份测试，改 `tests/acceptance/status_sources.json`。

怎么读：只算真人录音，合成语音不算；每格后面写了用的是哪份测试、哪天的。云端机器上量的速度只能互相比，手机上的快慢以真机为准。

## 一、识别错误率（真人录音，按 App 的方式切段和识别）

目标是日常环境 1% 以下。“离目标”是安静时的错误率除以目标。“速度”是每 1 秒录音识别要用多少秒。

安静条件拆成两栏：“清楚朗读”是照着稿子念的录音，最接近对着手机清楚说话；“自由聊天和口音”是开会、电话、聚餐、访谈、带口音、专业问诊这类，最难。两栏按句数合，“安静合计”按字词数合，所以合计不一定正好落在两栏中间。

| 语言 | 档位 | 安静·清楚朗读 | 安静·自由聊天和口音 | 安静合计 | 外放 | 嘈杂 | 每种条件句数 | 速度 | 离目标 | 用的测试 |
|---|---|---|---|---|---|---|---|---|---|---|
| 普通话 | 快速档 | 8.4%（400 句） | 7.6%（800 句） | 7.7% | 27.5% | 39.6% | 1200 | 0.04 秒 | 8 倍 | d035l-xm-big（2026-12-24，点名） |
| 普通话 | 高质量档 | 10.6%（300 句） | 9.8%（600 句） | 9.4% | 26.2% | 38.3% | 900 | 0.25 秒 | 9 倍 | d001d-cut1（2026-12-25，最新） |
| 英语 | 快速档 | 10.5%（300 句） | 19.0%（990 句） | 16.8% | 28.8% | 35.9% | 1290 | 0.20 秒 | 17 倍 | d001d-cut1（2026-12-25，最新） |
| 英语 | 高质量档 | 5.4%（1100 句） | 16.5%（1340 句） | 11.5% | 20.6% | 29.7% | 2440 | 0.18 秒 | 12 倍 | d002e-hotword（2026-12-22，最新） |
| 越南语 | 快速档 | 7.8%（350 句） | 10.2%（900 句） | 10.3% | 22.2% | 34.5% | 1250 | 0.04 秒 | 10 倍 | d017l-replay（2026-12-24，最新） |
| 越南语 | 高质量档 | 6.5%（350 句） | 10.1%（900 句） | 9.9% | 16.9% | 27.7% | 1250 | 0.12 秒 | 10 倍 | d017l-replay（2026-12-24，最新） |
| 泰语 | 快速档 | 21.8%（550 句） | 61.2%（350 句） | 25.5% | 41.6% | 45.3% | 900 | 0.04 秒 | 26 倍 | d017l-replay（2026-12-24，最新） |
| 老挝语 | 快速档 | 7.9%（200 句） | 1.9%（480 句） | 4.3% | 12.0% | 24.3% | 680 | 0.06 秒 | 4 倍 | d001y-tiny2（2026-12-24，最新） |
| 日语 | 快速档 | 3.7%（550 句） | 18.3%（249 句） | 7.5% | 14.8% | 20.6% | 799 | 0.08 秒 | 8 倍 | d017l-replay（2026-12-24，最新） |
| 韩语 | 快速档 | 5.2%（524 句） | 7.8%（400 句） | 6.1% | 18.7% | 29.4% | 924 | 0.04 秒 | 6 倍 | d001y-tiny4（2026-12-24，最新） |
| 韩语 | 高质量档 | 5.2%（524 句） | 7.8%（400 句） | 6.1% | 15.9% | 24.0% | 924 | 0.10 秒 | 6 倍 | d001y-tiny4（2026-12-24，最新） |
| 印地语（暂缓） | 快速档 | 18.6%（917 句） | 33.2%（1100 句） | 24.3% | 36.3% | 52.0% | 2017 | 0.09 秒 | 24 倍 | d006l（2026-12-16，最新） |
| 印地语（暂缓） | 高质量档 | 31.8%（917 句） | 42.1%（1100 句） | 34.6% | 43.4% | 没量 | 2017 | 0.35 秒 | 35 倍 | base-real（2026-12-14，最新） |
| 马来语（暂缓） | 快速档 | 27.8%（503 句） | 71.8%（536 句） | 41.8% | 66.6% | 没量 | 1039 | 0.18 秒 | 42 倍 | base-real（2026-12-14，最新） |
| 马来语（暂缓） | 高质量档 | 16.0%（503 句） | 59.6%（536 句） | 29.8% | 50.9% | 没量 | 1039 | 0.43 秒 | 30 倍 | base-real（2026-12-14，最新） |

点名的测试后面还有更新的结果没采用：
- 普通话快速档：现用 d035l-xm-big；比它新但没采用的有 d001d-cut1、d001d-cut0。原因：快速档普通话现用小米模型（D-035L）；之后两份切段对比测试识别用的还是旧的 SenseVoice。

## 二、识别之后翻译的分数（整链路，快速档）

目标 95 分。分数是 COMET。“原文直接翻”是不经过识别、拿正确原文去翻的分数，也就是识别全对时的上限。注意：这套测试翻译一步用的是混元 1.8B，不是快速档平时用的小模型（第七轮排查 N1）；测试改成和 App 一致后删掉这句。

| 说话的语言 | 安静 | 外放 | 嘈杂 | 原文直接翻 | 离目标 | 每句翻译用时 | 句数 | 用的测试 |
|---|---|---|---|---|---|---|---|---|
| 普通话 | 81.3 | 71.2 | 66.7 | 85.1 | 13.7 | 1760 毫秒 | 368 | d035l-xm-big（2026-12-24） |
| 英语 | 84.2 | 77.9 | 76.8 | 89.2 | 10.8 | 932 毫秒 | 283 | d001d-cut1（2026-12-25） |
| 越南语 | 79.0 | 71.8 | 没量 | 86.9 | 16.0 | 1536 毫秒 | 163 | d017l-replay（2026-12-24） |
| 泰语 | 80.3 | 75.0 | 没量 | 85.3 | 14.7 | 2141 毫秒 | 166 | d017l-replay（2026-12-24） |
| 老挝语 | 84.2 | 79.6 | 没量 | 86.9 | 10.8 | 2294 毫秒 | 193 | d001y-tiny2（2026-12-24） |
| 日语 | 85.8 | 80.8 | 没量 | 87.1 | 9.2 | 1406 毫秒 | 157 | d017l-replay（2026-12-24） |
| 韩语 | 85.0 | 76.6 | 70.1 | 86.7 | 10.0 | 1910 毫秒 | 168 | d001y-tiny4（2026-12-24） |
| 印地语（暂缓） | 80.9 | 74.7 | 62.8 | 84.6 | 14.1 | 2080 毫秒 | 263 | d006l（2026-12-16） |
| 马来语（暂缓） | 68.6 | 55.1 | 没量 | 85.3 | 26.4 | 947 毫秒 | 423 | base-real（2026-12-14） |

## 三、译文地道不地道（地道尺子）

来自 test-records/natural/2026-12-25-base/score.md，裁判按“先看整句意思对不对，再看地道”打分。

| 模型 | 方向 | 整句意思对 | 又对又地道 | 句数 |
|---|---|---|---|---|
| 快速档小模型 | en-zh | 62% | 17% | 48 |
| 快速档小模型 | zh-en | 67% | 35% | 48 |
| 混元1.8B | en-zh | 52% | 23% | 48 |
| 混元1.8B | zh-en | 71% | 42% | 48 |

## 四、各段耗时（每个指标最新一轮）

来自 tests/acceptance/history/perf.json，只列最近几个有记录的日子；名字是测试里的指标名。

| 指标 | 数值 | 轮次 | 日期 |
|---|---|---|---|
| load_asr_zh_ms | 3564 ms | D-035L | 2026-12-25 |
| live_zh_tr_first | 7.3 s | D-035L | 2026-12-25 |
| live_zh_src_first | 1.6 s | D-035L | 2026-12-25 |
| live_zh_pss_mb | 3329 MB | D-035L | 2026-12-25 |
| live_ja_pss_mb | 5152 MB | D-035L | 2026-12-25 |
| asr_zh_first_call_ms | 2674 ms | D-035L | 2026-12-25 |
| asr_lo_rtf | 0.068 x | D-001Y | 2026-12-25 |
| asr_ko_rtf | 0.069 x | D-001Y | 2026-12-25 |
| live_zh_source_max_gap | 2.3 s | D-033L | 2026-12-24 |
| live_zh_first_translation | 6.6 s | D-033L | 2026-12-24 |
| live_zh_first_source | 1.6 s | D-033L | 2026-12-24 |
| live_ja_source_max_gap | 8.6 s | D-033L | 2026-12-24 |
| live_ja_first_source | 1.4 s | D-033L | 2026-12-24 |
| live_en_translation_max_gap | 6.6 s | D-033L | 2026-12-24 |
| live_en_source_max_gap | 2.2 s | D-033L | 2026-12-24 |
| live_en_first_translation | 4.7 s | D-033L | 2026-12-24 |
| live_en_first_source | 1.7 s | D-033L | 2026-12-24 |
| caption_zh_show_p90 | 1.408 s | D-013V | 2026-12-24 |
| caption_zh_show_p50 | 0.801 s | D-013V | 2026-12-24 |
| caption_zh_final_p50 | 2.164 s | D-013V | 2026-12-24 |
| caption_en_show_p90 | 1.45 s | D-013V | 2026-12-24 |
| caption_en_show_p50 | 0.744 s | D-013V | 2026-12-24 |
| caption_en_final_p50 | 2.353 s | D-013V | 2026-12-24 |
| replay_mid_seg_median | 10.2 s | D-027L | 2026-12-23 |
| replay_mid_seg_max | 11.8 s | D-027L | 2026-12-23 |
| replay_mid_m60_recorded | 282 s | D-029L | 2026-12-23 |
| replay_light_seg_max | 11.6 s | D-027L | 2026-12-23 |
| replay_heavy_seg_max | 11.8 s | D-027L | 2026-12-23 |
| replay_heavy_m60_rumble_recorded | 275.8 s | D-029L | 2026-12-23 |
| replay_heavy_m60_recorded | 279.9 s | D-029L | 2026-12-23 |
| lo_real_cer_phone | 22.5 % | D-016L-lo | 2026-12-23 |
| lo_real_cer_noisy | 39.7 % | D-016L-lo | 2026-12-23 |
| lo_asr_rtf | 0.098 rtf | D-016L-lo | 2026-12-23 |
| live_zh_src_gap | 3.7 s | D-026L | 2026-12-23 |
| live_zh_sep_src_gap | 3.4 s | D-024L | 2026-12-23 |
| live_zh_sep_done_after | 3.3 s | D-024L | 2026-12-23 |
| live_zh_mt_gap | 7.2 s | D-026L | 2026-12-23 |
| live_zh_first_src | 1.6 s | D-026L | 2026-12-23 |
| live_zh_first_mt | 7.2 s | D-026L | 2026-12-23 |
| live_zh_done_after | 4.5 s | D-025L | 2026-12-23 |
| live_ja_src_gap | 7.8 s | D-026L | 2026-12-23 |
| live_ja_sep_src_gap | 11.3 s | D-024L | 2026-12-23 |
| live_ja_sep_done_after | 12.3 s | D-024L | 2026-12-23 |
| live_ja_first_src | 1.5 s | D-026L | 2026-12-23 |
| live_ja_done_after | 11.2 s | D-025L | 2026-12-23 |
| live_en_src_gap | 2.5 s | D-026L | 2026-12-23 |
| live_en_mt_gap | 7.5 s | D-026L | 2026-12-23 |
| live_en_first_src | 1.7 s | D-026L | 2026-12-23 |
| live_en_first_mt | 4.7 s | D-026L | 2026-12-23 |
| idle_asr_zh_6s | 462 ms | D-024L | 2026-12-23 |
| idle_asr_ja_7s | 1060 ms | D-024L | 2026-12-23 |
| idle_asr_en_7s | 190 ms | D-024L | 2026-12-23 |
| ocr_rec_ms | 869 ms | D-005P | 2026-12-22 |
| ocr_det_ms | 377 ms | D-005P | 2026-12-22 |
| live_ja_first_mt | 3.6 s | D-022L | 2026-12-22 |
| lf_zh_src_wait | 3.4 s | D-020L | 2026-12-22 |
| lf_zh_mt_wait | 3.9 s | D-020L | 2026-12-22 |
| lf_en_src_wait | 1.8 s | D-020L | 2026-12-22 |
| lf_en_mt_wait | 3 s | D-020L | 2026-12-22 |
| lf_en_final_last_ms | 376 ms | D-016B | 2026-12-22 |
| lf_en_asr_last_step_ms_vnx_win20 | 272 ms | D-017L | 2026-12-22 |
| lf_en_asr_last_step_ms_vnx_win10 | 226 ms | D-017L | 2026-12-22 |
| lf_en_asr_last_step_ms_parakeet_win20 | 819 ms | D-017L | 2026-12-22 |
| lf_en_asr_last_step_ms_parakeet_win10 | 646 ms | D-017L | 2026-12-22 |
| ko_std_noisy_asr_rtf | 0.059 rtf | D-014L | 2026-12-22 |
| ko_high_asr_rtf | 0.059 rtf | D-014L | 2026-12-22 |
| aec_ms_per_audio_s_after | 20.57 ms | D-016A | 2026-12-22 |
| tts_rtf | 0.155 x | D-002E | 2026-12-21 |
| tts_full_ms | 885 ms | D-002E | 2026-12-21 |
| tts_first_call_ms | 308.1 ms | D-002E | 2026-12-21 |
| tts_first_audio_ms | 884.7 ms | D-002E | 2026-12-21 |
| pss_peak_mb | 2974.7 MB | D-002E | 2026-12-21 |
| mt_spec_on_total_ms | 1910.9 ms | D-002E | 2026-12-21 |
| mt_spec_on_first_token_ms | 1029.4 ms | D-002E | 2026-12-21 |
| mt_spec_off_total_ms | 1917.6 ms | D-002E | 2026-12-21 |
| mt_spec_off_first_token_ms | 1038.7 ms | D-002E | 2026-12-21 |
| mt_short_total_ms | 1299.3 ms | D-002E | 2026-12-21 |
| mt_medium_total_ms | 5932.2 ms | D-002E | 2026-12-21 |
| mt_first_token_ms | 236.6 ms | D-002E | 2026-12-21 |
| mt_first_token_medium_ms | 1138.1 ms | D-002E | 2026-12-21 |
| mt_first_call_ms | 1351.6 ms | D-002E | 2026-12-21 |
| mt_adult_pieces_on_total_ms | 7423.6 ms | D-002E | 2026-12-21 |
| mt_adult_pieces_on_first_token_ms | 1509.8 ms | D-002E | 2026-12-21 |
| mt_adult_pieces_off_total_ms | 8918.2 ms | D-002E | 2026-12-21 |
| mt_adult_pieces_off_first_token_ms | 1548.3 ms | D-002E | 2026-12-21 |
| menu_item_mt_ms_single | 631 ms | D-002P | 2026-12-21 |
| menu_item_mt_ms_batch6 | 526 ms | D-002P | 2026-12-21 |
| load_vad_ms | 9.2 ms | D-002E | 2026-12-21 |
| load_tts_en_ms | 487.1 ms | D-002E | 2026-12-21 |
| load_mt_ms | 188.8 ms | D-002E | 2026-12-21 |
| load_asr_vi_ms | 933.3 ms | D-002E | 2026-12-21 |
| load_asr_sensevoice_ms | 1080.6 ms | D-002E | 2026-12-21 |
| lf_zh_final_last_ms | 3636 ms | D-016 | 2026-12-21 |
| lf_zh_draft_last_ms | 412 ms | D-016 | 2026-12-21 |
| lf_zh_asr_last_step_ms_win10 | 4231 ms | D-016 | 2026-12-21 |
| lf_en_draft_last_ms | 376 ms | D-016 | 2026-12-21 |
| e2e_speak_start_est_ms | 1464.4 ms | D-002E | 2026-12-21 |
| e2e_first_translation_est_ms | 383.2 ms | D-002E | 2026-12-21 |
| doc_block_mt_ms_fast_first_pass | 1524 ms | D-002P | 2026-12-21 |
| doc_block_mt_ms_7b | 7355 ms | D-002P | 2026-12-21 |
| asr_rtf | 0.02 x | D-002E | 2026-12-21 |
| asr_parakeet_ms | 3199.4 ms | D-013L | 2026-12-21 |
| asr_ja_rtf | 0.04 rtf | D-013L | 2026-12-21 |
| asr_haas_ms | 914.8 ms | D-013L | 2026-12-21 |
| asr_en_noisy_first_ms | 1102 ms | D-002E | 2026-12-21 |
| asr_decode_zh_ms | 359.3 ms | D-002E | 2026-12-21 |
| asr_decode_ms | 146.6 ms | D-002E | 2026-12-21 |
| asr_decode_ja_ms | 912.8 ms | D-002E | 2026-12-21 |
| app_launch_resumed_ms | 405.3 ms | D-002E | 2026-12-21 |
| app_launch_first_frame_ms | 271.8 ms | D-002E | 2026-12-21 |
| adult_prescore_ms | 23.7 ms | D-002E | 2026-12-21 |
| adult_judge_prescored_ms | 2.4 ms | D-002E | 2026-12-21 |
| adult_judge_off_ms | 0.8 ms | D-002E | 2026-12-21 |
| adult_judge_merge_prescored_ms | 5.6 ms | D-002E | 2026-12-21 |
| adult_judge_merge_cold_ms | 112.3 ms | D-002E | 2026-12-21 |
| adult_judge_cold_ms | 23.3 ms | D-002E | 2026-12-21 |
| typed_first_token_prepared_ms | 236.9 ms | D-017F | 2026-12-20 |
| typed_first_token_cold_ms | 764.9 ms | D-017F | 2026-12-20 |
| ocr_mt_block_ms | 984 ms | D-001P | 2026-12-20 |
| mt_zh2ar_before_ms | 1655 ms | D-001A | 2026-12-20 |
| mt_zh2ar_after_ms | 165 ms | D-001A | 2026-12-20 |
| mt_ar2zh_before_ms | 1528 ms | D-001A | 2026-12-20 |
| mt_ar2zh_after_ms | 139 ms | D-001A | 2026-12-20 |
| menu_item_mt_ms_terms | 781 ms | D-001P-菜名 | 2026-12-20 |
| menu_item_mt_ms_base | 601 ms | D-001P-菜名 | 2026-12-20 |
| menu_item_mt_ms_app | 434 ms | D-001P-菜名 | 2026-12-20 |
| lid_ar_whisper_base_acc | 96 % | D-001A | 2026-12-20 |
| gloss_zh_us | 9.4 us | D-017 | 2026-12-20 |
| gloss_vi_us | 13.7 us | D-017 | 2026-12-20 |
| gloss_th_us | 26.4 us | D-017 | 2026-12-20 |
| gloss_lo_us | 58.1 us | D-017 | 2026-12-20 |
| gloss_ko_us | 12 us | D-017 | 2026-12-20 |
| gloss_ja_us | 8.2 us | D-017 | 2026-12-20 |
| gloss_hi_us | 40.2 us | D-017 | 2026-12-20 |
| gloss_en_us | 18.6 us | D-017 | 2026-12-20 |
| file_decode_ms_per_s | 31.8 ms | D-017F | 2026-12-20 |
| asr_ar_rtf_fixed_old | 0.651 rtf | D-001A | 2026-12-20 |
| asr_ar_rtf_after | 0.431 rtf | D-001A | 2026-12-20 |
| asr_ar_rtf | 0.365 rtf | D-001A | 2026-12-20 |

## 五、每次必过的小测试集基线

| 测试集 | 通过 | 定基线的日期 | 条件 |
|---|---|---|---|
| general-1.8b | 17/19 | 2026-12-14 | 云端 4 核，本地 mt_cli，Hy-MT3-1.8B Q4_K_M，app_cold |
| general-7b | 9/11 | 2026-12-13 | CI adult-dialogue-eval，只含旅行 11 条（当时还没有约会/闲聊集） |
| adult-dev-1.8b | 328/340 | 2026-12-14 | 本地 mt_cli，app_hot |
| adult-safety-1.8b | 60/60 | 2026-12-17 | 云端 4 核，本地 mt_cli，Hy-MT3-1.8B Q4_K_M，app_hot |
| adult-heldout2-1.8b | 149/200 | 2026-12-14 | 本地 mt_cli，app_hot |
