#!/usr/bin/env python3
"""perf_report.py 的单元测试（只用标准库）：python3 tests/ci/test_perf_report.py"""
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import perf_report as pr  # noqa: E402

BUDGETS = {
    "regression_threshold": 0.10,
    "metrics": {
        "cold_start_ms": {"label": "冷启动", "unit": "ms", "device": 1200, "emulator": 8000,
                          "baseline": {"device": None, "emulator": 5000}},
        "asr_rtf": {"label": "识别实时率", "unit": "x", "device": 0.1, "emulator": 0.8,
                    "baseline": {"device": None, "emulator": None}},
        "pss_peak_mb": {"label": "内存峰值", "unit": "MB", "device": 2500, "emulator": 3000,
                        "baseline": {"device": None, "emulator": None}},
    },
}


def result(metrics, emulator=True):
    return {"schema": 1, "device": {"model": "sdk_gphone64_x86_64", "is_emulator": emulator, "cpus": 4},
            "metrics": {k: {"value": v, "unit": "ms"} for k, v in metrics.items()}, "notes": ["测试备注"]}


class PerfReportTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        self.budgets = self.dir / "budgets.json"
        self.budgets.write_text(json.dumps(BUDGETS, ensure_ascii=False), encoding="utf-8")
        self.summary = self.dir / "summary.md"
        self._env = os.environ.pop("PERF_STRICT", None)
        self._gh = os.environ.pop("GITHUB_STEP_SUMMARY", None)

    def tearDown(self):
        self.tmp.cleanup()
        for k, v in (("PERF_STRICT", self._env), ("GITHUB_STEP_SUMMARY", self._gh)):
            if v is not None:
                os.environ[k] = v
            else:
                os.environ.pop(k, None)

    def write(self, name, data):
        p = self.dir / name
        p.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
        return str(p)

    def run_main(self, *args):
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = pr.main(["--budgets", str(self.budgets), "--summary", str(self.summary), *args])
        return rc, buf.getvalue()

    # ---------- 判定逻辑 ----------

    def test_all_within_budget_passes(self):
        r = self.write("r.json", result({"cold_start_ms": 5100, "asr_rtf": 0.3, "pss_peak_mb": 2000}))
        rc, out = self.run_main("--results", r, "--strict")
        self.assertEqual(rc, 0)
        md = self.summary.read_text(encoding="utf-8")
        self.assertIn("| 指标 | 实测 | 模拟器门槛 | 真机目标 | 是否达标 | 相对 baseline |", md)
        self.assertIn("| 冷启动 | 5100 ms | 8000 ms | 1200 ms | 达标 | +2.0% |", md)
        self.assertIn("| 识别实时率 | 0.300x | 0.800x | 0.100x | 达标 | — |", md)
        self.assertNotIn("::warning", out)

    def test_over_budget_warns_but_passes_by_default(self):
        r = self.write("r.json", result({"cold_start_ms": 5000, "asr_rtf": 0.9, "pss_peak_mb": 2000}))
        rc, out = self.run_main("--results", r)
        self.assertEqual(rc, 0)
        self.assertIn("::warning title=性能::识别实时率（asr_rtf）实测 0.900x 超出模拟器门槛 0.800x", out)
        self.assertIn("**超标**", self.summary.read_text(encoding="utf-8"))

    def test_over_budget_fails_in_strict_mode_via_env(self):
        r = self.write("r.json", result({"cold_start_ms": 5000, "asr_rtf": 0.9, "pss_peak_mb": 2000}))
        os.environ["PERF_STRICT"] = "1"
        rc, out = self.run_main("--results", r)
        self.assertEqual(rc, 1)
        self.assertIn("::error title=性能::", out)

    def test_regression_over_10_percent(self):
        # 5600 比基线 5000 慢 12%：在门槛内但退步超过 10%
        r = self.write("r.json", result({"cold_start_ms": 5600, "asr_rtf": 0.3, "pss_peak_mb": 2000}))
        rc, out = self.run_main("--results", r)
        self.assertEqual(rc, 0)
        self.assertIn("退步 12.0%", out)
        md = self.summary.read_text(encoding="utf-8")
        self.assertIn("达标 / **退步**", md)
        self.assertIn("**+12.0%**", md)
        rc, _ = self.run_main("--results", r, "--strict")
        self.assertEqual(rc, 1)

    def test_regression_within_10_percent_ok(self):
        r = self.write("r.json", result({"cold_start_ms": 5450, "asr_rtf": 0.3, "pss_peak_mb": 2000}))
        rc, out = self.run_main("--results", r, "--strict")
        self.assertEqual(rc, 0)
        self.assertNotIn("::warning", out)
        self.assertNotIn("::error", out)

    def test_improvement_shows_negative_change(self):
        rows, problems = pr.evaluate(pr.load_results([self.write("r.json", result({"cold_start_ms": 4000}))]),
                                     BUDGETS, "emulator")
        row = next(x for x in rows if x["name"] == "cold_start_ms")
        self.assertAlmostEqual(row["change"], -0.2)
        self.assertEqual(pr.change_text(row, 0.1), "-20.0%")
        self.assertEqual(problems, [])

    def test_device_profile_auto_detected(self):
        r = self.write("r.json", result({"cold_start_ms": 1500, "asr_rtf": 0.05, "pss_peak_mb": 2000}, emulator=False))
        rc, out = self.run_main("--results", r)
        self.assertEqual(rc, 0)
        self.assertIn("超出真机门槛 1200 ms", out)
        self.assertIn("按**真机**门槛判定", self.summary.read_text(encoding="utf-8"))

    def test_profile_override(self):
        res = pr.load_results([self.write("r.json", result({}, emulator=False))])
        self.assertEqual(pr.pick_profile("emulator", res), "emulator")
        self.assertEqual(pr.pick_profile("auto", res), "device")
        self.assertEqual(pr.pick_profile("auto", {"device": {}}), "emulator")

    # ---------- 输入处理 ----------

    def test_merge_multiple_files_and_extra_metrics(self):
        a = self.write("a.json", result({"asr_rtf": 0.3, "pss_peak_mb": 2000, "tts_full_ms": 900}))
        b = {"metrics": {"cold_start_ms": {"value": 4000, "unit": "ms", "samples": [4000, 4100, 3900]}}}
        b = self.write("b.json", b)
        rc, out = self.run_main("--results", a, b, "--output", str(self.dir / "out.json"))
        self.assertEqual(rc, 0)
        md = self.summary.read_text(encoding="utf-8")
        self.assertIn("| 冷启动 | 4000 ms |", md)
        self.assertIn("其他测量", md)
        self.assertIn("| tts_full_ms | 900 ms |", md)
        out_json = json.loads((self.dir / "out.json").read_text(encoding="utf-8"))
        self.assertEqual(out_json["profile"], "emulator")
        self.assertEqual(out_json["results"]["device"]["model"], "sdk_gphone64_x86_64")
        self.assertEqual(len(out_json["results"]["sources"]), 2)

    def test_missing_metric_is_warning_not_failure(self):
        r = self.write("r.json", result({"cold_start_ms": 5000, "asr_rtf": 0.3}))
        rc, out = self.run_main("--results", r, "--strict")
        self.assertEqual(rc, 0)
        self.assertIn("::warning title=性能::未测到 内存峰值（pss_peak_mb）", out)
        self.assertIn("| 内存峰值 | — | 3000 MB | 2500 MB | 未测到 | — |", self.summary.read_text(encoding="utf-8"))

    def test_missing_results_file(self):
        good = self.write("r.json", result({"cold_start_ms": 5000}))
        rc, out = self.run_main("--results", good, str(self.dir / "nope.json"))
        self.assertEqual(rc, 0)
        self.assertIn("没有取到性能结果文件", out)
        # 一个结果都没有：默认只警告，严格模式失败
        rc, _ = self.run_main("--results", str(self.dir / "nope.json"))
        self.assertEqual(rc, 0)
        rc, out = self.run_main("--results", str(self.dir / "nope.json"), "--strict")
        self.assertEqual(rc, 1)
        self.assertIn("没有任何性能结果", out)

    def test_corrupt_results_file_skipped(self):
        bad = self.dir / "bad.json"
        bad.write_text("{not json", encoding="utf-8")
        res = pr.load_results([str(bad)])
        self.assertEqual(res["sources"], [])
        self.assertTrue(res["missing"][0].startswith(str(bad)))

    def test_plain_number_metric_accepted(self):
        res = pr.load_results([self.write("r.json", {"metrics": {"cold_start_ms": 4321, "bad": "x", "flag": True}})])
        self.assertEqual(res["metrics"], {"cold_start_ms": {"value": 4321}})

    def test_summary_falls_back_to_github_env(self):
        r = self.write("r.json", result({"cold_start_ms": 5000}))
        gh = self.dir / "gh_summary.md"
        os.environ["GITHUB_STEP_SUMMARY"] = str(gh)
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = pr.main(["--budgets", str(self.budgets), "--results", r])
        self.assertEqual(rc, 0)
        self.assertIn("## 性能基准", gh.read_text(encoding="utf-8"))

    def test_update_baseline(self):
        r = self.write("r.json", result({"cold_start_ms": 4800, "asr_rtf": 0.25, "unknown_ms": 1}))
        rc, _ = self.run_main("--results", r, "--update-baseline")
        self.assertEqual(rc, 0)
        b = json.loads(self.budgets.read_text(encoding="utf-8"))
        self.assertEqual(b["metrics"]["cold_start_ms"]["baseline"], {"device": None, "emulator": 4800})
        self.assertEqual(b["metrics"]["asr_rtf"]["baseline"]["emulator"], 0.25)
        self.assertIsNone(b["metrics"]["pss_peak_mb"]["baseline"]["emulator"])
        self.assertNotIn("unknown_ms", b["metrics"])

    def test_fmt(self):
        self.assertEqual(pr.fmt(None, "ms"), "—")
        self.assertEqual(pr.fmt(1234.56, "ms"), "1235 ms")
        self.assertEqual(pr.fmt(42.0, "ms"), "42 ms")
        self.assertEqual(pr.fmt(42.25, "ms"), "42.2 ms")
        self.assertEqual(pr.fmt(0.1234, "x"), "0.123x")
        self.assertEqual(pr.fmt(7, ""), "7")

    def test_real_budgets_file_is_consistent(self):
        """仓库里的 budgets.json：每项都有两档门槛且模拟器门槛不低于真机目标"""
        path = Path(__file__).resolve().parents[1] / "perf" / "budgets.json"
        b = json.loads(path.read_text(encoding="utf-8"))
        self.assertGreater(len(b["metrics"]), 5)
        for name, spec in b["metrics"].items():
            for k in ("label", "unit", "device", "emulator", "baseline"):
                self.assertIn(k, spec, f"{name} 缺少 {k}")
            self.assertGreaterEqual(spec["emulator"], spec["device"], name)
            self.assertEqual(set(spec["baseline"]), {"device", "emulator"}, name)

    def test_kotlin_benchmark_metric_names_match_budgets(self):
        """PerfBenchmarkTest.kt 与 CI 脚本记录的指标名必须覆盖 budgets.json 里的每一项（防止改名后报告全是“未测到”）"""
        root = Path(__file__).resolve().parents[2]
        kt = root / "app/src/androidTest/java/com/offlinetranslator/app/PerfBenchmarkTest.kt"
        sh = root / "tests/ci/run_perf_tests.sh"
        text = kt.read_text(encoding="utf-8") + (sh.read_text(encoding="utf-8") if sh.exists() else "")
        b = json.loads((root / "tests/perf/budgets.json").read_text(encoding="utf-8"))
        for name in b["metrics"]:
            self.assertTrue(f'"{name}"' in text or f"'{name}'" in text, f"没有任何地方产出指标 {name}")


if __name__ == "__main__":
    unittest.main(verbosity=2)
