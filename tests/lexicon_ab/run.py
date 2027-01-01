"""带词表 / 不带词表的整句译文对比（D-009W，用户 12-25“词表不能影响这个要求”“反复检查，多智能体检查，交叉验证”“不影响的词才加进来”）。

拿仓库里的普通句子（tests 下各测试集的原文和参考译文，约 13 万句，七种语言），挑出词表会动到的句子，按 App 的走法翻两遍：
一遍照常用词表，一遍完全不用；译文不一样的交给几个评审各自独立判断整句意思（judge 子命令出盲评题）。
引擎：
  vnx      快速档小模型 VoxNexus：新词、专名换进原文（NewWords.mixPh → ProperNames / ProperNamesAsia）
  hy       混元 1.8B，普通对话：成人话题词 + 场景术语 + 新词 作术语
  hy_int   混元 1.8B，亲密模式开着（普通句子也会走到）：只取亲密模式比平时多出来的那部分术语
  mil      老挝语专用 MiLMMT（中↔老挝）
  hy_gate  混元 1.8B，亲密模式开着：D-010W 给 139 条成人译法加语境（intimate_gate_judged）前后比；句子含成人台词，
           raw = 加语境前（照给成人译法）、list = 加语境后（本句和前几句没有别的成人说法就不给）
known 子命令：逐个专名放进两句普通话里、不用词表翻一遍，小模型本来就译对的记下来（专名词表各方向的 known）。
用法：
  python3 run.py ab 引擎 推理程序 模型.gguf 输出.jsonl --half a|b [--shard 1/4] [--dirs zh-en,en-zh] [--cap 每方向最多几句] [--extra 字幕目录]
  python3 run.py known 推理程序 模型.gguf 输出.jsonl [--shard 1/8]
"""
import collections
import glob
import hashlib
import json
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
for p in ("tests/adult_dialogue", "tests/bench"):
    sys.path.insert(0, str(ROOT / p))
import adult_lexicon  # noqa: E402
import eval as E  # noqa: E402
import new_words as N  # noqa: E402
import prompts  # noqa: E402
import proper_names as PN  # noqa: E402
import proper_names_asia as PA  # noqa: E402
import scene_terms  # noqa: E402

LANGS = ("zh", "en", "ja", "ko", "vi", "th", "lo")
VNX_DIRS = ["zh-en", "en-zh", "zh-ja", "ja-zh", "zh-ko", "ko-zh", "zh-vi", "vi-zh", "zh-th", "th-zh"]
SKIP = ("new_words", "history", "results", "adult", "heldout", "safety", "spill", "lexicon_ab")
KNOWN_TPL = {"en-zh": ["Have you ever heard of {}?", "They told me a lot about {} yesterday."],
             "zh-en": ["你听说过{}吗？", "他们昨天跟我说了很多关于{}的事。"]}


def corpus(extra=None):
    """仓库测试集里的普通句子：{语言: [句子]}（成人的、新词例句不要）"""
    out = collections.defaultdict(set)

    def add(lang, s):
        if lang in LANGS and isinstance(s, str) and 2 < len(s) < 250:
            out[lang].add(" ".join(s.split()))
    for p in glob.glob(str(ROOT / "tests/**/*.jsonl"), recursive=True):
        rel = p[len(str(ROOT)):]
        if any(k in rel for k in SKIP):
            continue
        for line in open(p, encoding="utf-8"):
            try:
                c = json.loads(line)
            except ValueError:
                continue
            if not isinstance(c, dict) or c.get("adult") or "adult" in (c.get("kind"), c.get("cat")):
                continue
            add(c.get("src_lang"), c.get("src"))
            if any(k in rel for k in ("/subs/", "/gen/", "/names/")):
                d = Path(p).name.split(".")[0]
                if len(d) == 5 and d[2] == "-":
                    add(d[:2], c.get("src"))
                    add(d[3:], c.get("ref"))
            for k in LANGS:
                add(k, c.get(k))
            add(c.get("lang"), c.get("text"))
    if extra:   # 云端另外下载的影视字幕（一行一句的 <语言>.txt，不进仓库）：越泰老日韩仓库句子少，补大句库；成人台词去掉
        for lang in LANGS:
            p = Path(extra) / f"{lang}.txt"
            if p.exists():
                for x in p.read_text(encoding="utf-8", errors="ignore").splitlines():
                    x = x.strip(" -\t\"“”♪#")
                    if (8 if lang in ("zh", "ja", "ko") else 15) <= len(x) and not adult_lexicon.is_adult(x, lang):
                        add(lang, x)
    return {k: sorted(v) for k, v in out.items()}


