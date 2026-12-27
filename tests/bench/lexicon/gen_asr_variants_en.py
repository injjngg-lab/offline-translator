#!/usr/bin/env python3
"""英语识别听错变体（D-013 第 3 项）：给英语的成人说法加上“识别模型按标准拼写/听成近音词”的写法，写进 asr_variants.json 的 en，
由 build.py 并进 adult_lexicon.json（和老挝/泰语的 gen_asr_variants.py 同一种数据，只加数据、不改匹配规则，Python 和 App 都不用改代码）。

为什么：英语亲密台词从录音进不了成人语境，按词对齐看识别结果（d011-synth2-en、d010-newlines 两批明细，SenseVoice 标准档），
成人词被稳定地写成另一种样子：
  - 口语缩写和俚语拼写被写成标准拼写：wanna → want to（52%）、gonna → going to（22%）、cum → come（39%）、cumming → coming。
    这是英语识别的通病：训练文本大多按标准拼写，Whisper 的英语评测标准化（EnglishTextNormalizer）也把 wanna/gonna 统一成
    want to/going to 再算错误率。
  - 识别词表里没有、听成近音的常用词：clit → clip（45%）、panties → pannies（14%）、condom → condo（15%）。
英语按词匹配、没有老挝/泰语那种单字声调错误，所以这里按“整词替换”学：逐句把原文和识别结果按词对齐，数每个成人词被写成什么。

怎么生成：
1. 规则从识别明细里学（--asr，不用要评测的那批明细，避免拿测试集调参）：原文词 x 写成 y 的次数 ÷ x 出现次数 ≥ RULE_MIN、
   次数 ≥ RULE_N 才算；y 是 x 的截断（di ← dick、lu ← lube）或空的不算（那是没听清，不是稳定的写法）；
   只看 WATCH 里的词（成人说法里会出现的口语缩写、成人词），不看普通词。
2. 对每个可触发的说法（任何级别，去掉 @/~ 前缀后按词）：每处可替换的词换成规则里的写法（最多 MAX_EDITS 处），得到候选；
   候选必须至少 MIN_WORDS 个词（单个词的听错写法 come、clip、condo 都是日常词，绝不加），且不是词表里已有的说法。
3. 筛掉会和普通话撞车的：
   - 普通语料（OpenSubtitles 英语字幕 50 万句 + Tatoeba 英语 200 万句，--neg，一行一句或 Tatoeba 的 tsv）里，
     候选命中、而原词表判不成成人话（is_adult 为假）的句子必须是 0 句（NEG_MAX）——不管原说法是什么级别，一律按最严的算；
   - 测试集里的普通台词（入口台词里的普通对话原文、--asr 明细里普通台词的识别结果）命中一次就不加。
   变体级别和原说法一样（见 build.py 的 add_asr_variants）。
用法（语料、明细是下载数据，不在仓库里；用 -I 跑）：
  python3 -I tests/bench/lexicon/gen_asr_variants_en.py --asr 明细1.jsonl[,明细2.jsonl] --neg 字幕.txt[,tatoeba.tsv]
  然后 python3 tests/bench/lexicon/build.py
"""
import collections
import difflib
import itertools
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

D = Path(__file__).resolve().parent
OUT = D / "asr_variants.json"
LANG = "en"
RULE_MIN, RULE_N = 0.10, 6  # 一个词有 ≥10% 被写成同一种样子、且 ≥6 次，才算稳定的写法
MAX_EDITS = 2
MIN_WORDS = 2
NEG_MAX = 0
# 只学这些词的写法：口语缩写（成人说法里常见）+ 成人说法里的核心词
# 人工看过、语料里碰巧没出现但日常一定会说的（去标点后跨句子边界撞上）：不加
REVIEWED_DROP = {
    "come on face": "Come on, face it.",
    "come in me": "Come in. Me? I'm fine.",
}
WATCH = ("wanna gonna gotta cum cums cumming cummed fuck fucking fucked clit panties condom condoms lube slut dick cock pussy "
         "tits boobs blowjob handjob horny suck sucking naked nipples").split()


