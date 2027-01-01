"""离线翻译测试：用真实 Hy-MT3 模型跑 6 种语言之间全部 30 个方向，检查输出语言并统计耗时。
提示词写法与 App 的 OfflineTranslator.buildPrompt 一致（单元测试会核对）。

用法：python3 mt_test.py mt_cli路径 模型.gguf 线程数 [报告.md] [--vnx-cli=voxnexus-mt-cli --vnx-base=原版.gguf] [--fast-only=1]
N1：给了 --vnx-cli/--vnx-base 时，App 快速档交给快速小模型的方向（ModelCatalog.VNX_DIRECTIONS 里在这 6 种语言之间的）
再照 App 的前后处理用小模型翻一遍（tests/adult_dialogue/app_route.py）；小模型翻不出来、没过译文自检、译成别的文字都算失败。
"""
import json
import subprocess
import sys
from pathlib import Path

LANGS = {  # code: (中文名, 英文名)
    "zh": ("中文", "Chinese"), "en": ("英语", "English"), "ja": ("日语", "Japanese"),
    "vi": ("越南语", "Vietnamese"), "th": ("泰语", "Thai"), "ko": ("韩语", "Korean"), "ru": ("俄语", "Russian"),
}
SOURCE = {
    "zh": "你好，请问附近有便宜一点的酒店吗？",
    "en": "Hello, is there a cheaper hotel nearby?",
    "ja": "こんにちは、この近くにもう少し安いホテルはありますか。",
    "vi": "Xin chào, gần đây có khách sạn nào rẻ hơn không?",
    "th": "สวัสดีครับ แถวนี้มีโรงแรมที่ราคาถูกกว่านี้ไหมครับ",
    "ko": "안녕하세요, 이 근처에 좀 더 싼 호텔이 있나요?",
    "ru": "Здравствуйте, здесь поблизости есть гостиница подешевле?",
}


def build_prompt(text: str, src: str, tgt: str) -> str:
    if src == "zh" or tgt == "zh":
        return f"将以下文本翻译为{LANGS[tgt][0]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
    return f"Translate the following segment into {LANGS[tgt][1]}, without additional explanation.\n\n{text}"


def script_ok(lang: str, s: str) -> bool:
    has = lambda lo, hi: any(lo <= c <= hi for c in s)  # noqa: E731
    kana = has("぀", "ヿ")
    cjk = has("一", "鿿")
    thai = has("฀", "๿")
    hangul = has("가", "힣")
    latin = sum(c.isascii() and c.isalpha() for c in s)
    viet = any(c in "ăâđêôơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ" for c in s.lower())
    return {
        "zh": cjk and not kana and not thai and not hangul,
        "en": latin >= 5 and not cjk and not thai and not hangul,
        "ja": kana,
        "vi": viet,
        "th": thai,
        "ko": hangul and not kana,
        "ru": sum("\u0400" <= c <= "\u04ff" for c in s) >= 5 and not cjk,
    }[lang]


def fast_tier(opt, threads):
    """快速档小模型那几个方向：返回 (行, 失败)"""
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "adult_dialogue"))
    import app_route
    pairs = [(a, b) for a in LANGS for b in LANGS if a != b and app_route.eligible(a, b, False)]
    r = app_route.VnxRunner(opt["vnx-cli"], opt["vnx-base"], None, threads)
    got = r.translate([(SOURCE[a], a, b, False) for a, b in pairs])
    rows, bad = [], []
    for (a, b), (y, ms) in zip(pairs, got):
        ok = y is not None and script_ok(b, y)
        rows.append(dict(src=a, tgt=b, out=y or "（小模型没翻出来/自检没过，App 会交混元）", ms=ms, ok=ok))
        if not ok:
            bad.append(f"快速小模型 {a}->{b}: {(y or '没翻出来')[:60]}")
    return rows, bad


