#!/usr/bin/env python3
"""打分小模型的“识别听错”训练数据（D-013 第 6 项）。

为什么：打分小模型只在打字的原文上训过。手机上它看到的是识别结果：嘈杂、被窝闷声时前几句常听歪
（“cock in my mouth”→“call my”），热度攒不起来，亲密对话整段进不去；反过来像成人话的普通对话
（牙医“jaw's getting sore”、修车“Pop the hood”）听歪、没标点后分数又偏高，被误判（D-013 第 5 项：
英语整链路纯普通对话误判 0–2/533）。放宽门槛两头都坏（见 roadmap 第四节），要让模型自己对听歪的字更稳。
做法参考语音任务里常见的“识别结果增强”（拿真实识别输出或按识别混淆表造噪声再训，文本分类对 ASR 错误更鲁棒）。

两样东西，都只从整链路测试里 **old 组台词**（D-004 那批老台词，不是封存盲测 held/held2，
也不是 D-011 以后的新台词 dev——新台词的录音 d011-synth3 留着当评测）的识别结果里来：
  1. pairs：识别结果本身当训练句（上文 = 同一段对话前两句的识别结果），标签按台词：亲密（x≥1）= 1，普通 = 0，x=0 的衔接句不要。
  2. conf：识别混淆表——原文和识别结果按词（英越韩）或按字（中日泰老挝）对齐后，原文的 1–2 个词/字被听成什么、几次。
     finetune.py 的 --asr-noise 拿它随机改训练语料（正例、反例都改），模拟听歪。

用法：
  python3 tests/bench/intimacy/asr_aug.py build --out tests/bench/intimacy/corpus/asr <detail-mt.jsonl ...>
（detail-mt.jsonl 来自 release speech-e2e 的 bench-<名字>-detail.tar.gz 或整链路运行的 score-<语言> 产物）

也给 finetune.py 用：load(dir) 读回两样东西，corrupt(text, lang, conf, rng) 按混淆表改一句。
"""
import collections
import difflib
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
SPACE_LANGS = ("en", "vi", "ko", "hi", "ms")
TRAIN_SETS = ("old", "train")  # 老台词 + D-014 训练语料合成的台词；dev/held/held2 的录音留着评测
PUNCT = re.compile(r"[\s\.,!?;:\"“”‘’'…、，。！？；：·\-—~()（）]+")


def toks(text, lang):
    if lang in SPACE_LANGS:
        return [w for w in (PUNCT.sub(" ", text.lower()).split()) if w]
    return [c for c in PUNCT.sub("", text)]


def join(ts, lang):
    return (" " if lang in SPACE_LANGS else "").join(ts)


def mine(pairs, lang, max_n=2):
    """原文 → 识别结果按词/字对齐，收原文 1–max_n 个单位被替换/删掉的情况。返回 {原文片段: Counter(识别片段)}（删掉 = ""）。"""
    conf = collections.defaultdict(collections.Counter)
    for ref, hyp in pairs:
        a, b = toks(ref, lang), toks(hyp, lang)
        if not a or not b:
            continue
        for op, i1, i2, j1, j2 in difflib.SequenceMatcher(a=a, b=b, autojunk=False).get_opcodes():
            if op in ("replace", "delete") and i2 - i1 <= max_n and j2 - j1 <= max_n + 1:
                conf[join(a[i1:i2], lang)][join(b[j1:j2], lang)] += 1
    return conf