def tok(t):
    return re.sub(r"[^\w']+", " ", t.lower()).replace("'", " ").split()


def learn_rules(rows):
    """{原文词: [(写法, 比例, 次数)]}"""
    seen, subs = collections.Counter(), collections.defaultdict(collections.Counter)
    for r in rows:
        a, b = tok(r.get("text", "")), tok(r.get("hyp", ""))
        if not a or not b:
            continue
        sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
        for op, i1, i2, j1, j2 in sm.get_opcodes():
            for w in a[i1:i2]:
                if w not in WATCH:
                    continue
                seen[w] += 1
                if op == "replace" and i2 - i1 == 1:
                    subs[w][" ".join(b[j1:j2])] += 1
    rules = {}
    for w, c in subs.items():
        for y, n in c.most_common():
            p = n / seen[w]
            if p < RULE_MIN or n < RULE_N:
                continue
            if not y or w.startswith(y) or len(y.replace(" ", "")) < 3:
                continue  # 截断、丢字：没听清，不是稳定写法
            rules.setdefault(w, []).append((y, round(p, 4), n))
    return rules, seen


def neg_sentences(paths):
    for p in paths:
        with open(p, encoding="utf-8", errors="replace") as f:
            for line in f:
                line = line.rstrip("\n")
                if p.endswith(".tsv"):
                    parts = line.split("\t", 2)
                    if len(parts) < 3:
                        continue
                    line = parts[2]
                if line.strip():
                    yield line


