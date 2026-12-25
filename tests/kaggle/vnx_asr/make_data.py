"""D-011E（英语线慢项，等显卡）：VoxNexus-MT 0.6B「识别错了也能翻对」容错微调的训练语料。

为什么做：快速档英↔中翻译吃的是识别结果。吵的时候识别会错一两个词（Lick→Lift、Three-pack→Three path、整句被拆成两句），
小模型照字面直译，意思就偏了。业界做法（见 roadmap D-011E 资料与取舍）：训练时把一部分原文换成“像识别结果的写法”，
译文仍用正确译文，让模型学会“看着有错的原文也翻出原意”；同时保留干净原文，不让干净句退步。

三种带错原文（译文都是原来的正确译文）：
  1. 真识别结果（asr-real）：英语训练台词（tests/speech_e2e/scripts_train，合成语音，不是评测集）在安静/外放/嘈杂/近讲/闷声/房间混响
     6 种条件下的 VoxNexus 识别结果（release speech-e2e 的 bench-d014-trn-detail.tar.gz → score-en/detail-mt.jsonl），
     和 tests/kaggle/vnx 已有的老师译文按原文对上。
  2. 英语仿识别错（asr-syn-en）：从上面真识别结果逐词对齐，统计“哪个词常被听成什么、常被吞掉”，按真实的错词率分布加到普通英语原文上。
  3. 中文仿识别错（asr-syn-zh）：普通话识别的错大多是同音字（阴蒂→阴地），按拼音换成同音字、偶尔丢一个字。

两个版本（--variant）：
  base   给“原版 VoxNexus（普通句用）”做容错：不放亲密/约会台词（防普通句被带偏成成人说法，D-022 的 daddy 教训），
         真识别结果也只拿来统计错法、不直接进语料（那批台词是成人向）。
  adult  给“成人口语微调版”做容错：tests/kaggle/vnx 全部语料 + 三种带错原文。
其他方向（vi-zh、zh-th）原样保留做回放，防遗忘。验证集同样做带错版（cat 以 asr- 开头），训练脚本单列“识别错”一栏。

12-25 用户“翻译要地道，自然，流畅，符合语境。每个词都只是生硬对应并不是准确”：抽查发现英↔中 5000 句字幕回放很多漏译、错译，
  1.8B 老师翻的亲密台词大量直译（stroke me→中风了）。这两类整批不用，换成 tests/kaggle/vnx/natural.jsonl（逐句重写的口语译文 + 俗语客套话，
  中英两个方向都用）。越→中、中→泰的字幕译文同样不用，只留原文、译文写空、cat=self：训练脚本开头用起点模型自己翻一遍当标签（只保住原样，不教坏）。

12-25 D-018E：App 快速档翻短句会带上前两句（D-002N）：前两句原文和本句用 ◆ 连成一段，前两句译文直接当译文开头。base 版加：
  - cat=ctx：tests/kaggle/vnx/context_dialogues.txt 新写的英中日韩对话，带前两句，译文只算本句；留 5 段做验证（cat=ctx-val）。
  - xctx=true：从已有句子里抽一部分，训练脚本随机配两句不相干的前文，译文不变（现在前文不相干时会被带偏约 6 点）。
  - 原版小模型在 App 里管 12 个方向，微调只喂英/越/泰会把别的方向练坏：中→泰/越/日/韩/阿各抽一批写空译文 cat=self，
    bt=true 的再由训练脚本反过来当“外语→中文”的料（中文一侧是人写的自然话）。
  - bare=…：越→中一半原文去标点、全小写，译文照样带标点（训练脚本填好标签后再改原文）；验证集另配一份（cat=bare-val）。
  重做语料前要把 PR 173 的 tests/natural/context_cases.jsonl 放在原位，考题才会被排除（合并后自然就在）。

用法：python3 tests/kaggle/vnx_asr/make_data.py <detail-mt.jsonl> [--variant base|adult|both]
输出：tests/kaggle/vnx_asr/<variant>/{train,val}.jsonl.gz
"""
import argparse
import collections
import difflib
import gzip
import json
import random
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
VNX = HERE.parent / "vnx"
ROOT = HERE.parents[2]

NOISE_DIRS = {("en", "zh"), ("zh", "en")}
ADULT_CATS = {"intimate", "date"}
NOISY_CONDS = {"phone", "noisy", "close", "muffled", "room", "clean"}   # 安静条件的错也是真错，一起用
SYN_FRAC = 0.35          # 普通原文里多少比例额外生成一条带错版
ZH_RATES = (0.03, 0.05, 0.08, 0.12)  # 中文每句换字比例（偏小居多：普通话识别安静时字错约 10%，吵时更高）
MAX_REAL_WER = 0.4       # 错得太多的识别结果（Grab my hips and pull me in → Grandma has met）不进语料：那是让模型瞎编，不是容错
REAL_VAL_PCT = 12        # 真识别结果按原文哈希留 12% 做验证（这些句子的干净版也一起移出训练集，防止背答案）


