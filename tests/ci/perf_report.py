#!/usr/bin/env python3
"""性能报告：读取性能基准结果（PerfBenchmarkTest 写的 JSON、CI 脚本测的冷启动等），对照 tests/perf/budgets.json，
输出 Markdown 表到 $GITHUB_STEP_SUMMARY（没有该变量时打印到标准输出）。

默认只警告（GitHub ::warning 注解）；PERF_STRICT=1 或 --strict 时，超出门槛或相对基线退步超过阈值（默认 10%）则返回 1。
只用 Python 标准库。

用法：
  perf_report.py --budgets tests/perf/budgets.json --results perf-results.json [perf-coldstart.json ...]
                 [--profile auto|emulator|device] [--summary 文件] [--output 汇总.json] [--strict] [--update-baseline]
"""
import argparse
import json
import os
import sys
from pathlib import Path

PROFILES = ("emulator", "device")


def warn(msg):
    print(f"::warning title=性能::{msg}")


def error(msg):
    print(f"::error title=性能::{msg}")


def load_results(paths):
    """合并多个结果文件：metrics 按文件顺序合并（后者覆盖前者），device 取第一个非空的。缺失或损坏的文件跳过并记下。"""
    merged = {"device": {}, "metrics": {}, "notes": [], "sources": [], "missing": []}
    for p in paths:
        path = Path(p)
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            merged["missing"].append(str(p))
            continue
        except (OSError, ValueError) as e:
            merged["missing"].append(f"{p}（无法解析：{e}）")
            continue
        if not isinstance(data, dict):
            merged["missing"].append(f"{p}（格式不对）")
            continue
        merged["sources"].append(str(p))
        if data.get("device") and not merged["device"]:
            merged["device"] = data["device"]
        for name, m in (data.get("metrics") or {}).items():
            if isinstance(m, (int, float)) and not isinstance(m, bool):
                m = {"value": m}
            if isinstance(m, dict) and isinstance(m.get("value"), (int, float)) and not isinstance(m.get("value"), bool):
                merged["metrics"][name] = m
        merged["notes"].extend(str(n) for n in (data.get("notes") or []))
    return merged


def pick_profile(requested, results):
    if requested in PROFILES:
        return requested
    is_emu = (results.get("device") or {}).get("is_emulator")
    return "device" if is_emu is False else "emulator"


def _num(x):
    return x if isinstance(x, (int, float)) and not isinstance(x, bool) else None


def baseline_of(spec, profile):
    b = spec.get("baseline")
    if isinstance(b, dict):
        return _num(b.get(profile))
    return _num(b)  # 兼容只写一个数的情况


def evaluate(results, budgets, profile):
    """逐项比较。返回 (rows, problems)：rows 用于出表，problems 为超标/退步的说明文字。"""
    reg = float(budgets.get("regression_threshold", 0.10))
    specs = budgets.get("metrics") or {}
    measured = results.get("metrics") or {}
    rows, problems = [], []
    names = list(specs) + [n for n in measured if n not in specs]
    for name in names:
        spec = specs.get(name) or {}
        m = measured.get(name)
        value = _num(m.get("value")) if m else None
        limit = _num(spec.get(profile))
        base = baseline_of(spec, profile)
        row = {
            "name": name,
            "label": spec.get("label", name),
            "unit": spec.get("unit") or (m or {}).get("unit", ""),
            "value": value,
            "emulator": _num(spec.get("emulator")),
            "device": _num(spec.get("device")),
            "limit": limit,
            "baseline": base,
            "change": None,
            "status": "ok",
            "regressed": False,
            "budgeted": name in specs,
        }
        if value is None:
            row["status"] = "missing"
        else:
            if limit is None:
                row["status"] = "no_budget"
            elif value > limit:
                row["status"] = "over"
                problems.append(f"{row['label']}（{name}）实测 {fmt(value, row['unit'])} 超出{profile_name(profile)}门槛 "
                                f"{fmt(limit, row['unit'])}")
            if base is not None and base > 0:
                row["change"] = (value - base) / base
                if row["change"] > reg:
                    row["regressed"] = True
                    problems.append(f"{row['label']}（{name}）比基线 {fmt(base, row['unit'])} 退步 "
                                    f"{row['change'] * 100:.1f}%（阈值 {reg * 100:.0f}%）")
        rows.append(row)
    return rows, problems


def profile_name(profile):
    return "模拟器" if profile == "emulator" else "真机"


def fmt(v, unit=""):
    if v is None:
        return "—"
    if unit == "x":
        return f"{v:.3f}x"
    s = f"{v:.0f}" if abs(v) >= 100 else f"{v:.1f}".rstrip("0").rstrip(".")
    return f"{s} {unit}" if unit else s


def status_text(row):
    if row["status"] == "missing":
        return "未测到"
    parts = []
    if row["status"] == "over":
        parts.append("**超标**")
    elif row["status"] == "no_budget" or not row["budgeted"]:
        parts.append("—")
    else:
        parts.append("达标")
    if row["regressed"]:
        parts.append("**退步**")
    return " / ".join(parts)


def change_text(row, reg):
    c = row["change"]
    if c is None:
        return "—"
    s = f"{c * 100:+.1f}%"
    return f"**{s}**" if c > reg else s