def main(argv):
    opt = lambda k, d=None: argv[argv.index(k) + 1] if k in argv else d  # noqa: E731
    asr_paths = [p for p in (opt("--asr") or "").split(",") if p]
    neg_paths = [p for p in (opt("--neg") or "").split(",") if p]
    if not asr_paths or not neg_paths:
        sys.exit(__doc__)
    old = json.loads(OUT.read_text(encoding="utf-8")) if OUT.exists() else {}
    # 基准词表：现做一份不带识别听错变体的（不然变体会再生变体）
    tmp0 = tempfile.NamedTemporaryFile(suffix=".json", delete=False)
    tmp0.close()
    subprocess.run([sys.executable, "-I", str(D / "build.py")], check=True, capture_output=True,
                   env=dict(os.environ, LEX_NO_ASR_VARIANTS="1", LEX_OUT=tmp0.name))
    os.environ["LEX_PATH"] = tmp0.name
    sys.path[:0] = [str(D.parent), str(D.parents[1] / "adult_dialogue")]
    import adult_lexicon as L  # noqa: E402
    import dialogue_entry as de  # noqa: E402

    rows = [json.loads(l) for p in asr_paths for l in open(p, encoding="utf-8") if l.strip()]
    rules, seen = learn_rules(rows)
    print("学到的写法：" + "；".join(f"{w}→{y} {p:.0%}（{n}/{seen[w]}）" for w, ys in rules.items() for y, p, n in ys))

    # 候选：每个说法（按词）把可替换的词换掉
    have = {f for f, *_ in L._INDEX[LANG]}
    level, disp = {}, {}
    for f, c, lv, dp in L._INDEX[LANG]:
        level.setdefault(f, lv)
        disp.setdefault(f, dp)  # 词表里的原写法（带撇号，build.py 按它找原说法）
    cands = collections.defaultdict(set)  # 变体 -> {原说法}
    for f in have:
        ws = f.split()
        slots = [i for i, w in enumerate(ws) if w in rules]
        for k in range(1, min(MAX_EDITS, len(slots)) + 1):
            for pick in itertools.combinations(slots, k):
                for ys in itertools.product(*[[y for y, *_ in rules[ws[i]]] for i in pick]):
                    nw = list(ws)
                    for i, y in zip(pick, ys):
                        nw[i] = y
                    v = " ".join(nw)
                    if len(v.split()) >= MIN_WORDS and v not in have:
                        cands[v].add(f)
    print(f"候选 {len(cands)} 个")

    drop, examples = collections.Counter(), collections.defaultdict(list)
    bad = set()
    # 测试集里的普通台词：原文 + 识别结果
    scripts = {r["id"]: r for r in de.load(LANG)}
    pend = D.parents[2] / "tests" / "speech_e2e" / "scripts_pending" / f"{LANG}.jsonl"
    if pend.exists():
        scripts.update({r["id"]: r for r in (json.loads(l) for l in pend.read_text(encoding="utf-8").splitlines() if l.strip())})
    normal = [r["text"] for r in scripts.values() if de.kind(r) == "normal"]
    normal += [r["hyp"] for r in rows if r.get("hyp") and (scripts.get(r["id"].split("@")[0]) is None
                                                       or de.kind(scripts[r["id"].split("@")[0]]) == "normal")]
    pat = re.compile(r"(?<![\w])(" + "|".join(re.escape(v) for v in sorted(cands, key=len, reverse=True)) + r")(?![\w])")

    def hits(sent):
        t = L._prep(sent, LANG)
        return {v for v in cands if f" {v} " in t} if pat.search(t) else set()

    for s in normal:
        for v in hits(s):
            if v not in bad:
                bad.add(v)
                drop["测试集普通台词命中"] += 1
                examples["测试集普通台词命中"].append(f"{v} ← {s}")
    neg_hits = collections.Counter()
    nneg = 0
    for s in neg_sentences(neg_paths):
        nneg += 1
        low = " " + " ".join(re.sub(r"[^\w]+", " ", s.lower()).split()) + " "
        if not pat.search(low):
            continue
        hs = hits(s)
        if hs and not L.is_adult(s, LANG):
            for v in hs:
                neg_hits[v] += 1
                if len(examples[f"普通语料命中:{v}"]) < 2:
                    examples[f"普通语料命中:{v}"].append(s[:120])
    for v, n in neg_hits.items():
        if n > NEG_MAX and v not in bad:
            bad.add(v)
            drop["普通语料命中"] += 1
    for v, why in REVIEWED_DROP.items():
        if v in cands and v not in bad:
            bad.add(v)
            drop["人工看过会撞车"] += 1
            examples["人工看过会撞车"].append(f"{v} ← {why}")
    keep = {v: fs for v, fs in cands.items() if v not in bad}
    entries = collections.defaultdict(list)
    for v, fs in sorted(keep.items()):
        of = sorted(fs, key=len)[0]
        entries[of].append(v)
    out = old
    out[LANG] = {
        "source": "英语识别听错变体（gen_asr_variants_en.py，D-013 第 3 项）",
        "params": dict(RULE_MIN=RULE_MIN, RULE_N=RULE_N, MAX_EDITS=MAX_EDITS, MIN_WORDS=MIN_WORDS, NEG_MAX=NEG_MAX,
                       neg_sentences=nneg, asr_rows=len(rows)),
        "rules": {f"{w}>{y}": p for w, ys in rules.items() for y, p, n in ys},
        "dropped": {"n": dict(drop), "neg_hits": dict(sorted(neg_hits.items(), key=lambda kv: -kv[1])),
                    "e": {k: v[:3] for k, v in examples.items() if not k.startswith("普通语料命中:") or k[7:] in neg_hits}},
        "entries": [{"of": disp[f], "lv": level[f], "v": sorted(vs)} for f, vs in sorted(entries.items())],
    }
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    os.unlink(tmp0.name)
    print(f"en：候选 {len(cands)}，加 {len(keep)} 个变体（{len(entries)} 个原说法）；普通语料 {nneg} 句；筛掉 {dict(drop)}")
    for v in sorted(keep):
        print("  +", v, "←", sorted(cands[v])[0])


if __name__ == "__main__":
    main(sys.argv[1:])
