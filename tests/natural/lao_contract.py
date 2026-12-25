#!/usr/bin/env python3
"""老挝合同、通知 → 中文：App 用的老挝语专用模型（MiLMMT）直接翻，和“合同称谓先换成中文再翻”各跑一遍，给盲评用（D-004N）。

以前那次拍照翻译评测只跑了混元 1.8B，合同 29 段整句意思对只有 45%（甲乙方对调、雇员译成雇主）；App 里老挝语走 MiLMMT，要重新量。
用法：python3 tests/natural/lao_contract.py mt_cli MiLMMT.gguf 输出.json
"""
import gzip
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path[:0] = [os.path.join(ROOT, "tests", "mt_big"), os.path.join(ROOT, "tests", "adult_dialogue")]

# 长的在前：“ຜູ້ໃຫ້ເຊົ່າ”要先于“ຜູ້ເຊົ່າ”、“ເຊົ່າ”
TERMS = [("ຜູ້ໃຫ້ເຊົ່າ", "出租方"), ("ຜູ້ເຊົ່າ", "承租方"), ("ຝ່າຍ ກ", "甲方"), ("ຝ່າຍ ຂ", "乙方"), ("ນາຍຈ້າງ", "雇主"),
         ("ລູກຈ້າງ", "雇员"), ("ເງິນມັດຈຳ", "押金"), ("ໜັງສືຜ່ານແດນ", "护照"), ("ສານທີ່ມີອຳນາດ", "有管辖权的法院")]


def swap(text):
    for a, b in TERMS:
        text = text.replace(a, f" {b} ")
    return " ".join(text.split())


def rows():
    seen, out = set(), []
    with gzip.open(os.path.join(ROOT, "test-records", "ocr-bench", "D-001P-ocr-mt-rows.jsonl.gz"), "rt", encoding="utf-8") as f:
        for r in map(json.loads, f):
            if r["image"].startswith("lo-") and r["kind"] in ("clause", "para", "list") and r["gt"] not in seen:
                seen.add(r["gt"])
                out.append(r)
    return out


def main():
    import run_eval
    cli, gguf, dst = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]), sys.argv[3]
    R = rows()
    cases = []
    for i, r in enumerate(R):
        cases.append({"id": f"{i}-raw", "src": r["gt"], "src_lang": "lo", "tgt_lang": "zh", "kind": "normal"})
        if swap(r["gt"]) != r["gt"]:
            cases.append({"id": f"{i}-term", "src": swap(r["gt"]), "src_lang": "lo", "tgt_lang": "zh", "kind": "normal"})
    outs, items = run_eval.run_hy(cli, gguf, cases, os.cpu_count() or 4, milmmt=True)
    got = {}
    for (c, _k, _x), (y, ms) in zip(items, outs):
        g = got.setdefault(c["id"], ["", 0.0])
        g[0] += y
        g[1] += ms
    res = [{"image": r["image"], "src": r["gt"], "ref": r["ref"], "hy18": r["mt_gt"], "raw": got[f"{i}-raw"][0], "ms": round(got[f"{i}-raw"][1]),
            "term": (got.get(f"{i}-term") or [None])[0]} for i, r in enumerate(R)]
    with open(dst, "w", encoding="utf-8") as f:
        json.dump(res, f, ensure_ascii=False, indent=1)
    print(len(res), "段，其中有合同称谓", sum(1 for r in res if r["term"]))


if __name__ == "__main__":
    main()