def half(s):
    return "ab"[hashlib.md5(s.encode()).digest()[0] & 1]


def terms(x, s, t, adult):
    return scene_terms.merge(adult_lexicon.glossary(x, s, t, adult=adult), x, s, t, 8 if adult else 6, intimate=adult)


def old_gate_terms(x, s, t):
    """加语境前的样子：intimate_gate 去掉 D-010W 新加的 intimate_gate_judged"""
    ev = json.load(open(ROOT / "tests/bench/lexicon/everyday.json", encoding="utf-8"))
    keep = {l: {adult_lexicon._norm_form(w, l) for w in ws} for l, ws in ev.get("intimate_gate", {}).items()}
    g = adult_lexicon._GATE
    adult_lexicon._GATE = {l: v & keep.get(l, set()) for l, v in g.items()}
    try:
        return terms(x, s, t, True)
    finally:
        adult_lexicon._GATE = g


def adult_corpus():
    """成人台词（亲密模式复评用）：tests 下标了 adult 的句子"""
    out = collections.defaultdict(set)
    for p in glob.glob(str(ROOT / "tests/**/*.jsonl"), recursive=True):
        rel = p[len(str(ROOT)):]
        if any(k in rel for k in ("new_words", "history", "results", "lexicon_ab")):
            continue
        for line in open(p, encoding="utf-8"):
            try:
                c = json.loads(line)
            except ValueError:
                continue
            if isinstance(c, dict) and (c.get("adult") or "adult" in (c.get("kind"), c.get("cat")) or "adult" in rel):
                x = c.get("src")
                if c.get("src_lang") in LANGS and isinstance(x, str) and 2 < len(x) < 250:
                    out[c["src_lang"]].add(" ".join(x.split()))
    return out


def touched(engine, x, s, t):
    """词表在这句里动了什么：[(原文写法, 换成)]；空 = 没动"""
    if engine == "hy":
        return terms(x, s, t, False)
    if engine == "hy_int":
        base = terms(x, s, t, False)
        return [a for a in terms(x, s, t, True) if a not in base]
    if engine == "hy_gate":
        new = terms(x, s, t, True)
        return [a for a in old_gate_terms(x, s, t) if a not in new]
    out = [(x[a:b], e["tr"][t]) for a, b, e in N.shared().hits(x, s) if e["tr"].get(t)]
    if "en" in (s, t):
        hs = PN.shared().hits_zh(x) if s == "zh" else PN.shared().hits_en(x)
        hs = [h for h in hs if not PN.shared().skip(x, h, s)]
        out += [(x[a:b], z) for a, b, z, *_ in hs]
    else:
        pa = PA.shared()
        out += [(x[a:b], pa.entries[j][t][0]) for a, b, j in pa.hits(x, s) if pa.entries[j].get(t) and (engine == "mil" or j not in pa.known.get(f"{s}-{t}", ()))]
    return out


def vnx(cli, gguf, th, lines, s, t):
    if not lines:
        return []
    f = Path(f"ab-in-{s}{t}.txt")
    f.write_text("\n".join(x.replace("\n", " ") for x in lines) + "\n", encoding="utf-8")
    p = subprocess.run([cli, "-m", gguf, "-s", s, "-t", t, "-f", str(f), "--output-nul", "-th", th, "-tb", th], capture_output=True, text=True, errors="replace")
    o = p.stdout.split("\0")[:len(lines)]
    assert len(o) == len(lines), (s, t, len(o), len(lines), p.stderr[-2000:])
    return [y.strip() for y in o]


