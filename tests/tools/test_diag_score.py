#!/usr/bin/env python3
"""diag_score.py 的小测试：用编出来的诊断记录（不含任何真机内容）核对打分和并排对比。

用法：python3 tests/tools/test_diag_score.py
"""
import json
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import diag_score  # noqa: E402


def pack(root, name, version, asr_ms, hard, repeat):
    d = os.path.join(root, name)
    os.makedirs(d)
    t = 1_000_000
    rows = [{"t": t - 500, "kind": "launch", "version": "0.1.0-old"},
            {"t": t - 400, "kind": "turn", "from": "en", "to": "zh", "src": "this old turn must not be counted", "asrMs": 9000, "mtMs": 9000},
            {"t": t, "kind": "launch", "version": version}]
    for sec in range(20):                       # 开麦 20 秒，第 2–9、13–19 秒有人说话
        rows.append({"t": t + 1000 * sec, "kind": "vad", "micMs": 1000 * sec, "micWall": 1, "speech": 1 if 2 <= sec <= 9 or sec >= 13 else 0})
    rows.append({"t": t + 9000, "kind": "cut", "cut": "force" if hard else "pause", "segStartMs": 1500, "segEndMs": 9500, "micWall": 1, "gainMed": 32})
    if not hard:                                # 好的那包第二段也录到了；差的那包漏掉，留下一处空白
        rows.append({"t": t + 19000, "kind": "cut", "cut": "pause", "segStartMs": 12500, "segEndMs": 19500, "micWall": 1, "gainMed": 4})
    for i, (stage, src, dst) in enumerate([("asr", 5, 0), ("mt", 5, 4), ("mt", 9, 4), ("mt", 12, 10)]):
        rows.append({"t": t + 2000 + 1500 * i, "kind": "draft", "stage": stage, "epoch": 0, "srcLen": src, "dstLen": dst, "sinceStartMs": 800})
    for i in range(4):
        src = "we are going to the airport now" if repeat and i < 2 else f"sentence number {i} is different from the rest"
        rows.append({"t": t + 10000 + i, "kind": "turn", "side": "PARTNER", "from": "en", "to": "zh", "src": src,
                     "asrMs": asr_ms, "mtMs": 200, "queueMs": 0, "asrModel": "asr-x", "model": "mt-x"})
    with open(os.path.join(d, "journal.jsonl"), "w", encoding="utf-8") as f:
        f.write("这一行不是 json，要能跳过\n")
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    return d


def main():
    with tempfile.TemporaryDirectory() as root:
        os.makedirs(os.path.join(root, "selftest-abc-1"))
        open(os.path.join(root, "selftest-abc-1", "journal.jsonl"), "w").close()
        old = pack(root, "diag-20260101-000000-aaaaaaa-x", "0.1.0-aaaaaaa", asr_ms=1500, hard=True, repeat=True)
        new = pack(root, "diag-20260102-000000-bbbbbbb-y", "0.1.0-bbbbbbb", asr_ms=300, hard=False, repeat=False)
        a, b = diag_score.score(old), diag_score.score(new)
        assert a["版本"] == "0.1.0-aaaaaaa" and a["句数"] == 4, a                    # 旧版本的那句不算
        assert a["被硬切的段%"] == 100 and b["被硬切的段%"] == 0, (a, b)
        assert a["有人声却没出段的空白处"] == 1 and b["有人声却没出段的空白处"] == 0, (a, b)
        assert a["有人声的时间被录进段里%"] < 60 and b["有人声的时间被录进段里%"] == 100, (a, b)
        assert a["相邻两句原文几乎一样"] == 1 and b["相邻两句原文几乎一样"] == 0, (a, b)
        assert a["识别_秒_中位"] == 1.5 and b["识别_秒_中位"] == 0.3, (a, b)
        assert b["说完到译文定下来_秒_中位"] == 0.5, b
        assert b["开口到第一个字_秒_中位"] == 0.8, b
        assert b["译文多久变一次_秒_中位"] == 3.0 and b["译文最长没动_秒"] == 3.0, b   # 译文长度 4→10 隔了 3 秒，中间那拍没变不算
        assert diag_score.previous_real(new) == old and diag_score.previous_real(old) is None   # 自测包不当上一个包
        md = diag_score.write(new, diag_score.previous_real(new))
        assert "| 识别 秒 中位 | 1.5 | 0.3 | 变好 |" in md, md
        assert "没有变差的项。" in md, md
        md = diag_score.write(old, new)                                               # 反过来比，应当报变差
        assert "变差的项：" in md and "被硬切的段%" in md.split("变差的项：")[1], md
        assert os.path.exists(os.path.join(new, "score.json")) and os.path.exists(os.path.join(new, "score.md"))
    print("diag_score 测试通过")


if __name__ == "__main__":
    main()
