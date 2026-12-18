#!/usr/bin/env python3
"""各段耗时逐轮留档（R29：每轮都要优化识别和翻译速度，量出来、和上一轮比、留档）。

留档文件：tests/acceptance/history/perf.json
  {"rounds": [{"round": "D-006", "date": "...", "source": "host|emulator|device", "commit": "...",
               "metrics": {名字: {"value": 数, "unit": "ms", "ref": 参照计算耗时}}}, ...]}

用法：
  python3 tests/acceptance/perf_history.py record --round D-006 --from perf-host.json [--source host] [--commit abc1234]
      结果文件是 PerfBenchmarkTest 的 perf-results.json 或 tests/perf/host_stages.py 的输出；同一轮同一来源再记一次会覆盖。
  python3 tests/acceptance/perf_history.py compare [--source host] [--round D-006] [--markdown]
      这一轮和同一来源的上一轮逐项比：原始耗时、按参照计算折算后的变化（抵消机器忙闲），超过 10% 标“变慢”。
"""
import argparse
import datetime
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FILE = ROOT / "tests" / "acceptance" / "history" / "perf.json"
REF = "ref_cpu_ms"
# 规则定的等待、比例：不按参照计算折算
NO_NORM = {"endpoint_wait_ms", "text_ready_est_ms", "first_ready_est_ms", "source_shown_est_ms", "first_shown_est_ms"}
WORSE = 0.10
# 越大越好的指标（命中率）
def higher_is_better(k):
    return k.endswith("_hit")


# 只作参考、不判快慢的：接上缓存的 token 数随提示词长短变（D-011 去掉成人语气引导后提示词短了，接上的自然少），
# 真正影响速度的是“要现读的”（mt_alt_fresh_tokens）
def info_only(k):
    return k.endswith("_reused_tokens")


def load():
    if FILE.exists():
        return json.loads(FILE.read_text(encoding="utf-8"))
    return {"rounds": []}


def save(d):
    FILE.parent.mkdir(parents=True, exist_ok=True)
    FILE.write_text(json.dumps(d, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


def record(a):
    res = json.loads(Path(a.from_).read_text(encoding="utf-8"))
    src = a.source or ("host" if res.get("device", {}).get("host") else
                       "emulator" if res.get("device", {}).get("is_emulator") else "device")
    ms = res.get("metrics", {})
    ref = (ms.get(REF) or {}).get("value")
    out = {}
    for k, v in ms.items():
        if isinstance(v, (int, float)):
            v = {"value": v}
        out[k] = {"value": v.get("value"), "unit": v.get("unit", "")}
    d = load()
    d["rounds"] = [r for r in d["rounds"] if not (r["round"] == a.round and r["source"] == src)]
    d["rounds"].append({"round": a.round, "date": datetime.date.today().isoformat(), "source": src, "commit": a.commit or "",
                        "ref": ref, "wavs": res.get("wavs"), "metrics": out})
    save(d)
    print(f"已记录 {a.round}（{src}）{len(out)} 项 → {FILE.relative_to(ROOT)}")


def compare(a):
    d = load()
    rs = [r for r in d["rounds"] if r["source"] == (a.source or "host")]
    if a.round:
        idx = max((i for i, r in enumerate(rs) if r["round"] == a.round), default=None)
        if idx is None:
            sys.exit(f"没有 {a.round} 的记录")
    else:
        idx = len(rs) - 1
    if idx < 0:
        sys.exit("还没有记录")
    cur = rs[idx]
    prev = rs[idx - 1] if idx > 0 else None
    lines = [f"### 各段耗时：{cur['round']}（{cur['source']}，{cur['date']}）" + (f" 对比 {prev['round']}" if prev else "（第一轮，没有可比的）"), "",
             "| 项目 | 这一轮 | 上一轮 | 变化 | 按参照折算的变化 | 结论 |", "| --- | --- | --- | --- | --- | --- |"]
    worse = []
    if prev and cur.get("wavs") != prev.get("wavs"):
        lines.insert(1, f"**注意：两轮用的录音不同（{prev.get('wavs')} → {cur.get('wavs')}），识别和估算的几项不可比。**\n")
    for k, v in cur["metrics"].items():
        if k == REF:
            continue
        pv = prev["metrics"].get(k) if prev else None
        cell = f"{v['value']} {v['unit']}"
        if not pv or pv.get("value") is None or v.get("value") is None:
            lines.append(f"| {k} | {cell} | — | — | — | 新增 |")
            continue
        if pv["value"] == 0:
            lines.append(f"| {k} | {cell} | 0 {pv.get('unit', '')} | — | — | {'新增' if v['value'] else '持平'} |")
            continue
        ch = v["value"] / pv["value"] - 1
        norm = None
        if cur.get("ref") and prev.get("ref") and k not in NO_NORM and v.get("unit") == "ms":
            norm = (v["value"] / cur["ref"]) / (pv["value"] / prev["ref"]) - 1
        basis = norm if norm is not None else ch
        higher_better = higher_is_better(k)
        bad = (basis < -WORSE) if higher_better else (basis > WORSE)
        good = (basis > WORSE) if higher_better else (basis < -WORSE)
        verdict = "变慢" if bad else ("变快" if good else "持平")
        if higher_better:
            verdict = "变差" if bad else ("变好" if good else "持平")
        if info_only(k):
            bad, verdict = False, "只作参考"
        if bad:
            worse.append(k)
        lines.append(f"| {k} | {cell} | {pv['value']} {pv.get('unit', '')} | {ch:+.0%} | {'' if norm is None else f'{norm:+.0%}'} | {verdict} |")
    if cur.get("ref"):
        lines.append(f"\n参照计算：这一轮 {cur['ref']} ms" + (f"，上一轮 {prev['ref']} ms" if prev and prev.get("ref") else ""))
    print("\n".join(lines))
    if worse:
        print(f"\n变慢超过 {WORSE:.0%} 的：{'、'.join(worse)}")
    return 1 if (worse and a.strict) else 0


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("record")
    r.add_argument("--round", required=True)
    r.add_argument("--from", dest="from_", required=True)
    r.add_argument("--source")
    r.add_argument("--commit")
    c = sub.add_parser("compare")
    c.add_argument("--source")
    c.add_argument("--round")
    c.add_argument("--strict", action="store_true")
    c.add_argument("--markdown", action="store_true")
    a = ap.parse_args()
    if a.cmd == "record":
        record(a)
    else:
        sys.exit(compare(a))


if __name__ == "__main__":
    main()