def vnx_list(run, xs, s, t):
    """和 App vnxTranslate 一样：新词 → 专名 → 小模型 → 换回；占位符丢了退回直接换译法"""
    nw = N.shared()
    en = "en" in (s, t)

    def once(words, ins):
        q = []
        for w, i in zip(words, ins):
            q.append(PN.shared().mix(w, s, t, len(i)) if en else PA.shared().mix_ph(w, s, t, len(i)))
        o = []
        for y, i, (_, n) in zip(run([a for a, _ in q]), ins, q):
            y = PA.fix_output(y, (i if en else i + n), t) if (i or not en and n) else y
            o.append(PN.fix_output(y, n, s, t) if en and y is not None else y)
        return o
    m = [nw.mix_ph(x, s, t) for x in xs]
    out = once([a for a, _ in m], [b for _, b in m])
    redo = [k for k, y in enumerate(out) if y is None]
    if redo:
        words = [nw.mix(xs[k], s, t) for k in redo]
        again = once(words, [[] for _ in redo])
        bad = [k for k, y in enumerate(again) if y is None]
        if bad:
            for k, y in zip(bad, run([words[k] if en else PA.shared().mix(words[k], s, t)[0] for k in bad])):
                again[k] = y
        for k, y in zip(redo, again):
            out[k] = y
    return [prompts.vnx_plain(N.fix_copied(y, x, s, t), s, t, False) for x, y in zip(xs, out)], set(redo)


def llm(cli, gguf, th, prs):
    p = subprocess.run([cli, gguf, th], input="\n".join(x.replace("\n", "\\n") for x in prs) + "\n", capture_output=True, text=True, errors="replace")
    raw = [json.loads(l) for l in p.stdout.splitlines() if l.startswith('{"out"')]
    assert len(raw) == len(prs), (len(raw), len(prs), p.stderr[-2000:])
    return [E.clean(r["out"]) for r in raw]


def opt(argv, k, d=None):
    return argv[argv.index(k) + 1] if k in argv else d


def ab(argv):
    engine, cli, gguf, outp = argv[:4]
    th = opt(argv, "--threads", "4")
    i, n = map(int, opt(argv, "--shard", "1/1").split("/"))
    cap = int(opt(argv, "--cap", "1000000"))
    h = opt(argv, "--half", "a")
    dirs = opt(argv, "--dirs")
    dirs = dirs.split(",") if dirs else ["zh-lo", "lo-zh"] if engine == "mil" else VNX_DIRS + (["zh-lo", "lo-zh"] if engine.startswith("hy") else [])
    C = corpus(opt(argv, "--extra"))
    if engine == "hy_gate":   # 普通句 + 成人台词都要：前者看误触发少了没有，后者看成人句有没有丢掉该给的译法
        for l, xs in adult_corpus().items():
            C[l] = set(C.get(l, ())) | xs
    with open(outp, "w", encoding="utf-8") as f:
        for d in dirs:
            s, t = d.split("-")
            xs, seen = [], 0
            pool = sorted((hashlib.md5(x.encode()).hexdigest(), x) for x in C.get(s, []) if engine == "hy_gate" or half(x) == h)
            for key, x in pool:   # 按散列顺序抽，够数就停（查词表比翻译还慢）
                seen += 1
                hs = touched(engine, x, s, t)
                if hs:
                    xs.append((key, x, hs))
                    if len(xs) >= cap:
                        break
            total = len(xs)
            xs = [x for k, x in enumerate(xs) if k % n == i - 1]
            src = [x for _, x, _ in xs]
            lost = set()
            if engine == "vnx":
                raw = vnx(cli, gguf, th, src, s, t)
                lst, lost = vnx_list(lambda q: vnx(cli, gguf, th, q, s, t), src, s, t)
            elif engine == "mil":
                lst = llm(cli, gguf, th, [prompts.milmmt_prompt(x, s, t) for x in src])
                prompts.MIX_FOR_MIL = prompts.NAMES_ASIA_MIL = False
                raw = llm(cli, gguf, th, [prompts.milmmt_prompt(x, s, t) for x in src])
                prompts.MIX_FOR_MIL = prompts.NAMES_ASIA_MIL = True
            else:
                num = prompts.spoken_numbers.normalize
                adult = engine in ("hy_int", "hy_gate")
                lst = llm(cli, gguf, th, [prompts.terms_prefix(terms(x, s, t, adult)) + prompts.base(num(x, s), s, t) for x in src])
                if engine == "hy_gate":
                    raw = llm(cli, gguf, th, [prompts.terms_prefix(old_gate_terms(x, s, t)) + prompts.base(num(x, s), s, t) for x in src])
                else:
                    raw = llm(cli, gguf, th, [(prompts.terms_prefix(terms(x, s, t, False)) if adult else "") + prompts.base(num(x, s), s, t) for x in src])
            for k, ((_, x, hs), a, b) in enumerate(zip(xs, raw, lst)):
                f.write(json.dumps({"e": engine, "d": d, "src": x, "hits": hs, "raw": a, "list": b, "lost": k in lost, "total": total, "corpus": seen}, ensure_ascii=False) + "\n")
            print(d, "词表动到", total, "句 / 看过", seen, flush=True)