SELF_N = 600             # 中→外 每个方向多少句只保原样（其中一半反过来当外→中的料）
SELF_VI_ZH = 600
VI_N = 1000              # 中→越多抽些，全部反过来当越→中的料
VI_BARE = 0.5            # 越→中多少比例的原文写成没标点、全小写（App 的越南语识别结果就是这样；同一批题去掉标点后意思对 65%→44%）
XCTX_FRAC = 0.2          # 多少比例的句子另配一份不相干的前文
CTX_VAL_DLG = 5


def dialogues():
    """context_dialogues.txt → [[{en,zh,ja,ko}, …], …]"""
    out = [[]]
    for l in (VNX / "context_dialogues.txt").read_text(encoding="utf-8").splitlines():
        l = l.strip()
        if l.startswith("#"):
            continue
        if not l:
            out.append([])
            continue
        c = [x.strip() for x in l.split(" | ")]
        assert len(c) == 4, l
        out[-1].append(dict(zip(("en", "zh", "ja", "ko"), c)))
    return [d for d in out if d]


def context_rows(ev, rng):
    ds = dialogues()
    rng.shuffle(ds)
    out = {"train": [], "val": []}
    for k, d in enumerate(ds):
        sp = "val" if k < CTX_VAL_DLG else "train"
        for x in ("en", "ja", "ko"):
            for s, t in ((x, "zh"), ("zh", x)):
                for i, r in enumerate(d):
                    row = dict(src=r[s], tgt=r[t], s=s, t=t, cat="normal", dlg=f"ctx-{k:02d}", from_="context", split=sp)
                    if i:
                        row.update(cat="ctx" if sp == "train" else "ctx-val", ctx=[[p[s], p[t]] for p in d[max(0, i - 2):i]])
                    if not any(norm(q) in ev for q in [r[s], r[t]] + [q for p in row.get("ctx", []) for q in p]):
                        out[sp].append(row)
    return out


def norm(t):
    return re.sub(r"[\W_]+", "", t.lower())


def load(p):
    with gzip.open(p, "rt", encoding="utf-8") as f:
        return [json.loads(l) for l in f if l.strip()]


def eval_sources():
    """评测要用的原文，和 vnx/make_data.py 同一套（盲测、安全类、成人开发集、大规模翻译盲测）"""
    out = set()
    d = ROOT / "tests" / "adult_dialogue"
    files = list(d.glob("cases_*.jsonl"))
    for sub in ("heldout", "heldout2", "heldout3", "safety", "normal3"):
        files += list((d / sub).glob("*.jsonl"))
    files += list((ROOT / "tests" / "mt_big").glob("**/*.jsonl"))
    files += list((ROOT / "tests" / "natural").glob("*.jsonl"))   # 地道自然盲评的对话
    for f in files:
        for l in f.read_text(encoding="utf-8").splitlines():
            if l.strip():
                try:
                    out.add(norm(json.loads(l)["src"]))
                except (KeyError, ValueError):
                    pass
    return out


# ---------------- 英语：从真识别结果学错法
TOK = re.compile(r"[A-Za-z0-9']+|[^\sA-Za-z0-9']")


def words(t):
    return re.findall(r"[A-Za-z0-9']+", t)


def wer(ref, hyp):
    a, b = [w.lower() for w in words(ref)], [w.lower() for w in words(hyp)]
    if not a:
        return 1.0
    sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
    err = sum(max(i2 - i1, j2 - j1) for op, i1, i2, j1, j2 in sm.get_opcodes() if op != "equal")
    return err / len(a)


