#!/usr/bin/env python3
"""重新生成 App 单元测试 ViPunctTest 用的期望值 app/src/test/resources/vi_punct_expected.json（越南语补标点，D-001VN）。
每句记下：切出来的词、模型给每个词判的标点类别和大小写类别、拼回去的结果；另记一批音节的哈希值（表里没有的音节按 blake2b 分桶）
和 4 个特征，App 版（asr/ViPunct.kt）要逐条一致。句子取地道尺子的越南语对话（去掉标点、全小写，就是识别结果的样子）加几条边界句。
用法：python3 tests/punct/gen_vi_punct_expected.py CunCAPU模型目录
"""
import hashlib
import json
import re
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/punct"))
import cuncapu  # noqa: E402

EDGE = ["", "   ", "ờ", "anh ơi tối nay ăn gì", "phòng 305 ở tầng 3 phải không", "mai đi đà nẵng còn vé không chị",
        "cho hỏi chút gần đây có atm không", "em đặt phòng rồi tên lan", "wifi ở đây mật khẩu là gì vậy anh",
        "\"alo\" (lễ tân) nghe ạ", "ok em", "thứ bảy rảnh không tụi này tính đi vũng tàu"]
HASH = ["anh", "zalo", "wifi", "xyzzy", "", "a", "đà", "nẵng", "305", "atm", "x" * 127, "x" * 128, "x" * 129, "ờ" * 70, "😀"]
FEATS = ["anh", "Anh", "ANH", "A", "305", "a1", "wi-fi", "Đà", "ĐÀ", "đà", "iPhone"]


def asr_like(s):
    t = "".join(c if (c.isalnum() or c.isspace()) else " " for c in s)
    return re.sub(r"\s+", " ", t).strip().lower()


def main():
    m = cuncapu.Capu(sys.argv[1])
    texts = list(EDGE)
    for line in (ROOT / "tests/natural/ctx_dialogues/vi.jsonl").read_text("utf-8").splitlines()[:240]:
        turn = json.loads(line)
        if turn["s"] == "vi":
            texts.append(asr_like(turn["src"]))
    cases, seen = [], set()
    for t in texts:
        if t in seen:
            continue
        seen.add(t)
        toks = m.tokens(t.lower())
        if toks:
            p, c = m.predict(toks[:512])
            punct, case = [int(x) for x in p.argmax(-1)], [int(x) for x in c.argmax(-1)]
        else:
            punct, case = [], []
        cases.append({"text": t, "tokens": toks, "ids": [m._id(x.lower()) for x in toks], "punct": punct, "case": case, "out": m.restore(t.lower())})
    hashes = [{"s": s, "h": str(int.from_bytes(hashlib.blake2b(s.encode("utf-8"), digest_size=8).digest(), "little"))} for s in HASH]
    feats = [{"t": t, "f": [int(any(c.isdigit() for c in t)), int(any(not c.isalnum() for c in t)),
                           int(t[:1].isupper() and t[1:].islower()), int(t.isupper() and len(t) > 1)]} for t in FEATS]
    out = ROOT / "app/src/test/resources/vi_punct_expected.json"
    out.write_text(json.dumps({"syll_size": m.n, "buckets": m.buckets, "cases": cases, "hash": hashes, "feats": feats},
                              ensure_ascii=False, indent=0) + "\n", "utf-8")
    print(len(cases), "句 →", out, "；有标点的", sum(any(c["punct"]) for c in cases))


if __name__ == "__main__":
    main()