def render_markdown(results, rows, problems, profile, budgets, strict):
    reg = float(budgets.get("regression_threshold", 0.10))
    dev = results.get("device") or {}
    lines = ["## 性能基准", ""]
    if dev:
        lines.append(
            f"设备：{dev.get('manufacturer', '')} {dev.get('model', '?')}，Android SDK {dev.get('sdk', '?')}，"
            f"{dev.get('abi', '?')}，{dev.get('cpus', '?')} 核，内存 {dev.get('total_ram_mb', '?')} MB"
            f"{'（模拟器）' if dev.get('is_emulator') else ''}；翻译线程 {dev.get('mt_threads', '?')}，"
            f"识别线程 {dev.get('asr_threads', '?')}")
        lines.append("")
    lines.append(f"按**{profile_name(profile)}**门槛判定；退步阈值 {reg * 100:.0f}%；"
                 f"{'严格模式：超标或退步会使本步骤失败' if strict else '仅警告（设 PERF_STRICT=1 可阻止发布）'}。"
                 f"数值为多次测量的中位数。")
    lines.append("")
    lines.append("| 指标 | 实测 | 模拟器门槛 | 真机目标 | 是否达标 | 相对 baseline |")
    lines.append("|---|---:|---:|---:|---|---:|")
    for r in rows:
        if not r["budgeted"]:
            continue
        lines.append(f"| {r['label']} | {fmt(r['value'], r['unit'])} | {fmt(r['emulator'], r['unit'])} | "
                     f"{fmt(r['device'], r['unit'])} | {status_text(r)} | {change_text(r, reg)} |")
    extra = [r for r in rows if not r["budgeted"]]
    if extra:
        lines += ["", "<details><summary>其他测量（无门槛，仅供参考）</summary>", "",
                  "| 指标 | 实测 |", "|---|---:|"]
        for r in extra:
            lines.append(f"| {r['name']} | {fmt(r['value'], r['unit'])} |")
        lines += ["", "</details>"]
    if problems:
        lines += ["", "**需要关注：**", ""] + [f"- {p}" for p in problems]
    missing = [r["label"] for r in rows if r["status"] == "missing"]
    if missing:
        lines += ["", "未测到：" + "、".join(missing)]
    if results.get("missing"):
        lines += ["", "缺少结果文件：" + "、".join(results["missing"])]
    if results.get("notes"):
        lines += ["", "备注："] + [f"- {n}" for n in results["notes"]]
    lines.append("")
    return "\n".join(lines)


def update_baseline(budgets_path, budgets, results, profile):
    """把本次实测写进 budgets.json 的 baseline.<profile>（只更新测到的、有门槛定义的指标）"""
    n = 0
    for name, spec in (budgets.get("metrics") or {}).items():
        m = (results.get("metrics") or {}).get(name)
        if not m or _num(m.get("value")) is None:
            continue
        b = spec.get("baseline")
        if not isinstance(b, dict):
            b = {p: None for p in PROFILES}
        b[profile] = m["value"]
        spec["baseline"] = b
        n += 1
    Path(budgets_path).write_text(json.dumps(budgets, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return n


def main(argv=None):
    ap = argparse.ArgumentParser(description="性能基准报告")
    ap.add_argument("--budgets", required=True)
    ap.add_argument("--results", nargs="+", required=True)
    ap.add_argument("--profile", default="auto", choices=("auto",) + PROFILES)
    ap.add_argument("--summary", default=None, help="Markdown 输出文件（追加），默认 $GITHUB_STEP_SUMMARY")
    ap.add_argument("--output", default=None, help="把合并后的结果与判定写成 JSON（作为构件上传）")
    ap.add_argument("--strict", action="store_true", help="超标或退步时返回 1（也可设环境变量 PERF_STRICT=1）")
    ap.add_argument("--update-baseline", action="store_true", help="把本次结果写为 baseline")
    args = ap.parse_args(argv)

    strict = args.strict or os.environ.get("PERF_STRICT", "").strip() in ("1", "true", "yes")
    budgets = json.loads(Path(args.budgets).read_text(encoding="utf-8"))
    results = load_results(args.results)
    profile = pick_profile(args.profile, results)
    rows, problems = evaluate(results, budgets, profile)
    md = render_markdown(results, rows, problems, profile, budgets, strict)

    summary = args.summary or os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write(md)
    print(md)

    if args.output:
        out = {"profile": profile, "strict": strict, "results": results, "rows": rows, "problems": problems}
        Path(args.output).write_text(json.dumps(out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    for f in results["missing"]:
        warn(f"没有取到性能结果文件：{f}")
    for r in rows:
        if r["status"] == "missing" and r["budgeted"]:
            warn(f"未测到 {r['label']}（{r['name']}）")
    for p in problems:
        (error if strict else warn)(p)

    if args.update_baseline:
        n = update_baseline(args.budgets, budgets, results, profile)
        print(f"已把 {n} 项写入 {args.budgets} 的 baseline.{profile}")

    if strict and (problems or not results["sources"]):
        if not results["sources"]:
            error("没有任何性能结果")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