class EnNoise:
    def __init__(self, pairs):
        self.sub = collections.defaultdict(collections.Counter)  # 小写词 → 听成的词
        self.seen = collections.Counter()
        self.dele = collections.Counter()
        self.ins = collections.Counter()
        self.wer = []
        self.split = 0      # 识别把一句拆成两句（逗号变句号）的比例
        self.commas = 0
        for ref, hyp in pairs:
            a, b = [w.lower() for w in words(ref)], [w.lower() for w in words(hyp)]
            if not a:
                continue
            err = 0
            for op, i1, i2, j1, j2 in difflib.SequenceMatcher(a=a, b=b, autojunk=False).get_opcodes():
                for w in a[i1:i2]:
                    self.seen[w] += 1
                if op == "replace":
                    err += max(i2 - i1, j2 - j1)
                    if i2 - i1 == j2 - j1:
                        for x, y in zip(a[i1:i2], b[j1:j2]):
                            self.sub[x][y] += 1
                    else:
                        self.sub[" ".join(a[i1:i2])][" ".join(b[j1:j2])] += 1
                elif op == "delete":
                    err += i2 - i1
                    for w in a[i1:i2]:
                        self.dele[w] += 1
                elif op == "insert":
                    err += j2 - j1
                    for w in b[j1:j2]:
                        self.ins[w] += 1
            self.wer.append(err / len(a))
            c = ref.count(",")
            if c:
                self.commas += c
                self.split += max(0, (hyp.count(".") + hyp.count("?") + hyp.count("!")) - (ref.count(".") + ref.count("?") + ref.count("!")))
        tot_seen = sum(self.seen.values()) or 1
        self.p_del = sum(self.dele.values()) / tot_seen
        self.p_split = min(0.8, self.split / max(1, self.commas))
        # 常见词替换表：同一个词至少错过 1 次；全局替换率
        self.p_sub = sum(sum(c.values()) for k, c in self.sub.items() if " " not in k) / tot_seen
        self.ins_words = [w for w, n in self.ins.most_common(200)]

    def stats(self):
        nz = [w for w in self.wer if w > 0]
        return {"rows": len(self.wer), "rows_with_err": len(nz), "mean_wer": round(sum(self.wer) / max(1, len(self.wer)), 4),
                "p_del": round(self.p_del, 4), "p_sub": round(self.p_sub, 4), "p_split": round(self.p_split, 3),
                "sub_types": len(self.sub)}

    def apply(self, text, rng):
        """按真实错词率分布抽一个本句错率，然后逐词删/换；逗号按真实比例变句号（识别把一句拆两句）"""
        target = rng.choice([w for w in self.wer if w > 0] or [0.1])
        target = min(target, 0.25)
        toks = TOK.findall(text)
        out = []
        changed = False
        for t in toks:
            if re.match(r"[A-Za-z0-9']+$", t):
                lw = t.lower()
                r = rng.random()
                if r < target * (self.p_del / max(1e-6, self.p_del + self.p_sub)):
                    changed = True
                    continue
                if r < target:
                    cands = self.sub.get(lw)
                    if cands:
                        y = rng.choices(list(cands), weights=list(cands.values()))[0]
                    else:
                        y = self._sound_alike(lw, rng)
                    if y and y != lw:
                        y = y.capitalize() if t[:1].isupper() else y
                        out.append(y)
                        changed = True
                        continue
                out.append(t)
            elif t == "," and rng.random() < self.p_split:
                out.append(".")
                changed = True
            else:
                out.append(t)
        s = ""
        for i, t in enumerate(out):
            if i and re.match(r"[A-Za-z0-9']", t):
                s += " "
            s += t
        # 句号后首字母大写，和识别结果的写法一致
        s = re.sub(r"([.?!]\s+)([a-z])", lambda m: m.group(1) + m.group(2).upper(), s)
        return s if changed else None

    def _sound_alike(self, w, rng):
        """表里没有的词：拿表里拼写最像的错法（如 lick→lift 学到的“尾辅音换掉”）或改一个尾字母"""
        if len(w) <= 2:
            return None
        if rng.random() < 0.5 and self.sub:
            near = difflib.get_close_matches(w, [k for k in self.sub if " " not in k], n=1, cutoff=0.8)
            if near:
                c = self.sub[near[0]]
                y = rng.choices(list(c), weights=list(c.values()))[0]
                if " " not in y and abs(len(y) - len(w)) <= 2:
                    return y
        # 改尾字母会造出 dird、Perfecd 这种识别器根本不会输出的假词，不做；只丢词尾 s/ed（识别常见）
        for a in ("s", "ed"):
            if w.endswith(a) and len(w) > len(a) + 3:
                return w[: -len(a)]
        return None


