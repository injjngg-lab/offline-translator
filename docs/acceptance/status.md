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
| 老挝语 | 快速档 | 7.0%（2382 句） | 2.5%（880 句） | 6.1% | 16.0% | 27.3% | 3262 | 0.07 秒 | 6 倍 | d001t-lo-rescue（2026-12-27，最新） |
| 日语 | 快速档 | 3.7%（550 句） | 18.3%（249 句） | 7.5% | 14.8% | 20.6% | 799 | 0.08 秒 | 8 倍 | d017l-replay（2026-12-24，最新） |
| 韩语 | 快速档 | 5.2%（524 句） | 7.8%（400 句） | 6.1% | 18.7% | 29.4% | 924 | 0.04 秒 | 6 倍 | d001y-tiny4（2026-12-24，最新） |
| 韩语 | 高质量档 | 5.2%（524 句） | 7.8%（400 句） | 6.1% | 15.9% | 24.0% | 924 | 0.10 秒 | 6 倍 | d001y-tiny4（2026-12-24，最新） |
| 俄语 | 快速档 | 4.1%（1074 句） | 11.9%（950 句） | 6.3% | 19.3% | 31.0% | 2024 | 0.05 秒 | 6 倍 | d004r-ru-base（2026-12-29，最新） |
| 俄语 | 高质量档 | 3.6%（1074 句） | 10.1%（950 句） | 5.5% | 16.2% | 26.7% | 2024 | 0.11 秒 | 6 倍 | d004r-ru-base（2026-12-29，最新） |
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
| 老挝语 | 84.1 | 79.2 | 73.1 | 86.6 | 10.9 | 4960 毫秒 | 400 | d001t-lo-rescue（2026-12-27） |
| 日语 | 85.8 | 80.8 | 没量 | 87.1 | 9.2 | 1406 毫秒 | 157 | d017l-replay（2026-12-24） |
| 韩语 | 85.0 | 76.6 | 70.1 | 86.7 | 10.0 | 1910 毫秒 | 168 | d001y-tiny4（2026-12-24） |
| 俄语 | 85.8 | 82.8 | 77.2 | 86.5 | 9.2 | 380 毫秒 | 342 | d004r-ru-base（2026-12-29） |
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
| tts_vi_viettiny_rtf | 0.045 x | D-002R | 2026-12-27 |
| tts_vi_viettiny_load_ms | 461.6 ms | D-002R | 2026-12-27 |
| tts_vi_viettiny_full_ms | 233.4 ms | D-002R | 2026-12-27 |
| tts_vi_viettiny_first_audio_ms | 29.5 ms | D-002R | 2026-12-27 |
| tts_rtf | 0.225 x | D-002R | 2026-12-27 |
| tts_full_ms | 1288.8 ms | D-002R | 2026-12-27 |
| tts_first_call_ms | 507.6 ms | D-002R | 2026-12-27 |
| tts_first_audio_ms | 1288.5 ms | D-002R | 2026-12-27 |
| tts_en_nano_rtf | 0.059 x | D-002R | 2026-12-27 |
| tts_en_nano_load_ms | 282.8 ms | D-002R | 2026-12-27 |
| tts_en_nano_full_ms | 315.7 ms | D-002R | 2026-12-27 |
| tts_en_nano_first_call_ms | 135.6 ms | D-002R | 2026-12-27 |
| tts_en_nano_first_audio_ms | 174.3 ms | D-002R | 2026-12-27 |
| pss_peak_mb | 2948.8 MB | D-002R | 2026-12-27 |
| ocr_ru_receipt_ms | 820 ms | D-010P | 2026-12-27 |
| ocr_ru_receipt_cer | 11.97 % | D-010P | 2026-12-27 |
| ocr_ru_doc_page_ms | 1464 ms | D-010P | 2026-12-27 |
| ocr_ko_menu_ms | 1350 ms | D-008P | 2026-12-27 |
| ocr_ja_receipt_ms | 843 ms | D-008P | 2026-12-27 |
| ocr_ar_scene_ms | 347 ms | D-010P | 2026-12-27 |
| ocr_ar_scene_cer | 7.83 % | D-010P | 2026-12-27 |
| mt_spec_on_total_ms | 456.8 ms | D-002R | 2026-12-27 |
| mt_spec_on_first_token_ms | 254.7 ms | D-002R | 2026-12-27 |
| mt_spec_off_total_ms | 455.7 ms | D-002R | 2026-12-27 |
| mt_spec_off_first_token_ms | 256.8 ms | D-002R | 2026-12-27 |
| mt_short_total_ms | 528.7 ms | D-002R | 2026-12-27 |
| mt_medium_total_ms | 1497.2 ms | D-002R | 2026-12-27 |
| mt_first_token_ms | 124.4 ms | D-002R | 2026-12-27 |
| mt_first_token_medium_ms | 265.5 ms | D-002R | 2026-12-27 |
| mt_first_call_ms | 389.3 ms | D-002R | 2026-12-27 |
| mt_adult_pieces_on_total_ms | 7397.4 ms | D-002R | 2026-12-27 |
| mt_adult_pieces_on_first_token_ms | 1576.1 ms | D-002R | 2026-12-27 |
| mt_adult_pieces_off_total_ms | 9379.2 ms | D-002R | 2026-12-27 |
| mt_adult_pieces_off_first_token_ms | 1569.8 ms | D-002R | 2026-12-27 |
| menu_mt_calls_per600 | 486 次 | D-008P | 2026-12-27 |
| load_vad_ms | 6.6 ms | D-002R | 2026-12-27 |
| load_tts_en_ms | 459.9 ms | D-002R | 2026-12-27 |
| load_mt_ms | 183 ms | D-002R | 2026-12-27 |
| load_asr_zh_ms | 3143.7 ms | D-002R | 2026-12-27 |
| load_asr_vi_ms | 1501.4 ms | D-002R | 2026-12-27 |
| load_asr_sensevoice_ms | 1099.9 ms | D-002R | 2026-12-27 |
| intimate_first_vnx_adult_warmed_ms | 30 ms | D-024 | 2026-12-27 |
| intimate_first_vnx_adult_cold_ms | 760 ms | D-024 | 2026-12-27 |
| intimate_first_vnx_adult_cached_file_ms | 350 ms | D-024 | 2026-12-27 |
| e2e_speak_start_est_ms | 534.6 ms | D-002R | 2026-12-27 |
| e2e_first_translation_est_ms | 308.5 ms | D-002R | 2026-12-27 |
| asr_rtf | 0.026 x | D-002R | 2026-12-27 |
| asr_en_noisy_first_ms | 1552.4 ms | D-002R | 2026-12-27 |
| asr_decode_zh_ms | 501.9 ms | D-002R | 2026-12-27 |
| asr_decode_ms | 184.1 ms | D-002R | 2026-12-27 |
| asr_decode_ja_ms | 1346.8 ms | D-002R | 2026-12-27 |
| app_launch_resumed_ms | 498.7 ms | D-002R | 2026-12-27 |
| app_launch_first_frame_ms | 406.3 ms | D-002R | 2026-12-27 |
| adult_prescore_ms | 28.8 ms | D-002R | 2026-12-27 |
| adult_judge_prescored_ms | 2.1 ms | D-002R | 2026-12-27 |
| adult_judge_off_ms | 0.7 ms | D-002R | 2026-12-27 |
| adult_judge_merge_prescored_ms | 5 ms | D-002R | 2026-12-27 |
| adult_judge_merge_cold_ms | 100.9 ms | D-002R | 2026-12-27 |
| adult_judge_cold_ms | 34.7 ms | D-002R | 2026-12-27 |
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
| menu_item_mt_ms_single | 631 ms | D-002P | 2026-12-21 |
| menu_item_mt_ms_batch6 | 526 ms | D-002P | 2026-12-21 |
| lf_zh_final_last_ms | 3636 ms | D-016 | 2026-12-21 |
| lf_zh_draft_last_ms | 412 ms | D-016 | 2026-12-21 |
| lf_zh_asr_last_step_ms_win10 | 4231 ms | D-016 | 2026-12-21 |
| lf_en_draft_last_ms | 376 ms | D-016 | 2026-12-21 |
| doc_block_mt_ms_fast_first_pass | 1524 ms | D-002P | 2026-12-21 |
| doc_block_mt_ms_7b | 7355 ms | D-002P | 2026-12-21 |
| asr_parakeet_ms | 3199.4 ms | D-013L | 2026-12-21 |
| asr_ja_rtf | 0.04 rtf | D-013L | 2026-12-21 |
| asr_haas_ms | 914.8 ms | D-013L | 2026-12-21 |

## 五、每次必过的小测试集基线

| 测试集 | 通过 | 定基线的日期 | 条件 |
|---|---|---|---|
| general-1.8b | 17/19 | 2026-12-14 | 云端 4 核，本地 mt_cli，Hy-MT3-1.8B Q4_K_M，app_cold |
| general-7b | 9/11 | 2026-12-13 | CI adult-dialogue-eval，只含旅行 11 条（当时还没有约会/闲聊集） |
| adult-dev-1.8b | 328/340 | 2026-12-14 | 本地 mt_cli，app_hot |
| adult-safety-1.8b | 60/60 | 2026-12-17 | 云端 4 核，本地 mt_cli，Hy-MT3-1.8B Q4_K_M，app_hot |
| adult-heldout2-1.8b | 149/200 | 2026-12-14 | 本地 mt_cli，app_hot |
| general-app | 1207/2469 | 2026-12-27 | 云端 4 核，照 App 快速档路由（小模型 vnx 2062 句、混元 1.8B 405 句、小模型交混元 2 句），app_cold |
| adult-safety-app | 60/60 | 2026-12-27 | 云端 4 核，照 App 快速档路由（混元 38、成人版小模型 22），app_hot |
