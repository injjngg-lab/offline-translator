# D-001M 模型调用方式核对：新旧对话模板对比（2026-12-23）

本机 4 核、同一份推理代码（tests/host/mt_cli），测试句 = 大规模翻译测试集固定小子集的 1/6（`run_eval.py --subset fixed --shard 1/6`）。

- `hy18-L0`：混元 Hy-MT3-1.8B Q4_K_M，新拼法（官方模板）；`hy18-L1`：旧拼法（`MT_LEGACY_TEMPLATE=1`）。报告 `hy18-template-ab.md`（new=L0，old=L1）。
- `mil-L1`：MiLMMT-46-4B Q4_K_M 旧拼法（混元格式 + “Chinese”）；`mil-L0`：只修模板；`mil-S`：修模板 + “Chinese (Simplified)”（App 现在的写法）。报告 `milmmt-template-ab.md`。
- 逐条结果 `*.jsonl.gz`：id、方向、类别、译文、耗时。核对表见 docs/acceptance/model-call-audit.md。