# ---------------- 中文：同音字
class ZhNoise:
    def __init__(self, texts):
        from pypinyin import Style, pinyin
        self.py = lambda c: pinyin(c, style=Style.TONE3, heteronym=False)[0][0]
        freq = collections.Counter(c for t in texts for c in t if "\u4e00" <= c <= "\u9fff")
        self.by_tone = collections.defaultdict(collections.Counter)
        self.by_base = collections.defaultdict(collections.Counter)
        self.cp = {}
        for c, n in freq.items():
            p = self.py(c)
            self.cp[c] = p
            self.by_tone[p][c] += n
            self.by_base[re.sub(r"\d", "", p)][c] += n

    def apply(self, text, rng):
        rate = rng.choice(ZH_RATES)
        out, changed = [], False
        for c in text:
            if "\u4e00" <= c <= "\u9fff" and rng.random() < rate:
                if rng.random() < 0.08:          # 偶尔吞掉一个字
                    changed = True
                    continue
                p = self.cp.get(c) or self.py(c)
                pool = self.by_tone[p] if rng.random() < 0.7 else self.by_base[re.sub(r"\d", "", p)]
                cands = [(k, v) for k, v in pool.items() if k != c]
                if cands:
                    out.append(rng.choices([k for k, _ in cands], weights=[v for _, v in cands])[0])
                    changed = True
                    continue
            out.append(c)
        return "".join(out) if changed else None


