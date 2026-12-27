#!/usr/bin/env python3
"""识别后处理不误改：本来就对的中英文句子，过一遍 App 的识别后处理（规则纠错、中文同音纠错、新词纠错）不该被改（G-asrfix，N1 扩大样本）。

以前只有 tests/asr_correct/cases.jsonl 里 36 句没错的句子；N1（用户 12-27 同意清单第七轮）扩到上千句：
普通对话回归集、normal3、带前文对话题（tests/natural/ctx_dialogues）里的中文和英文原文，都是人写的正确句子。
后处理用整链路测试的 Python 对照实现（tests/speech_e2e/app_chain.post，和 App 逐条核对过，AsrPostMirrorTest）：
英语走快速档 VNX 那条路的 cleanup + EnglishAsrFixer + 新词纠错；中文走 SenseVoice 那条（cleanup + 同音纠错 + 数字统一 + 新词纠错）。
中文数字统一成阿拉伯数字是用户要的写法（R87），原句也按同样规则统一后再比，不算误改。

用法：python3 tests/asr_correct/nochange.py [--max-rate 1.0] [--show 30] [--out 结果.jsonl]
退出码：误改比例超过 --max-rate（%）→ 1
"""
import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
sys.path.insert(0, str(ROOT / "tests/bench"))


# 明知会改、有意这么做的（不算误改，写清原因）
KNOWN = {
    "Listen, Nate, your brother called twice while you were out.":
        "英语规则“Listen, Nate”→“mate”（真机多次把 mate 听成 Nate，D-004E 起有意改；真叫 Nate 的会被改，已知取舍）",
    "For fun, he started streaming every night, and now he believes he can make a solid new pornogium in a few months.":
        "这句普通对话回归题本身就是识别听错的样子（真机把 Douyin 听成 pornogium），按读音纠回是对的（D-004W）",
}


def sentences():
    """(语言, 句子, 来源)；同一句只算一次"""
    out, seen = [], set()

    def add(lang, text, src):
        t = (text or "").strip()
        if lang in ("zh", "en") and t and (lang, t) not in seen:
            seen.add((lang, t))
            out.append((lang, t, src))
    for p in sorted((ROOT / "tests/general").glob("*.jsonl")):
        for ln in p.read_text(encoding="utf-8").splitlines():
            if ln.strip():
                c = json.loads(ln)
                add(c["src_lang"], c["src"], p.stem)
    for p in sorted((ROOT / "tests/adult_dialogue/normal3").glob("*.jsonl")):
        for ln in p.read_text(encoding="utf-8").splitlines():
            if ln.strip():
                c = json.loads(ln)
                add(c["src_lang"], c["src"], "normal3")
    for p in sorted((ROOT / "tests/natural/ctx_dialogues").glob("*.jsonl")):
        for ln in p.read_text(encoding="utf-8").splitlines():
            if ln.strip():
                c = json.loads(ln)
                add(c["s"], c["src"], "ctx_dialogues")
    for ln in (ROOT / "tests/asr_correct/cases.jsonl").read_text(encoding="utf-8").splitlines():
        if ln.strip():
            c = json.loads(ln)
            if c["asr"] == c["ref"]:
                add(c["lang"], c["asr"], "asr_correct")
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--max-rate", type=float, default=0.3, help="误改比例上限（%%）；N1 首次 2451 句 0 句误改")
    ap.add_argument("--show", type=int, default=30)
    ap.add_argument("--out")
    a = ap.parse_args()
    import app_chain as ac
    import zh_numbers
    packs = {"en": None, "zh": ac.M_SENSEVOICE}   # 中文同音纠错在 SenseVoice、小米特大两条路都做；小米那条另有加标点，正确句子用不上
    rows = []
    for lang, t, src in sentences():
        got = ac.post(t, lang, packs[lang])
        want = zh_numbers.normalize(ac.cleanup(t, lang)) if lang == "zh" else ac.cleanup(t, lang)
        rows.append(dict(lang=lang, src=src, text=t, out=got, changed=got != want and t not in KNOWN, known=KNOWN.get(t) if got != want else None,
                         cleanup_changed=want != t))
    by = {}
    for r in rows:
        k = r["lang"]
        by.setdefault(k, [0, 0])
        by[k][0] += r["changed"]
        by[k][1] += 1
    total = sum(n for _, n in by.values())
    bad = sum(c for c, _ in by.values())
    print(f"## 识别后处理不误改：{total} 句本来就对的句子，被纠错改动 {bad} 句（{100 * bad / max(total, 1):.2f}%）")
    for k, (c, n) in sorted(by.items()):
        print(f"- {k}：{c}/{n}（{100 * c / max(n, 1):.2f}%）")
    for r in rows:
        if r["known"]:
            print(f"  · 有意改的（不算）：{r['text']} → {r['out']}（{r['known']}）")
    shown = [r for r in rows if r["changed"]][:a.show]
    for r in shown:
        print(f"  ✗ [{r['lang']} {r['src']}] {r['text']}  →  {r['out']}")
    if a.out:
        Path(a.out).write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    rate = 100 * bad / max(total, 1)
    print("结论：", "通过" if rate <= a.max_rate else f"失败（超过 {a.max_rate}%）")
    return 0 if rate <= a.max_rate else 1


if __name__ == "__main__":
    sys.exit(main())
