#!/usr/bin/env python3
"""“中文 + 某种外语”两选一的语种判断快测（和 App 自动模式同一套规则：Whisper base 先判，
不是中文也不是对方那一族时再问 SenseVoice，见 tests/speech_e2e/app_chain.py 的 pick_lang_whisper_checked）。

用法：python3 lid_pair.py <外语代码> <外语录音目录> <中文录音目录> <Whisper base 目录> <SenseVoice 目录> <报告.md> [每边句数=300] [线程=2]
录音目录 = 含 manifest.jsonl 和 wav/ 的那一层。整句和只听开头 3 秒各量一遍。
"""
import collections, json, random, sys, wave
from pathlib import Path
import numpy as np

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tests/speech_e2e"))
import app_chain as ac  # noqa: E402


def load(d: Path, n, seed=7):
    rows = [json.loads(x) for x in open(d / "manifest.jsonl", encoding="utf-8")]
    rows = [r for r in rows if 1.5 <= r.get("dur", 3) <= 20]
    by = collections.defaultdict(list)
    for r in rows:
        by[r.get("corpus", "")].append(r)
    rnd = random.Random(seed)
    out = []
    for c in sorted(by):   # 各语料平均取
        rnd.shuffle(by[c])
        out += by[c][: max(1, n // len(by))]
    return out[:n]


def read(p):
    with wave.open(str(p)) as w:
        return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768


def main():
    lang, fd, zd, wd, sd, rep = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]), Path(sys.argv[4]), Path(sys.argv[5]), sys.argv[6]
    n = int(sys.argv[7]) if len(sys.argv) > 7 else 300
    th = int(sys.argv[8]) if len(sys.argv) > 8 else 2
    lid = ac.build_lid(wd, th)
    sv = ac.build_recognizer(sd, "zh", th, lid=True)
    stat = {}
    for truth, d in [(lang, fd), ("zh", zd)]:
        for r in load(d, n):
            wav = read(d / r["wav"])
            for cut, w in [("整句", wav), ("开头3秒", wav[: 3 * ac.SR])]:
                code = ac.whisper_lang(lid, w)
                svc = ""
                if ac.needs_sv_check(code, "zh", lang):
                    s = sv.create_stream(); s.accept_waveform(ac.SR, w); sv.decode_stream(s)
                    svc = getattr(s.result, "lang", "")
                got = ac.pick_lang_whisper_checked(code, svc, "zh", lang)
                k = (truth, cut, r.get("corpus", ""))
                st = stat.setdefault(k, dict(n=0, ok=0, raw=collections.Counter()))
                st["n"] += 1; st["ok"] += got == truth; st["raw"][code] += 1
    lines = [f"# 语种判断快测：中文 + {ac.__dict__.get('LANG_NAMES', {}).get(lang, lang)}（两选一，和 App 自动模式同一套规则）", "",
             "| 实际说的 | 听多长 | 语料 | 句数 | 判对 | Whisper 原始标签（前几个） |", "|---|---|---|---|---|---|"]
    tot = collections.defaultdict(lambda: [0, 0])
    for (truth, cut, c), st in sorted(stat.items()):
        raw = "、".join(f"{k or '空'} {v}" for k, v in st["raw"].most_common(4))
        lines.append(f"| {truth} | {cut} | {c} | {st['n']} | {st['ok'] / st['n']:.1%} | {raw} |")
        tot[(truth, cut)][0] += st["n"]; tot[(truth, cut)][1] += st["ok"]
    lines += ["", "合计："] + [f"- 实际 {t}、{cut}：{ok}/{n}（{ok / n:.1%}）" for (t, cut), (n, ok) in sorted(tot.items())]
    Path(rep).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
