"""离线翻译测试：用真实 Hy-MT3 模型跑 6 种语言之间全部 30 个方向，检查输出语言并统计耗时。
提示词写法与 App 的 OfflineTranslator.buildPrompt 一致（单元测试会核对）。

用法：python3 mt_test.py mt_cli路径 模型.gguf 线程数 [报告.md]
"""
import json
import subprocess
import sys
from pathlib import Path

LANGS = {  # code: (中文名, 英文名)
    "zh": ("中文", "Chinese"), "en": ("英语", "English"), "ja": ("日语", "Japanese"),
    "vi": ("越南语", "Vietnamese"), "th": ("泰语", "Thai"), "ko": ("韩语", "Korean"),
}
SOURCE = {
    "zh": "你好，请问附近有便宜一点的酒店吗？",
    "en": "Hello, is there a cheaper hotel nearby?",
    "ja": "こんにちは、この近くにもう少し安いホテルはありますか。",
    "vi": "Xin chào, gần đây có khách sạn nào rẻ hơn không?",
    "th": "สวัสดีครับ แถวนี้มีโรงแรมที่ราคาถูกกว่านี้ไหมครับ",
    "ko": "안녕하세요, 이 근처에 좀 더 싼 호텔이 있나요?",
}


TALK_ZH = ("这是两个人面对面的日常口语对话。请像中文母语者平时说话那样翻译：自然、口语化、简短，"
           "该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n")  # = App OfflineTranslator.talkPrefix（外语→中文）


def build_prompt(text: str, src: str, tgt: str) -> str:
    if src == "zh" or tgt == "zh":
        return (TALK_ZH if tgt == "zh" else "") + f"将以下文本翻译为{LANGS[tgt][0]}，注意只需要输出翻译后的结果，不要额外解释：\n\n{text}"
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
    }[lang]


def main():
    cli, model, threads = sys.argv[1], sys.argv[2], sys.argv[3]
    report = Path(sys.argv[4]) if len(sys.argv) > 4 else None
    pairs = [(a, b) for a in LANGS for b in LANGS if a != b]
    lines = [build_prompt(SOURCE[a], a, b).replace("\n", "\\n") for a, b in pairs]
    proc = subprocess.run([cli, model, threads], input="\n".join(lines) + "\n", capture_output=True, text=True, timeout=3600)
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
        report.write_text("\n".join(md) + "\n", encoding="utf-8")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