def main():
    opt = dict(x[2:].split("=", 1) for x in sys.argv[1:] if x.startswith("--") and "=" in x)
    sys.argv = [x for x in sys.argv if not x.startswith("--")]
    cli, model, threads = sys.argv[1], sys.argv[2], sys.argv[3]
    report = Path(sys.argv[4]) if len(sys.argv) > 4 else None
    pairs = [(a, b) for a in LANGS for b in LANGS if a != b] if not opt.get("fast-only") else [("zh", "en")]   # --fast-only=1：混元只跑一句（模型测试那边全跑过）
    lines = [build_prompt(SOURCE[a], a, b).replace("\n", "\\n") for a, b in pairs]
    proc = subprocess.run([cli, model, threads], input="\n".join(lines) + "\n", capture_output=True, text=True, errors="replace", timeout=3600)
    if proc.returncode != 0:
        print(proc.stderr[-3000:])
        sys.exit("mt_cli 运行失败")
    outs = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")]
    load_ms = outs[0]["load_ms"]
    rows, failures = [], []
    for (a, b), r in zip(pairs, outs[1:]):
        ok = bool(r["out"].strip()) and script_ok(b, r["out"]) and r["out"].strip() != SOURCE[a]
        rows.append(dict(src=a, tgt=b, out=r["out"].strip(), first_ms=r["first_ms"], total_ms=r["total_ms"], ok=ok,
                         n_prompt=r.get("n_prompt"), n_gen=r.get("n_gen"), prefill_ms=r.get("prefill_ms"),
                         decode_ms=r.get("decode_ms"), sample_ms=r.get("sample_ms")))
        if not ok:
            failures.append(f"{a}->{b}: {r['out'][:60]}")

    fast_rows = []
    if opt.get("vnx-cli") and opt.get("vnx-base"):
        fast_rows, fast_bad = fast_tier(opt, threads)
        failures += fast_bad
    totals = sorted(r["total_ms"] for r in rows)
    summary = dict(load_ms=load_ms, median_total_ms=totals[len(totals) // 2], max_total_ms=totals[-1],
                   passed=sum(r["ok"] for r in rows), total=len(rows), failures=failures)
    print(json.dumps(dict(summary=summary, rows=rows), ensure_ascii=False, indent=1))
    if report:
        md = ["## 离线翻译测试（Hy-MT3-1.8B Q4_K_M）", "",
              f"模型加载 {load_ms/1000:.1f} 秒；单句翻译耗时中位数 {summary['median_total_ms']/1000:.2f} 秒，"
              f"最慢 {summary['max_total_ms']/1000:.2f} 秒（CI 电脑 {threads} 线程，手机会不同）；"
              f"通过 {summary['passed']}/{summary['total']}", "",
              "| 方向 | 结果 | 译文 | 首字(秒) | 总耗时(秒) | 生成字数 | 生成速度(词元/秒) | 采样耗时(秒) |",
              "| --- | --- | --- | --- | --- | --- | --- | --- |"]
        for r in rows:
            speed = (r["n_gen"] - 1) / (r["decode_ms"] / 1000) if r.get("decode_ms") else 0
            md.append(f"| {r['src']}→{r['tgt']} | {'通过' if r['ok'] else '失败'} | {r['out'].replace('|', '/')} | "
                      f"{r['first_ms']/1000:.2f} | {r['total_ms']/1000:.2f} | {r.get('n_gen')} | {speed:.1f} | {(r.get('sample_ms') or 0)/1000:.2f} |")
        if fast_rows:
            md += ["", f"### 快速档：快速小模型（VoxNexus-MT-0.6B 原版，照 App 前后处理）{sum(r['ok'] for r in fast_rows)}/{len(fast_rows)} 通过", "",
                   "| 方向 | 结果 | 译文 | 每句(秒，含加载摊销) |", "| --- | --- | --- | --- |"]
            for r in fast_rows:
                md.append(f"| {r['src']}→{r['tgt']} | {'通过' if r['ok'] else '失败'} | {r['out'].replace('|', '/')} | {r['ms']/1000:.2f} |")
        report.write_text("\n".join(md) + "\n", encoding="utf-8")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
