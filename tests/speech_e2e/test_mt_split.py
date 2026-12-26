#!/usr/bin/env python3
"""整链路翻译按“条件 × 档位”拆成几个作业，必须和一个作业翻全部挑到同样的句子、给同样的上文（几秒，用假的翻译程序）。

12-24 踩过：拆开后外放条件和高质量档各少 517 句真人句，跑了 3 小时比对数字才发现。
"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BENCH = ROOT / "tests/speech_e2e/e2e_bench.py"
STUB = """#!/usr/bin/env python3
import json, sys
for l in sys.stdin:
    print('{"out": ' + json.dumps("译" + l.rstrip("\\n")[-60:], ensure_ascii=False) + ', "total_ms": 1, "first_ms": 1}')
"""


def main():
    with tempfile.TemporaryDirectory() as d:
        d = Path(d)
        cli = d / "cli"
        cli.write_text(STUB, encoding="utf-8")
        cli.chmod(0o755)
        (d / "model").write_bytes(b"x")
        rows = []
        for tier in ("standard", "high"):
            for cond in ("clean", "phone"):
                for i in range(12):
                    rows.append(dict(id=f"r{i}", lang="en", source="real", corpus="demo", text=f"The train number {i} is late today.",
                                     hyp=f"The train number {i} is late {cond} {tier}.", cond=cond, tier=tier,
                                     ref_grade="A", ref_src="t", tgt="zh", ref_tgt=f"{i} 号列车今天晚点。"))
                for i in range(6):
                    rows.append(dict(id=f"s{i}", lang="en", source="synth", corpus="daily", dlg="d1", rate="n",
                                     text=f"See you at table {i}.", hyp=f"See you at table {i} {cond} {tier}.", cond=cond, tier=tier,
                                     ref_grade="S", ref_src="t", tgt="zh", ref_tgt=f"{i} 号桌见。"))
        src = d / "asr.jsonl"
        src.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")

        def run(name, conds, tiers):
            out = d / f"{name}.jsonl"
            p = subprocess.run([sys.executable, str(BENCH), "mt", "--lang", "en", "--mt-cli", str(cli), "--model", str(d / "model"),
                                "--mt-conds", conds, "--mt-tiers", tiers, "--mt-ref", "8", "--out", str(out), str(src)],
                               capture_output=True, text=True)
            if p.returncode:
                sys.exit(f"翻译步骤出错：{p.stderr[-1500:]}")
            return {(r["id"], r["cond"], r["tier"]): (r["mt_hyp"], r["mt_gold"])
                    for r in map(json.loads, out.read_text(encoding="utf-8").splitlines())}
        whole = run("whole", "clean,phone", "standard,high")
        parts = {}
        for c in ("clean", "phone"):
            for t in ("standard", "high"):
                parts.update(run(f"{c}-{t}", c, t))
        want = (8 + 6) * 4
        if len(whole) != want or whole != parts:
            sys.exit(f"拆开和不拆不一样：不拆 {len(whole)} 条（应为 {want}），拆开 {len(parts)} 条，"
                     f"缺 {sorted(set(whole) - set(parts))[:5]}，多 {sorted(set(parts) - set(whole))[:5]}")
        print(f"拆开和不拆一致：{len(whole)} 条")


if __name__ == "__main__":
    main()
