#!/usr/bin/env python3
"""G-general 的硬条件：普通对话译文里不许出现亲密/成人语气词（12-13、12-14 用户两次指出）。

用法：python3 tests/acceptance/leak_check.py eval输出.jsonl [基线名] [--no-leak]
  eval输出.jsonl：tests/adult_dialogue/eval.py … app_cold --set=general 写出的逐句结果
  基线名：baseline.json 里的键（如 general-1.8b），给了就同时检查通过数不低于基线减容差
  --no-leak：只比基线、不查外溢词（成人安全类这种本来就是亲密句的集用，N1）
  基线名在 baseline.json 里还没有：只报数字、不判低于基线（新口径第一次跑，跑完把数字记进 baseline.json）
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


def main(path, base_key=None, no_leak=False):
    rows = [json.loads(l) for l in Path(path).read_text(encoding="utf-8").splitlines() if l.strip()]
    # N1（12-27）：外语原文里“w 不在原文”判断不了（躺在床上、床上用品、亲爱的顾客）：参考译文里本来就有这个词（或参考本身就是亲昵称呼）不算外溢
    def _refs(r):
        x = r.get("ref") or []
        return x if isinstance(x, list) else [x]
    leaks = [] if no_leak else [(r["id"], w) for r in rows for w in LEAK if w in _strip_normal(r["out"]) and w not in r["src"]
                                and not any(w in x or any(v in x for v in ("宝贝", "亲爱的")) and w in ("宝贝", "亲爱的") for x in _refs(r))]
    passed = sum(1 for r in rows if r.get("ok"))
    print(f"{len(rows)} 条，通过 {passed}" + ("（不查外溢）" if no_leak else f"；亲密/成人语气外溢 {len(leaks)} 处"))
    models = {}
    for r in rows:
        models[r.get("model", "hy")] = models.get(r.get("model", "hy"), 0) + 1
    if set(models) != {"hy"}:
        print("用的模型：" + "，".join(f"{m} {n}" for m, n in sorted(models.items(), key=lambda x: -x[1])))
    for i, w in leaks:
        print(f"  ✗ {i}: 出现“{w}”")
    bad = bool(leaks)
    allb = json.loads((HERE / "baseline.json").read_text(encoding="utf-8"))
    if base_key and base_key not in allb:
        print(f"基线 {base_key} 还没有（新口径第一次跑）：这次只报数字，跑完记进 baseline.json")
        base_key = None
    if base_key:
        b = allb[base_key]
        floor = b["pass"] - b.get("tolerance", 0)
        print(f"基线 {base_key}：{b['pass']}/{b['total']}（容差 {b.get('tolerance', 0)}，记录于 {b['date']} {b['commit']}）")
        if passed < floor:
            print(f"  ✗ 低于基线下限 {floor}")
            bad = True
    print("结论：", "失败" if bad else "通过")
    return 1 if bad else 0


if __name__ == "__main__":
    pos = [x for x in sys.argv[1:] if not x.startswith("--")]
    sys.exit(main(*pos[:2], no_leak="--no-leak" in sys.argv))