def build(variant, detail, rng):
    ev = eval_sources()
    base = {sp: load(VNX / f"{sp}.jsonl.gz") for sp in ("train", "val")}
    ev_nat = [json.loads(l) for l in (VNX / "natural.jsonl").read_text(encoding="utf-8").splitlines()]
    clean = []
    for x in base["train"]:
        if str(x.get("from_", "")).startswith("teacher"):
            continue
        if x.get("from_") == "subs-replay":
            if (x["s"], x["t"]) == ("vi", "zh"):
                clean.append(dict(x, tgt="", cat="self", from_="self"))
            continue
        clean.append(x)
    seen = {(norm(x["src"]), x["s"], x["t"]) for x in clean}
    zh_src = []
    for x in ev_nat:
        cat = "intimate" if x["cat"] == "intimate" else "normal"
        for s_, t_ in (("en", "zh"), ("zh", "en")):
            if (norm(x[s_]), s_, t_) in seen or (x["dir"] != "both" and x["dir"] != f"{s_}-{t_}"):
                continue
            seen.add((norm(x[s_]), s_, t_))
            clean.append(dict(src=x[s_], tgt=x[t_], s=s_, t=t_, cat=cat, dlg=x.get("dlg", "natural"), from_="natural", split="train"))
        if cat == "normal":
            zh_src.append(x["zh"])
    zh_src = sorted(set(zh_src))
    if variant == "adult":     # 亲密版只管英→中、越→中、中→泰
        clean += [dict(src=z, tgt="", s="zh", t="th", cat="self", dlg="natural", from_="self", split="train") for z in zh_src]
    else:
        vi = [r for r in clean if r["cat"] == "self" and r["s"] == "vi"]
        drop = {id(r) for r in vi[SELF_VI_ZH:]}
        clean = [r for r in clean if id(r) not in drop]
        for t in ("th", "vi", "ja", "ko", "ar"):
            for n, z in enumerate(rng.sample(zh_src, min(VI_N if t == "vi" else SELF_N, len(zh_src)))):
                clean.append(dict(src=z, tgt="", s="zh", t=t, cat="self", dlg="natural", from_="self", split="train", **({"bt": True} if n % 2 or t == "vi" else {})))
    base["train"] = clean
    en_teacher = {sp: {norm(r["src"]): r for r in base[sp] if r["s"] == "en" and r["t"] == "zh"} for sp in base}

    import hashlib
    real_val = lambda t: int(hashlib.md5(norm(t).encode()).hexdigest(), 16) % 100 < REAL_VAL_PCT
    real = {"train": [], "val": []}
    pairs_for_stats = []
    for r in detail:
        if r.get("lang") not in (None, "en") or r.get("cond") not in NOISY_CONDS or not r.get("hyp"):
            continue
        pairs_for_stats.append((r["text"], r["hyp"]))
        for sp in ("train", "val"):
            t = en_teacher[sp].get(norm(r["text"]))
            if t and r["hyp"].strip() != r["text"].strip() and wer(r["text"], r["hyp"]) <= MAX_REAL_WER:
                real["val" if sp == "val" or real_val(r["text"]) else "train"].append(dict(t, src=r["hyp"].strip(), cat="asr-real", from_=f"asr-{r['cond']}", clean_src=r["text"]))
    en = EnNoise(pairs_for_stats)
    zh = ZhNoise([r["tgt"] for r in base["train"] if r["t"] == "zh"] + [r["src"] for r in base["train"] if r["s"] == "zh"])

    out = {}
    for sp in ("train", "val"):
        rows = [r for r in base[sp] if variant == "adult" or r.get("cat") not in ADULT_CATS]
        held = {norm(r["clean_src"]) for r in real["val"]} if variant == "adult" else set()
        if sp == "train":
            rows = [r for r in rows if not (r["s"] == "en" and norm(r["src"]) in held)]
        extra = []
        if variant == "adult":
            # 同一原文同一译文的真识别结果去重（6 种条件里常有好几种错得一样）
            seen = set()
            for r in real[sp]:
                k = (norm(r["src"]), r["tgt"])
                if k not in seen:
                    seen.add(k)
                    extra.append(r)
        for r in rows:
            if (r["s"], r["t"]) not in NOISE_DIRS or not r["tgt"] or rng.random() >= (SYN_FRAC if sp == "train" else 0.6):
                continue
            if r["s"] == "en":
                s = en.apply(r["src"], rng)
                cat = "asr-syn-en"
            else:
                s = zh.apply(r["src"], rng)
                cat = "asr-syn-zh"
            if s and norm(s) != norm(r["src"]):
                extra.append(dict(r, src=s, cat=cat, from_=r.get("from_", "") + "+" + cat, clean_src=r["src"], orig_cat=r.get("cat")))
        if variant == "base":
            if sp == "train":
                extra += [dict({k: v for k, v in r.items() if k != "bt"}, xctx=True) for r in rows if len(r["src"]) <= 80 and rng.random() < XCTX_FRAC]
            else:              # 验证：同一批普通句配不相干的前文，看会不会被带偏
                pool = context_rows(ev, random.Random(3))["val"]
                pick = [r for r in rows if (r["s"], r["t"]) in NOISE_DIRS and r["tgt"] and len(r["src"]) <= 80]
                for r in rng.sample(pick, min(80, len(pick))):
                    c = rng.choice([p["ctx"] for p in pool if p.get("ctx") and (p["s"], p["t"]) == (r["s"], r["t"])])
                    extra.append(dict(r, cat="xctx-val", ctx=c))
            extra += context_rows(ev, random.Random(3))[sp]
        if variant == "base":
            for r in rows + extra:
                if sp == "train" and (r["s"], r["t"]) in (("vi", "zh"), ("zh", "vi")) and rng.random() < VI_BARE and (r["s"] == "vi" or r.get("bt")):
                    r["bare"] = True
            if sp == "val":
                extra += [dict(r, cat="bare-val", bare=True) for r in rows if r["s"] == "vi"]
        allr = [r for r in rows + extra if norm(r["src"]) not in ev and norm(r.get("clean_src", r["src"])) not in ev]
        rng.shuffle(allr)
        if sp == "val":   # 带前文的日常对话，没有参考译文：训练脚本照翻、存进 val_hyp.json 给盲评用，不算 chrF
            nat = [json.loads(l) for l in (ROOT / "tests/natural/dialogues.jsonl").read_text(encoding="utf-8").splitlines()]
            allr += [dict(src=x["src"], tgt="", s=x["s"], t=x["t"], cat="natural", dlg=x["dlg"], id=x["id"], n=x["n"]) for x in nat]
        out[sp] = allr
    return out, en.stats()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("detail")
    ap.add_argument("--variant", default="both", choices=["base", "adult", "both"])
    ap.add_argument("--seed", type=int, default=11)
    a = ap.parse_args()
    detail = [json.loads(l) for l in open(a.detail, encoding="utf-8") if l.strip()]
    summary = {}
    for v in (["base", "adult"] if a.variant == "both" else [a.variant]):
        rng = random.Random(a.seed)
        data, st = build(v, detail, rng)
        d = HERE / v
        d.mkdir(exist_ok=True)
        summary[v] = {"en_noise_model": st}
        for sp, rows in data.items():
            with gzip.open(d / f"{sp}.jsonl.gz", "wt", encoding="utf-8", compresslevel=9) as f:
                for r in rows:
                    f.write(json.dumps(r, ensure_ascii=False) + "\n")
            c = collections.Counter(f"{r['s']}-{r['t']} {r['cat'] if str(r['cat']).startswith('asr') else r['cat'] + (' 不相干前文' if r.get('xctx') else '') if r['cat'] in ('self', 'ctx', 'ctx-val', 'xctx-val', 'natural') else '普通 不相干前文' if r.get('xctx') else ('成人' if r['cat'] in ADULT_CATS else '普通')}" for r in rows)
            summary[v][sp] = {"rows": len(rows), **dict(sorted(c.items()))}
        ex = [r for r in data["val"] if str(r["cat"]).startswith("asr")][:6]
        summary[v]["examples"] = [[r["clean_src"], r["src"]] for r in ex]
    (HERE / "summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    sys.exit(main())