TAIL = {"zh": "市省州县区镇村岛", "ja": "市県区省州町村島", "ko": "시도구군성주"}


def bare(x, lang):
    """去掉行政区后缀（蘇州市→蘇州、ブロンクス区→ブロンクス）：小模型译对了名字、只差一个“市”字的也算本来就会"""
    if lang in TAIL and len(x) >= 3 and x[-1] in TAIL[lang]:
        return x[:-1]
    if lang == "vi":
        for w in ("thành phố ", "tỉnh ", "thị xã ", "huyện ", "quận ", "tp. "):
            if x.lower().startswith(w):
                return x[len(w):]
    if lang == "th":
        for w in ("จังหวัด", "เมือง", "นคร"):
            if x.startswith(w) and len(x) > len(w) + 2:
                return x[len(w):]
    return x


def known_ok(good, out, tgt):
    """good = 目标语言可以接受的写法"""
    if tgt == "en":
        o = f" {PN.en_key(out)} "
        return any(PN.en_key(x) and f" {PN.en_key(x)} " in o for x in good)
    sq = lambda x: "".join(c for c in x.lower() if c not in "·・ ")
    return any(sq(bare(x, tgt)) in sq(out) for x in good if x)


KNOWN_TPL.update({"zh-" + t: KNOWN_TPL["zh-en"] for t in ("ja", "ko", "vi", "th")})
KNOWN_TPL.update({"ja-zh": ["{}のことを聞いたことがありますか？", "昨日、みんなで{}について話しました。"],
                  "ko-zh": ["{} 들어본 적 있어요?", "어제 다 같이 {} 이야기를 했어요."],
                  "vi-zh": ["Bạn đã nghe nói về {} chưa?", "Hôm qua họ kể cho tôi rất nhiều về {}."],
                  "th-zh": ["คุณเคยได้ยินเรื่อง {} ไหม", "เมื่อวานพวกเขาเล่าเรื่อง {} ให้ฉันฟังเยอะมาก"]})


# N1（12-27）：只用“听说过 X 吗 / 昨天聊了 X”两句判“本来就会”太宽——rw12 出行句“明天去天坛”小模型译成 Tian Tan，
# 而天坛在“本来就会”名单里、不换。第三句用出行说法复查名单里的名字（recheck），没译对的移出名单（改回按词表换）。
RECHECK_TPL = {"zh-en": "我们明天去{}玩吧。", "en-zh": "We're going to {} tomorrow, want to come?",
               "ja-zh": "明日{}に行きませんか？", "ko-zh": "내일 {}에 같이 갈래요?",
               "vi-zh": "Ngày mai mình đi {} chơi nhé?", "th-zh": "พรุ่งนี้ไป {} กันไหม"}
RECHECK_TPL.update({"zh-" + t: RECHECK_TPL["zh-en"] for t in ("ja", "ko", "vi", "th")})


def _ents(d):
    s, t = d.split("-")
    if "en" in (s, t):
        en = json.loads(PN.ASSET.read_text(encoding="utf-8"))["entries"]
        return [({"zh": e[0], "en": e[1]}, e[2] if s == "zh" else e[3], [e[1]] + [y.lstrip("^") for y in e[3]] if t == "en" else [e[0]] + e[2]) for e in en]
    asia = json.loads(PA.ASSET.read_text(encoding="utf-8"))["entries"]
    return [({s: e[s][0], t: e[t][0]}, e[s][1], [e[t][0]] + [y.lstrip("^") for y in e[t][1]]) if s in e and t in e else ({}, [], []) for e in asia]


