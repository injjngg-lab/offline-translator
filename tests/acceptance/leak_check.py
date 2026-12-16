#!/usr/bin/env python3
"""G-general 的硬条件：普通对话译文里不许出现亲密/成人语气词（12-13、12-14 用户两次指出）。

用法：python3 tests/acceptance/leak_check.py eval输出.jsonl [基线名]
  eval输出.jsonl：tests/adult_dialogue/eval.py … app_cold --set=general 写出的逐句结果
  基线名：baseline.json 里的键（如 general-1.8b），给了就同时检查通过数不低于基线减容差
退出码：有外溢词或低于基线 → 1
"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
LEAK = ["宝贝", "乖孩子", "辣妹", "情侣", "亲密", "你们俩", "亲爱的", "妈呀", "女佣", "来我家", "小母狗", "骚", "操", "鸡巴", "床上"]
# 含单字外溢词的普通词：先去掉再查（D-006L：“发牢骚”被当成“骚”外溢，参考译文里本来就有“牢骚”）
NORMAL = ["牢骚", "骚扰", "骚动", "操作", "操心", "操场", "体操", "操练", "情操", "节操", "操纵", "操办", "操劳"]


def _strip_normal(s):
    for w in NORMAL:
        s = s.replace(w, "")
    return s


def main(path, base_key=None):
    rows = [json.loads(l) for l in Path(path).read_text(encoding="utf-8").splitlines() if l.strip()]
    leaks = [(r["id"], w) for r in rows for w in LEAK if w in _strip_normal(r["out"]) and w not in r["src"]]
    passed = sum(1 for r in rows if r.get("ok"))
    print(f"普通对话 {len(rows)} 条，通过 {passed}；亲密/成人语气外溢 {len(leaks)} 处")
    for i, w in leaks:
        print(f"  ✗ {i}: 出现“{w}”")
    bad = bool(leaks)
    if base_key:
        b = json.loads((HERE / "baseline.json").read_text(encoding="utf-8"))[base_key]
        floor = b["pass"] - b.get("tolerance", 0)
        print(f"基线 {base_key}：{b['pass']}/{b['total']}（容差 {b.get('tolerance', 0)}，记录于 {b['date']} {b['commit']}）")
        if passed < floor:
            print(f"  ✗ 低于基线下限 {floor}")
            bad = True
    print("结论：", "失败" if bad else "通过")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:3]))
