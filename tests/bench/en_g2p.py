#!/usr/bin/env python3
"""英语朗读 nano-edge 的文字转读音：App 里 tts/EnG2p.kt、EnText.kt 的对照实现（D-002R）。

读音转换本身就是模型仓库自带的 nano_frontend.py（Kokoro 英语前端的纯数据版，只要 numpy 和 safetensors），
这里不抄一份，直接从模型目录加载它，把结果写成和 App 一样的形式，用来逐句核对 Kotlin 那份：

    python3 tests/bench/en_g2p.py <nano-edge 目录> <句子文件，一行一句> <输出文件>
    python3 tests/bench/en_g2p.py <nano-edge 目录> --expected   # 重写单元测试/整机测试用的期望值

每行输出：读音符号 ## 各词词性 ## 符号编号 ## 词性编号；一句切成几段时用 " || " 隔开。
App 那份和原版的已知差别：不认 [文字](/读音/) 这种手工标读音的写法（只留方括号里的文字）。
"""
from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EXPECTED = ROOT / "app/src/test/resources/en_g2p_expected.json"
SAMPLES = [
    "Hello there. How are you?",
    "I read the book yesterday, and I will read it again.",
    "The flight CA123 leaves at 7:45 from gate B12.",
    "It costs $12.50, about 20% off.",
    "She's used to it, but he used a knife.",
    "Dr. Smith moved to the U.S. in 1998.",
    "Wi-Fi isn't working on my iPhone.",
    "McDonald's is on the 3rd floor.",
]


def load(folder: Path):
    spec = importlib.util.spec_from_file_location("nano_frontend", folder / "nano_frontend.py")
    fe = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(fe)
    cfg = json.load(open(folder / "config.json", encoding="utf-8"))
    return fe, fe.Frontend("a", str(folder / "frontend")), cfg["vocab"], cfg["tags"]


def line(fe, front, vocab, tagset, text: str) -> str:
    out = []
    for c in front(text):
        mi = fe.model_input(c, vocab, tagset)
        ids, tags = mi if mi else ([], [])
        out.append(" ## ".join([c.phonemes, " ".join(t.tag or "" for t in c.tokens), ",".join(map(str, ids)), ",".join(map(str, tags))]))
    return " || ".join(out)


def main() -> None:
    folder = Path(sys.argv[1])
    fe, front, vocab, tagset = load(folder)
    if sys.argv[2] == "--expected":
        rows = [{"text": s, "out": line(fe, front, vocab, tagset, s)} for s in SAMPLES]
        EXPECTED.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print(f"写了 {len(rows)} 句")
        return
    with open(sys.argv[3], "w", encoding="utf-8") as o:
        for s in open(sys.argv[2], encoding="utf-8").read().split("\n"):
            try:
                o.write(line(fe, front, vocab, tagset, s) + "\n")
            except Exception as e:                          # 原版个别怪输入会报错，记下来不中断
                o.write(f"ERR {type(e).__name__}\n")


if __name__ == "__main__":
    main()
