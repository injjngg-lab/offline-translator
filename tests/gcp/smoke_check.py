#!/usr/bin/env python3
"""快测把关：机器上先拿几句话走完整条链路，这里看每一步真的有东西出来，再放行完整测试（用户 12-25：先检查→快测→完整测试）。
  整链路  ：python3 tests/gcp/smoke_check.py e2e [--comet] asr-zh.jsonl mt-zh.jsonl <score 的输出目录>
  翻译评测：python3 tests/gcp/smoke_check.py mtbig [--comet] out-xxx.jsonl
只看“有没有”，不看分数高低。有问题打印原因并以 1 退出。"""
import json
import sys
from pathlib import Path


def rows(p):
    p = Path(p)
    return [json.loads(l) for l in p.read_text(encoding="utf-8").splitlines() if l.strip()] if p.is_file() else []


def filled(rs, key):
    return sum(1 for r in rs if str(r.get(key) or "").strip())


def check_e2e(asr, mt, out_dir, comet):
    a, m = rows(asr), rows(mt)
    if not a:
        return ["识别没有任何结果"]
    bad = []
    if filled(a, "hyp") * 2 < len(a):
        bad.append(f"识别 {len(a)} 条里只有 {filled(a, 'hyp')} 条出了字")
    # 只有合成台词和带人工参考译文的真人句才会翻译；这两样都没有时没译文是正常的
    if not m and any(r.get("source") == "synth" or r.get("ref_grade") == "A" for r in a):
        bad.append("翻译没有任何结果")
    elif filled(m, "mt_gold") < len(m):
        bad.append(f"正确原文的译文 {len(m)} 条里只有 {filled(m, 'mt_gold')} 条有内容")
    out = Path(out_dir)
    got = [p for p in out.rglob("*") if p.is_file() and p.stat().st_size] if out.is_dir() else []
    if not got:
        bad.append("打分没有产出文件")
    elif comet and m and not any('"c_hyp"' in p.read_text(encoding="utf-8", errors="ignore") for p in got if p.suffix in (".jsonl", ".json")):
        bad.append("打分结果里没有 COMET 分")
    return bad


def check_mtbig(p, comet):
    r = rows(p)
    if not r:
        return ["翻译没有任何结果"]
    bad = []
    if filled(r, "out") < len(r):
        bad.append(f"{len(r)} 句里只有 {filled(r, 'out')} 句有译文")
    if comet and not all("comet" in x for x in r):
        bad.append("有句子没有 COMET 分")
    return bad


if __name__ == "__main__":
    co = "--comet" in sys.argv
    args = [x for x in sys.argv[2:] if x != "--comet"]
    bad = check_e2e(*args, co) if sys.argv[1] == "e2e" else check_mtbig(*args, co)
    for b in bad:
        print(f"✗ 快测没过（{args[0]}）：{b}")
    if not bad:
        print(f"✓ 快测过了（{args[0]}）")
    sys.exit(1 if bad else 0)
