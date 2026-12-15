"""整链路测试报告：合并各语种结果 / 与基线对比（回归门禁 G-speech-e2e）。

  python3 compare.py merge 目录 合并报告.md 合并summary.json     # 目录下每个子目录是一种语言的 e2e_bench.py score 输出
  python3 compare.py diff baseline.json 新summary.json [--strict]  # 输出 Markdown 对比表；--strict 时有退步就返回 1
退步的判定（容差考虑了 1.8B 采样波动和合成/分片的随机性）：识别错误率升高 > 1.0 个百分点、语种判断正确率降低 > 1.0、
整链路 COMET（从录音）降低 > 0.8、关键信息命中率降低 > 2.0、普通句被按成人语境翻的条数增加。
"""
import json
import sys
from pathlib import Path

LANG_ZH = {"zh": "中文", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "hi": "印地语", "ms": "马来语", "lo": "老挝语"}
TOL = {"asr": 1.0, "lid": 1.0, "comet": 0.8, "key": 2.0}


def merge(d, out_md, out_json):
    d = Path(d)
    parts, summ = [], {}
    for sub in sorted(p for p in d.iterdir() if p.is_dir()):
        rep, sj = sub / "report.md", sub / "summary.json"
        if rep.exists():
            txt = rep.read_text("utf-8")
            # 每个子报告开头的说明只留第一份
            if parts:
                txt = txt[txt.find("\n## ") + 1:] if "\n## " in txt else txt
            parts.append(txt)
        if sj.exists():
            summ.update(json.loads(sj.read_text("utf-8")))
    Path(out_md).write_text("\n".join(parts), "utf-8")
    Path(out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")


def metrics(s):
    """把一个语种的 summary 摊平成 {指标名: (值, 越大越好?, 类别)}"""
    m = {}
    for tier, groups in (s.get("asr") or {}).items():
        for g in ("real:全部", "synth:全部"):
            for c, v in (groups.get(g) or {}).items():
                m[f"识别错误率 {tier} {g} {c}"] = (v["err"], False, "asr")
    for g, conds in (s.get("lid") or {}).items():
        for c, v in conds.items():
            m[f"语种判断 {g} {c}"] = (v, True, "lid")
    for c, v in ((s.get("mt") or {}).get("全部") or {}).items():
        if v.get("comet_hyp") is not None:
            m[f"COMET 从录音 {c}"] = (v["comet_hyp"], True, "comet")
        if v.get("key_hyp") not in (None, []):
            m[f"关键信息命中 {c}"] = (v["key_hyp"], True, "key")
    if "leak_adult_ctx" in s:
        m["普通句按成人语境翻"] = (s["leak_adult_ctx"], False, "leak")
    return m


def diff(base_p, new_p, strict=False):
    base = json.loads(Path(base_p).read_text("utf-8")) if Path(base_p).exists() else {}
    new = json.loads(Path(new_p).read_text("utf-8"))
    L = ["", "## 与基线对比（tests/speech_e2e/baseline.json）", ""]
    if not base:
        L.append("还没有基线（第一次跑）：把这次的 summary.json 存成 tests/speech_e2e/baseline.json。")
        print("\n".join(L))
        return 0
    bad = []
    L += ["| 语言 | 指标 | 基线 | 这次 | 变化 |", "|---|---|---|---|---|"]
    for lang in sorted(set(base) | set(new)):
        mb, mn = metrics(base.get(lang, {})), metrics(new.get(lang, {}))
        for k in sorted(set(mb) & set(mn)):
            (vb, up, cat), (vn, _, _) = mb[k], mn[k]
            d = vn - vb
            worse = (-d if up else d)
            tol = TOL.get(cat, 0)
            flag = ""
            if worse > tol:
                flag = " ⚠️ 退步"
                bad.append(f"{lang} {k}")
            elif -worse > tol:
                flag = " ✅ 提升"
            L.append(f"| {LANG_ZH.get(lang, lang)} | {k} | {vb} | {vn} | {d:+.1f}{flag} |")
    L += ["", f"退步 {len(bad)} 项" + ("：" + "；".join(bad) if bad else "。")]
    print("\n".join(L))
    return 1 if strict and bad else 0


if __name__ == "__main__":
    if sys.argv[1] == "merge":
        merge(*sys.argv[2:5])
    else:
        sys.exit(diff(sys.argv[2], sys.argv[3], "--strict" in sys.argv))
