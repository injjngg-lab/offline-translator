#!/usr/bin/env python3
"""快测把关自己的检查（几秒，用假的翻译程序）：好的要放行，没出字、没译文、没打分的要拦住；快测挑句每类都要有。"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "tests/speech_e2e"), str(ROOT / "tests/gcp")]
import e2e_bench  # noqa: E402
import smoke_check  # noqa: E402
from test_mt_split import STUB  # noqa: E402


def dump(p, rs):
    p.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rs), encoding="utf-8")
    return p


def main():
    items = [dict(id=f"{s}{g}{i}", source=s, ref_grade=g) for s, g in (("real", "A"), ("real", "C"), ("synth", "S")) for i in range(9)]
    got = e2e_bench.smoke_pick(items, 3)
    assert sorted(x["id"] for x in got) == sorted(f"{k}{i}" for k in ("realA", "realC", "synthS") for i in range(3)), got
    with tempfile.TemporaryDirectory() as d:
        d = Path(d)
        cli = d / "cli"
        cli.write_text(STUB, encoding="utf-8")
        cli.chmod(0o755)
        (d / "model").write_bytes(b"x")
        base = [dict(id=f"r{i}", lang="en", source="real", corpus="demo", group="real:demo", text=f"The train {i} is late.", hyp=f"The train {i} is late.",
                     cond="clean", tier="standard", ref_grade="A", ref_src="t", tgt="zh", ref_tgt=f"{i} 号车晚点。") for i in range(3)]
        asr, mt = dump(d / "asr.jsonl", base), d / "mt.jsonl"
        p = subprocess.run([sys.executable, str(ROOT / "tests/speech_e2e/e2e_bench.py"), "mt", "--lang", "en", "--mt-cli", str(cli),
                            "--model", str(d / "model"), "--out", str(mt), str(asr)], capture_output=True, text=True)
        assert p.returncode == 0, p.stderr[-1500:]
        s = d / "score"
        s.mkdir()
        rs = smoke_check.rows(mt)
        dump(s / "detail-mt.jsonl", [dict(r, c_hyp=80) for r in rs])
        assert not smoke_check.check_e2e(asr, mt, s, True)
        dump(s / "detail-mt.jsonl", rs)
        assert smoke_check.check_e2e(asr, mt, s, True), "没有 COMET 分却放行了"
        assert not smoke_check.check_e2e(asr, mt, s, False)
        assert smoke_check.check_e2e(asr, d / "none", s, False), "没有译文却放行了"
        assert smoke_check.check_e2e(d / "none", mt, s, False), "没有识别结果却放行了"
        assert smoke_check.check_e2e(asr, mt, d / "none", False), "没有打分却放行了"
        assert smoke_check.check_e2e(dump(d / "empty.jsonl", [dict(r, hyp="") for r in base]), mt, s, False), "识别没出字却放行了"
        big = d / "big.jsonl"
        assert not smoke_check.check_mtbig(dump(big, [dict(id="1", out="好", comet=80)]), True)
        assert smoke_check.check_mtbig(dump(big, [dict(id="1", out="好")]), True) and smoke_check.check_mtbig(dump(big, [dict(id="1", out="")]), False)
    print("快测把关正常")


if __name__ == "__main__":
    main()