def build(out, files):
    sys.path[:0] = [str(HERE)]
    import audio_entry as ae
    de = ae.de
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    rows_by_lang = collections.defaultdict(dict)
    for f in files:
        for l in open(f, encoding="utf-8"):
            r = json.loads(l)
            if r.get("tier") != "standard":
                continue
            k = (r["id"], str(r.get("rate")), r["cond"])
            rows_by_lang[r["lang"]].setdefault(k, r)  # 几次运行里同一句同一条件只留一份
    conf_all, stats = {}, {}
    for lang, rows in sorted(rows_by_lang.items()):
        scripts = ae.load_scripts(lang)
        by = collections.OrderedDict()
        for r in rows.values():
            if ae.row_set(r, scripts) not in TRAIN_SETS:
                continue
            by.setdefault((r.get("dlg") or r["id"], str(r.get("rate")), r["cond"]), []).append(r)
        items, seen, refpairs = [], set(), []
        for key, lst in by.items():
            lst.sort(key=lambda r: r["id"])
            hist = []
            for r in lst:
                s = scripts[r["id"].split("@")[0]]
                hyp = r["hyp"].strip()
                refpairs.append((r["text"], hyp))
                y = None if (de.kind(s) == "intimate" and s.get("x") == 0) else (1.0 if de.kind(s) == "intimate" else 0.0)
                if hyp and y is not None:
                    ctx = hist[-2:]
                    sig = (hyp, tuple(ctx))
                    if sig not in seen:
                        seen.add(sig)
                        items.append(dict(text=hyp, ctx=ctx, y=y, cond=key[2], id=r["id"]))
                if hyp:
                    hist.append(hyp)
        with open(out / f"{lang}.pairs.jsonl", "w", encoding="utf-8") as fo:
            for it in items:
                fo.write(json.dumps(it, ensure_ascii=False) + "\n")
        conf = mine(refpairs, lang)
        # 只留出现过 2 次以上、或原文就是一个整词/整字的（单次的多是偶然），每个原文片段最多 8 种听法
        # 按字的语言（中日泰）单字也要 2 次以上：一句里字多，偶然的单字替换太多会把句子改得面目全非
        conf_all[lang] = {k: dict(v.most_common(8)) for k, v in conf.items()
                          if sum(v.values()) >= 2 or (lang in SPACE_LANGS and len(k.split()) == 1)}
        stats[lang] = dict(pairs=len(items), pos=sum(i["y"] == 1.0 for i in items), conf=len(conf_all[lang]))
        print(lang, stats[lang], flush=True)
    (out / "conf.json").write_text(json.dumps(conf_all, ensure_ascii=False, sort_keys=True), encoding="utf-8")
    return stats


def load(d, soft=False):
    """soft：D-017 软标签——条目带 y_soft（同一句干净原文在现用打分模型上的概率，老师分）时用它代替 0/1 的 y，
    让模型学“听歪了的句子打出和原文一样的分”，而不是把所有识别结果都往 0/1 推（D-014 那样整体分数漂高、字幕误触发）。"""
    d = Path(d)
    pairs = {}
    for f in sorted(d.glob("*.pairs.jsonl")):
        # <语言>.pairs.jsonl = 识别结果；<语言>.<别的>.pairs.jsonl = 同一语言另加的（如 D-014 难反例 en.negd），合并进同一语言
        items = [json.loads(l) for l in open(f, encoding="utf-8") if l.strip()]
        if soft:
            for it in items:
                if "y_soft" in it:
                    it["y"] = it["y_soft"]
        pairs.setdefault(f.name.split(".")[0], []).extend(items)
    conf = json.loads((d / "conf.json").read_text(encoding="utf-8")) if (d / "conf.json").exists() else {}
    return pairs, conf


def corrupt(text, lang, conf, rng, p_sub=None, p_del=None, p_flat=0.5):
    """按混淆表随机改一句，模拟识别听歪：原文片段在表里的按 p_sub 换成一种听法（按次数加权），
    其余每个词/字按 p_del 丢掉；有 p_flat 的机会去掉标点、英文小写（识别结果常这样）。
    按字的语言一句里单位多，默认替换/丢字的机会小一些（英越 0.3/0.03，中日泰 0.1/0.01），改完大致是嘈杂条件的错误率。"""
    c = conf.get(lang) or {}
    if p_sub is None:
        p_sub = 0.3 if lang in SPACE_LANGS else 0.1
    if p_del is None:
        p_del = 0.03 if lang in SPACE_LANGS else 0.01
    a = toks(text, lang) if rng.random() < p_flat else None
    if a is None:  # 保留标点和大小写，只在词/字上改
        a = text.split() if lang in SPACE_LANGS else list(text)
    out, i = [], 0
    while i < len(a):
        done = False
        for n in (2, 1):
            if i + n > len(a):
                continue
            k = join([PUNCT.sub("", x).lower() if lang in SPACE_LANGS else x for x in a[i:i + n]], lang)
            if k in c and rng.random() < p_sub:
                vs = list(c[k].items())
                tot = sum(v for _, v in vs)
                r, acc = rng.random() * tot, 0
                for v, w in vs:
                    acc += w
                    if r <= acc:
                        if v:
                            out.append(v)
                        break
                i += n
                done = True
                break
        if done:
            continue
        if rng.random() >= p_del:
            out.append(a[i])
        i += 1
    s = join(out, lang)
    return s if s.strip() else text


if __name__ == "__main__":
    if len(sys.argv) < 4 or sys.argv[1] != "build" or sys.argv[2] != "--out":
        sys.exit(__doc__)
    build(sys.argv[3], sys.argv[4:])