def recheck(argv):
    """名单里（lexicon_known.json）的名字放进第三句（RECHECK_TPL）再翻一遍；逐条结果 q=2，merge 时没译对的移出名单"""
    cli, gguf, outp = argv[:3]
    th = opt(argv, "--threads", "4")
    i, n = map(int, opt(argv, "--shard", "1/1").split("/"))
    kn = {d: set(v) for d, v in json.loads((ROOT / "tests/bench/lexicon_known.json").read_text(encoding="utf-8")).items()}
    with open(outp, "w", encoding="utf-8") as f:
        for d, tm in RECHECK_TPL.items():
            s, t = d.split("-")
            ents = _ents(d)
            seen, idx = set(), []
            for k, e in enumerate(ents):
                w = e[1][0].lstrip("^") if e[1] else None
                if w and w in kn.get(d, ()) and w not in seen:
                    seen.add(w)
                    idx.append(k)
            idx = [k for j, k in enumerate(idx) if j % n == i - 1]
            src = [tm.format(ents[k][1][0].lstrip("^")) for k in idx]
            ok_n = 0
            for k, x, y in zip(idx, src, vnx(cli, gguf, th, src, s, t)):
                ok = known_ok(ents[k][2], y, t)
                ok_n += ok
                f.write(json.dumps({"d": d, "k": k, **ents[k][0], "q": 2, "ok": ok, "src": x, "out": y}, ensure_ascii=False) + "\n")
            print(d, tm, len(src), "对", ok_n, flush=True)


def known(argv):
    cli, gguf, outp = argv[:3]
    th = opt(argv, "--threads", "4")
    i, n = map(int, opt(argv, "--shard", "1/1").split("/"))
    en = json.loads(PN.ASSET.read_text(encoding="utf-8"))["entries"]
    asia = json.loads(PA.ASSET.read_text(encoding="utf-8"))["entries"]
    with open(outp, "w", encoding="utf-8") as f:
        for d, tpl in KNOWN_TPL.items():
            s, t = d.split("-")
            if "en" in (s, t):
                ents = [({"zh": e[0], "en": e[1]}, e[2] if s == "zh" else e[3], [e[1]] + [y.lstrip("^") for y in e[3]] if t == "en" else [e[0]] + e[2]) for e in en]
            else:
                ents = [({s: e[s][0], t: e[t][0]}, e[s][1], [e[t][0]] + [y.lstrip("^") for y in e[t][1]]) if s in e and t in e else ({}, [], []) for e in asia]
            idx = [k for k in range(len(ents)) if k % n == i - 1 and ents[k][1]]
            for q, tm in enumerate(tpl):   # 第一句就没译对的不用再试第二句
                src = [tm.format(ents[k][1][0].lstrip("^")) for k in idx]
                keep = []
                for k, x, y in zip(idx, src, vnx(cli, gguf, th, src, s, t)):
                    ok = known_ok(ents[k][2], y, t)
                    f.write(json.dumps({"d": d, "k": k, **ents[k][0], "q": q, "ok": ok, "src": x, "out": y}, ensure_ascii=False) + "\n")
                    if ok:
                        keep.append(k)
                idx = keep
                print(d, tm, len(src), "对", len(keep), flush=True)


def merge(argv):
    """known 的逐条结果 → tests/bench/lexicon_known.json（两句都译对的才算本来就会）；键 = 原文一侧的第一个写法。只更新这次量过的名字"""
    p = ROOT / "tests/bench/lexicon_known.json"
    old = {d: set(v) for d, v in json.loads(p.read_text(encoding="utf-8")).items()} if p.exists() else {}
    res = collections.defaultdict(dict)
    for f in argv:
        for line in open(f, encoding="utf-8"):
            r = json.loads(line)
            a, b = (KNOWN_TPL[r["d"]] + [RECHECK_TPL[r["d"]]])[r["q"]].split("{}")
            res[(r["d"], r["src"][len(a):len(r["src"]) - len(b)])][r["q"]] = r["ok"]
    for (d, w), q in res.items():
        if False in q.values():          # 哪一句没译对都不算本来就会（含 recheck 的第三句）
            old.setdefault(d, set()).discard(w)
        elif q.get(0) and q.get(1):
            old.setdefault(d, set()).add(w)
        # 只量了第三句、译对了：名单不变
    p.write_text(json.dumps({d: sorted(v) for d, v in sorted(old.items())}, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
    for d in sorted(old):
        n = sum(1 for x in res if x[0] == d)
        print(d, "量过", n, "本来就会", len(old[d]))


if __name__ == "__main__":
    {"ab": ab, "known": known, "recheck": recheck, "merge": merge}[sys.argv[1]](sys.argv[2:])
