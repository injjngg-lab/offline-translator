"""专名词表误换检查（D-007N）：拿中↔越泰老日韩平行句子（OpenSubtitles 字幕对、项目自写口语台词，含普通和成人），
看原文里被词表认出、要换掉的专名，在人工/字幕参考译文里是不是同一个名字（参考里出现这条的译法或另一种写法 = 换对了）。
参考里找不到的不一定是换错（字幕常意译、用代词），所以都列进报告逐条看。
用法：python3 tests/bench/proper_names_asia/eval_corpus.py [报告输出 jsonl]"""
import glob
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(HERE.parent))
import proper_names_asia as pna  # noqa: E402

LS = pna.LANGS


def norm(s, l):
    s = s.lower()
    return re.sub(r"\s+", "", s) if l in ("th", "lo", "zh", "ja") else s


def main():
    P = pna.shared()
    pairs = defaultdict(list)
    for p in sorted(glob.glob(str(ROOT / "tests/mt_big/subs/*.jsonl")) + glob.glob(str(ROOT / "tests/mt_big/gen/*/*.jsonl"))):
        for line in open(p, encoding="utf-8"):
            r = json.loads(line)
            s, t = r.get("src_lang"), r.get("tgt_lang")
            if not s:
                s, t = Path(p).name.split(".")[0].split("-")
            if "zh" not in (s, t) or (s if s != "zh" else t) not in LS:
                continue
            refs = r["ref"] if isinstance(r["ref"], list) else [r["ref"]]
            pairs[(s, t)].append((r["src"], [x for x in refs if x]))
    rep, rows = {}, []
    for (s, t), items in sorted(pairs.items()):
        n_sent = n_hit = ok = bad = 0
        for src, refs in items:
            _, ins = P.mix(src, s, t)
            if not ins:
                continue
            n_sent += 1
            hs = P.hits(src, s)
            for (a, b, j), (orig, out) in zip([h for h in hs if P.entries[h[2]].get(t)], ins):
                n_hit += 1
                e = P.entries[j]
                cands = {norm(out, t)} | {norm(f.lstrip("^"), t) for f in e[t][1]}
                good = any(any(c and c in norm(r, t) for c in cands) for r in refs)
                ok += good
                bad += not good
                if not good:
                    rows.append({"dir": f"{s}-{t}", "src": src, "form": orig, "out": out, "ref": refs[0]})
        rep[f"{s}-{t}"] = {"句子": len(items), "有专名替换的句子": n_sent, "替换次数": n_hit, "参考里有同名": ok, "参考里找不到": bad}
        print(f"{s}->{t}: 句子 {len(items)}，有替换 {n_sent}，替换 {n_hit}，参考里有同名 {ok}，找不到 {bad}", flush=True)
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE / "eval_corpus_miss.jsonl"
    out.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    json.dump(rep, open(out.with_suffix(".summary.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)


main()
