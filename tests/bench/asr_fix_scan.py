"""识别后纠错会不会把对的改错（D-001O，12-24 热词误听复查）。

拿整链路测试留下的逐条识别结果（detail-asr.jsonl：有 hyp_raw 用它，没有就用 hyp），按 App 现在的后处理
（app_chain.post：英语规则 / 中文同音纠错 / 新词错写和读音纠回）分别按“普通模式”“亲密模式开”各跑一遍，
和只做 cleanup 的结果比，逐句看错误率变好还是变差。词表扩充、改纠错规则之后重跑这个看有没有误改。

用法：PYTHONPATH=<jieba 源码目录> python3 tests/bench/asr_fix_scan.py detail-asr.jsonl [...] --out 报告.md [--json 逐条.json]
分组：adult = 亲密台词（style=intimate）；real = 真人录音（日常、播报、会议等）；synth = 其他合成台词（旅行、约会、快语速）。
"""
import argparse
import collections
import json
import sys
import unicodedata
from functools import lru_cache
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent / "speech_e2e")]
import app_chain as ac  # noqa: E402
import new_words  # noqa: E402

CHAR = {"zh", "ja", "ko", "th", "lo"}


def norm(s, lang):
    s = unicodedata.normalize("NFKC", s or "").lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    return list(s.replace(" ", "")) if lang in CHAR else s.split()


def ed(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1):
            c.append(min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]


_NW = None


@lru_cache(None)
def run(raw, lang, pack, mode):
    global _NW
    t = ac.cleanup(raw, lang)
    if mode == "off" or not t:
        return t
    intim = mode == "intim"
    if _NW is None:
        _NW = (new_words.shared(), {False: new_words.zh_fixer(False), True: new_words.zh_fixer(True)})
    t = ac._post(raw, lang, pack, ctx_hot=intim)
    return _NW[0].fix_asr(t, lang, _NW[1][intim] if lang == "zh" else None, intimate=intim) if t else t


def group(r):
    if r.get("style") == "intimate":
        return "adult"
    return "real" if (r.get("group") or "").startswith("real:") else "synth"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("files", nargs="+")
    ap.add_argument("--out", required=True)
    ap.add_argument("--json")
    a = ap.parse_args()
    S = collections.defaultdict(collections.Counter)
    bad = collections.defaultdict(list)
    rows = []
    for f in a.files:
        for line in open(f, encoding="utf-8"):
            r = json.loads(line)
            raw = r.get("hyp_raw") or r.get("hyp")
            if raw is None or not r.get("text"):
                continue
            lang = r["lang"]
            ref = norm(r["text"], lang)
            h = {m: run(raw, lang, r.get("pack", ""), m) for m in ("off", "norm", "intim")}
            e = {m: ed(norm(v, lang), ref) for m, v in h.items()}
            g = group(r)
            for m in ("norm", "intim"):
                c = S[(lang, g, m)]
                c["n"] += 1
                c["ref"] += len(ref)
                c["e0"] += e["off"]
                c["e"] += e[m]
                if h[m] != h["off"]:
                    c["chg"] += 1
                    if e[m] > e["off"]:
                        c["worse"] += 1
                        bad[(lang, m)].append((g, h["off"], h[m], r["text"]))
                    elif e[m] < e["off"]:
                        c["better"] += 1
            if a.json:
                rows.append({"id": r["id"], "cond": r.get("cond"), "group": g, "off": h["off"], "norm": h["norm"],
                             "intim": h["intim"], "e": e, "n": len(ref)})
    md = ["# 识别后纠错误改扫描（asr_fix_scan.py）", "",
          "比的是“只做 cleanup”和“App 现在的全部后处理”；错误率按字（中日韩泰老）或按词（英越）。", "",
          "| 语言 | 分组 | 模式 | 句次 | 改动 | 变差 | 变好 | 错误率 |", "|---|---|---|---|---|---|---|---|"]
    for (lang, g, m), c in sorted(S.items()):
        md.append(f"| {lang} | {g} | {'亲密模式' if m == 'intim' else '普通'} | {c['n']} | {c['chg']} | {c['worse']} | {c['better']} | "
                  f"{100 * c['e0'] / max(1, c['ref']):.2f}% → {100 * c['e'] / max(1, c['ref']):.2f}% |")
    for (lang, m), v in sorted(bad.items()):
        md += ["", f"## 变差的句子：{lang} {'亲密模式' if m == 'intim' else '普通'}（去重，最多 60 条）", ""]
        seen = set()
        for g, x, y, ref in v:
            if x in seen:
                continue
            seen.add(x)
            md.append(f"- [{g}] {x} → **{y}**（参考：{ref}）")
            if len(seen) >= 60:
                break
    Path(a.out).write_text("\n".join(md) + "\n", encoding="utf-8")
    if a.json:
        Path(a.json).write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
    print("\n".join(md[:len(S) + 6]))


if __name__ == "__main__":
    main()
