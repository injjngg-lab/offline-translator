"""D-001AL：七种新语言成人词表整句对比。混元 1.8B 把 adult_testset_new8 的句子带词表 / 不带词表各翻一遍，
外→中用原文，中→外用第一条中文参考；只翻词表在这句里给了译法的句子。给评审看整句意思对不对、地道不地道。

  python3 tests/lexicon_ab/new8_ab.py mt_cli model.gguf out.jsonl [--langs ru,es] [--threads 4] [--reuse 上次的out.jsonl]

每行：{"l","d","id","kind","src","ref","mode","terms","none","with"}
  mode=int   亲密模式（露骨/暧昧句按对话里已在成人语境 warm=True；像成人话的普通句按冷启动）
  mode=off   亲密模式关（只跑像成人话的普通句：看词表会不会把普通句带偏）
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
for p in ("tests/bench", "tests/adult_dialogue", "tests/lexicon_ab"):
    sys.path.insert(0, str(ROOT / p))
import adult_lexicon  # noqa: E402
import prompts  # noqa: E402
import scene_terms  # noqa: E402
from run import llm, opt  # noqa: E402

NAMES = {"es": ("西班牙语", "Spanish"), "pt": ("葡萄牙语", "Portuguese"), "fr": ("法语", "French"),
         "de": ("德语", "German"), "id": ("印尼语", "Indonesian"), "tl": ("菲律宾语", "Filipino")}
for k, v in NAMES.items():
    prompts.LANGS.setdefault(k, v)


def terms(x, s, t, adult, warm):
    g = adult_lexicon.glossary(x, s, t, adult=adult, warm=warm)
    return scene_terms.merge(g, x, s, t, 8 if adult else 6, intimate=adult)


def main(argv):
    cli, gguf, outp = argv[:3]
    th = opt(argv, "--threads", "4")
    langs = opt(argv, "--langs", "ru,es,pt,fr,de,id,tl").split(",")
    num = prompts.spoken_numbers.normalize
    reuse_with = {}   # 词表提示和上次一样的句子，带词表的译文也直接拿来（贪心解码，同样输入同样输出）
    reuse = {}   # --reuse 上一次的结果：不带词表的译文不变，直接拿来，只重翻带词表的
    if opt(argv, "--reuse"):
        for line in open(opt(argv, "--reuse"), encoding="utf-8"):
            r = json.loads(line)
            s, t = r["d"].split("-")
            reuse[(s, t, r["src"])] = r["none"]
            reuse_with[(s, t, r["src"], r["mode"], json.dumps(r["terms"], ensure_ascii=False))] = r["with"]
    with open(outp, "a", encoding="utf-8") as f:
        for l in langs:
            items = [json.loads(x) for x in open(ROOT / f"tests/bench/lexicon/adult_testset_new8/{l}.jsonl", encoding="utf-8")]
            jobs = []
            for c in items:
                for s, t, x in ((l, "zh", c["src"]), ("zh", l, c["ref"][0])):
                    modes = [("int", True, c["kind"] != "lookalike")]
                    if c["kind"] == "lookalike":
                        modes.append(("off", False, False))
                    for m, adult, warm in modes:
                        ts = terms(x, s, t, adult, warm)
                        if ts:
                            jobs.append((c, s, t, x, m, ts))
            base = dict(reuse)
            need = sorted({(s, t, x) for _, s, t, x, _, _ in jobs} - set(base))
            outs = llm(cli, gguf, th, [prompts.base(num(x, s), s, t) for s, t, x in need]) if need else []
            base.update(zip(need, outs))
            rk = [(s, t, x, m, json.dumps([list(a) for a in ts], ensure_ascii=False)) for _, s, t, x, m, ts in jobs]
            todo = [i for i, k in enumerate(rk) if k not in reuse_with]
            got = llm(cli, gguf, th, [prompts.terms_prefix(jobs[i][5]) + prompts.base(num(jobs[i][3], jobs[i][1]), jobs[i][1], jobs[i][2]) for i in todo]) if todo else []
            withs = [reuse_with.get(k) for k in rk]
            for i, w in zip(todo, got):
                withs[i] = w
            for i, ((c, s, t, x, m, ts), w) in enumerate(zip(jobs, withs)):
                f.write(json.dumps({"l": l, "d": f"{s}-{t}", "id": c["id"], "kind": c["kind"], "src": x, "ref": c["ref"] if s != "zh" else [c["src"]],
                                    "mode": m, "terms": ts, "none": base[(s, t, x)], "with": w, "new": i in set(todo)}, ensure_ascii=False) + "\n")
            f.flush()
            print(l, "句子", len(items), "带词表", len(jobs), "其中重翻", len(todo), "不带词表新翻", len(need), flush=True)


if __name__ == "__main__":
    main(sys.argv[1:])
