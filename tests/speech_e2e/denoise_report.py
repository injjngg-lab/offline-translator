"""D-001DN：识别前降噪各接法的对比表（读 e2e_bench.py asr 的结果，档位名 standard~<变体>）。

用法：python3 denoise_report.py asr-*.jsonl --out-md r.md --out-json r.json
每种语言 × 条件：各变体的错误率（字/词）、整句没出字、和 base 比的差；嘈杂再按噪声类别、信噪比分开；
降噪耗时按“每秒录音多少毫秒”报。
"""
import argparse
import collections
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import e2e_bench as eb  # noqa: E402


def main():
    p = argparse.ArgumentParser()
    p.add_argument("inputs", nargs="+")
    p.add_argument("--out-md", default="denoise-report.md")
    p.add_argument("--out-json", default="denoise-summary.json")
    a = p.parse_args()
    allrows = [r for f in a.inputs for r in eb.read_jsonl(f)]
    rows = [r for r in allrows if r.get("source") != "noise"]
    ghost = collections.defaultdict(lambda: [0, 0])   # 只有噪声、没人说话的录音：出了字算一次“乱出字”
    for r in allrows:
        if r.get("source") == "noise":
            v = r["tier"].split("~", 1)[1] if "~" in r["tier"] else "base"
            g = ghost[(r["lang"], v)]
            g[0] += bool((r.get("hyp") or "").strip())
            g[1] += 1
    by = collections.defaultdict(list)
    for r in rows:
        v = r["tier"].split("~", 1)[1] if "~" in r["tier"] else "base"
        by[(r["lang"], r["cond"], v)].append(r)
        if r["cond"] in ("noisy", "phone") and r.get("noise"):
            by[(r["lang"], f'{r["cond"]}:{r["noise"]}', v)].append(r)
        if r["cond"] == "noisy" and r.get("snr") is not None and "~" not in str(r.get("snr")):
            by[(r["lang"], f'noisy@{int(float(r["snr"]))}dB', v)].append(r)
    summ = {}
    for (lang, cond, v), rs in by.items():
        s = eb.agg_asr(rs, lang)
        dur = sum(sum(x.get("seg_s") or [0]) for x in rs) or 1e-9
        dn = sum(x.get("dn_ms") or 0 for x in rs)
        s["dn_ms_per_s"] = round(dn / max(sum(x.get("dur") or 0 for x in rs), dur), 1)
        s["on"] = round(100 * sum(1 for x in rs if x.get("on")) / len(rs), 1) if v != "base" else None
        summ.setdefault(lang, {}).setdefault(cond, {})[v] = s
    out = ["# 识别前降噪各接法对比（D-001DN）", "",
           "错误率 = 字/词错误率 %（越低越好）；括号里是和 base（App 现在的样子）比的差，负数 = 变好；“空”= 整句没出字 %。",
           "dnag 先降噪再放大；agdn 先放大再降噪；ndag 先调到正常音量再降噪再放大；m5 降噪占一半；a30 掩码强度 0.3；s15 只在信噪比 <15 dB 时降噪。", ""]
    for lang in sorted(summ):
        conds = summ[lang]
        vs = sorted({v for c in conds.values() for v in c}, key=lambda v: (v != "base", v))
        main_conds = [c for c in conds if ":" not in c and "@" not in c and c != "ghost"]
        out += [f"## {eb.LANG_ZH.get(lang, lang) if hasattr(eb, 'LANG_ZH') else lang}（{lang}）", "",
                "| 变体 | " + " | ".join(main_conds) + " |", "|---|" + "---|" * len(main_conds)]
        for v in vs:
            cells = []
            for c in main_conds:
                s, b = conds[c].get(v), conds[c].get("base")
                if not s:
                    cells.append("—")
                    continue
                d = f"（{s['err'] - b['err']:+.1f}）" if b and v != "base" else ""
                cells.append(f"{s['err']}{d} 空{s['dropped']}")
            out.append(f"| {v} | " + " | ".join(cells) + " |")
        gl = [(v, ghost[(lang, v)]) for v in vs if ghost[(lang, v)][1]]
        if gl:
            out += ["", "只有噪声时乱出字（没人说话的录音里出了字的比例）：" + "，".join(f"{v} {100 * g[0] / g[1]:.1f}%（{g[0]}/{g[1]}）" for v, g in gl)]
            for v, g in gl:
                summ[lang].setdefault("ghost", {})[v] = round(100 * g[0] / g[1], 1)
        sub = sorted(c for c in conds if ":" in c or "@" in c)
        if sub:
            out += ["", "细分（嘈杂/外放按噪声类别、信噪比）：", "", "| 条件 | " + " | ".join(vs) + " |", "|---|" + "---|" * len(vs)]
            for c in sub:
                b = conds[c].get("base")
                cells = []
                for v in vs:
                    s = conds[c].get(v)
                    cells.append("—" if not s else (f"{s['err']}" + (f"（{s['err'] - b['err']:+.1f}）" if b and v != "base" else "") + f" n{s['n']}"))
                out.append(f"| {c} | " + " | ".join(cells) + " |")
        out.append("")
    Path(a.out_md).write_text("\n".join(out), encoding="utf-8")
    Path(a.out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), encoding="utf-8")
    print("\n".join(out))


if __name__ == "__main__":
    main()
