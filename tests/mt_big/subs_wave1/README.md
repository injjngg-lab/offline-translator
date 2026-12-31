# 第一拨再扩充语言的字幕对照句（土耳其 tr、意大利 it、波斯 fa、孟加拉 bn、乌尔都 ur）

由 `tests/mt_big/build_subs.py` 从 OpenSubtitles 2018 生成（12-30），格式同 `../subs/`，每个方向普通句约 3100～5000 句，两个方向句子不重复；参考是人工字幕译文，偏松，看整句意思。

先放在这里、不放进 `../subs/`：`run_eval.py`、`output_check.py` 等会把 `../subs/` 里所有文件都读进来，而这几种语言 App 还没接（`prompts.LANGS` 里没有）。
接 App 时整个挪进 `../subs/`。成人集要等这几种语言有了成人词表再做。
