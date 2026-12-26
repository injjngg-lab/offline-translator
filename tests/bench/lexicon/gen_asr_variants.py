#!/usr/bin/env python3
"""识别听错变体（D-008）：给老挝语/泰语的明确说法、证据说法加上“识别模型常见的听错写法”，写进 asr_variants.json，
由 build.py 并进 adult_lexicon.json（不改匹配规则，只加数据，Python 和 App 两边都不用改代码）。

为什么：亲密台词从录音进不了成人语境，很多是因为识别把成人说法写歪了——老挝语丢声调符号、同音不同调类的字互换
（ງ່ຽນ→ງຽນ、ຄວຍ→ຂວຍ、ນົມ→ໜົ່ມ），泰语也丢声调（เงี่ยน→เงียน）、把俚语听成近音字（เย็ด→เยียด、ชักว่าว→ชักว่าบ）。
粗暴地“匹配时忽略声调”会让普通话也被判成人话（老挝纯普通对话 0→4、真人单句 0→5），所以只加查过的变体。

怎么生成（每种语言一样）：
1. 听错规律从识别明细里的真人单句（FLEURS，source=real）学：逐句把原文和识别结果按字对齐，数每种单字错误的比例
   （x 写成 y 的次数 ÷ 原文里 x 的个数）；只用比例 ≥ RULE_MIN、次数 ≥ RULE_N 的，加上声调符号的多写/少写。
   不用亲密台词本身学，免得拿测试集调参。
2. 对每个可当入口的说法（明确说法 lv0、只触发的完整说法、不在 weak 表的证据说法、pair_terms）：
   最多 MAX_EDITS 处错误、概率（各处错误比例相乘）≥ P_MIN 的写法取概率最大的 TOP_K 个，加上“声调符号全丢”的写法，都算候选。
   另加手工指定的（MANUAL，识别明细里看到的听错，同样要过下面的筛选）。
3. 筛掉会和普通话撞车的：
   - 候选本身已是词表里的说法（任何级别）、或短于 3 个字的，不加；
   - 测试集里的普通台词（普通对话原文、各条件的识别结果、真人单句原文和识别结果）命中一次就不加；
   - 普通语料（老挝语 60 万句网页句子 / 泰语 48 万句影视字幕）里：变体命中、而原词表判不成成人话的句子（命中的句子
     本来就是成人话的不算），自动生成的必须 0 句（NEG_MAX）；人工看过的几个常用词（REVIEWED）先把撞车的普通词加进
     blockers（BLOCK），再按词表门槛“每 10 万句 <1 句”判。
   另外：PROTECT 里的字（老挝 ສີ້）在变体里必须原样保留；本身被 blockers 抹掉的说法不生成变体。
   变体级别和原说法一样（见 build.py 的 add_asr_variants）。
用法（语料是下载数据，不在仓库里；用 -I 跑）：
  python3 -I tests/bench/lexicon/gen_asr_variants.py lo --neg /tmp/neg/osub/lo.txt --asr 明细1.jsonl[,明细2.jsonl] [--asr-neg 更多明细.jsonl,...]
  然后 python3 tests/bench/lexicon/build.py
"""
import collections
import difflib
import itertools
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unicodedata
from pathlib import Path

D = Path(__file__).resolve().parent
OUT = D / "asr_variants.json"
RULE_MIN, RULE_N = 0.015, 15  # 单字错误：比例 ≥1.5% 且出现 ≥15 次才算“常见”
P_MIN = 0.001  # 变体概率下限（例：丢一个声调 5% × 换一个同音字 2% = 0.001）
MAX_EDITS = 2
MIN_LEN = 3
TOP_K = 6  # 每个原说法最多取概率最大的 6 个（长说法组合太多，再多也难得正好碰上）
NEG_MAX = 0  # 自动生成的变体：普通语料里多判成人话的句子必须是 0（比词表门槛“每 10 万句 <1”严：变体有几千个，各占一点也会积少成多）
COMMON = 5.0  # 核心词的听错写法在普通语料里每 10 万句 ≥5 次，算“常用词”
NEG_PER_100K = 1.0  # 人工看过的（REVIEWED）按词表门槛：每 10 万句 ≥1 句的不加
TONES = {"lo": "່້໊໋", "th": "่้๊๋"}
# 能接声调符号的位置：辅音之后、或辅音上方的元音之后
CONS = {"lo": set(chr(c) for c in range(0x0e81, 0x0eaf)) | {"ໜ", "ໝ", "ຼ"},
        "th": set(chr(c) for c in range(0x0e01, 0x0e2f))}
SONOR = {"lo": set("ງຍນມລວ\u0ebc"), "th": set("งญนมยรลว")}
UPPER = {"lo": set("ິີຶືັົໍ"), "th": set("ิีึืั็")}
# 人工看过普通语料命中句的变体（最常用的几个成人词的听错写法）：撞车的全是某个普通词/人名的一部分，把那个词加进
# blockers（匹配前抹掉），剩下的按词表门槛（每 10 万句 <1）判
REVIEWED = {
    "lo": ["ຂວຍ", "ງຽນ"],  # ຄວຍ（鸡巴）写成 ຂວຍ；ງ່ຽນ（饥渴）丢声调
    "th": ["เยียด"],  # เย็ด（操）听成 เยียด
}
BLOCK = {
    # ຂົນຂວຍ（筹集、动员）；ຫງຽນ / ຫວງຽນ / ຫ້ງຽນ（越南姓 Nguyễn、人名 Hoàng Nguyên 的老挝文写法，60 万句里 38 次）
    "lo": ["ຂົນຂວຍ", "ຫງຽນ", "ຫວງຽນ", "ຫ້ງຽນ"],
    # ยัดเยียด（硬塞、强加）
    "th": ["ยัดเยียด"],
}
# 这些字在变体里必须原样保留：改了就成了极常用的普通词（ສີ້ 操 → ສີ 颜色 / ຊີ້ 指 / ຊິ 将要），
# 普通语料里没碰上，但口语里“ຢາກສີແດງ（想要红色）”“ໂດນສີ（沾上油漆）”这种很容易拼出来
PROTECT = {"lo": ["ສີ້"]}
# 手工指定（识别明细里看到的听错，原说法 → 听错写法）；一样要过普通语料筛选
MANUAL = {
    # Chao Phraya（泰语识别）：เงี่ยน→นง、เย็ด→เยียด、หัวนม→หหนม、แตกใน→แตกนาย、ชักว่าว→ชักว่าบ、ควย→คุย / คววย（重复字）。
    # คุย（聊天）、นง（太短）会被下面的筛选去掉；หัวนม 是话题词，变体进不了入口，不加
    "th": {"เย็ด": ["เยียด"], "หัวนม": ["หหนม"], "ชักว่าว": ["ชักว่าบ"], "เงี่ยน": ["นง"], "ควย": ["คุย", "คววย"], "แตกใน": ["แตกนาย"]},
}
# D-019 手工指定的“说法里的一段听错”：词表里含左边这段的入口说法，都把它换成右边的写法当候选（同样要过下面所有筛选，
# 包括“核心词听错后成了常用词”——เย็ด→เย็บ 缝、ร่าน→ร่าง 身体 这类会被它挡掉）。
# 来源：d010-newlines 泰语整链路识别明细（Chao Phraya）里没进成人语境的亲密台词：ควย 常被识别成 คว / ขย（丢尾字、近音），
# 整词 คว 太短、单独加不了，放在 อมควย、ควยแข็ง、จับควย 这些说法里才够长、才查得了普通语料。
MANUAL_SUB = {
    "th": {"ควย": ["คว", "ขย"]},
}


def norm_chars(s, L, lang):
    s = L._lower(s, lang)
    return "".join(ch for ch in s if unicodedata.category(ch)[0] in "LM")


def learn_rules(rows, L, lang):
    """从真人单句的原文/识别结果学单字错误比例：{(x, y): 比例}；y 为空表示丢字。另返回声调多写的比例。"""
    subs, base = collections.Counter(), collections.Counter()
    ins, slots = collections.Counter(), 0
    tones = TONES[lang]
    for r in rows:
        if r.get("source") != "real" or not r.get("hyp", "").strip():
            continue
        a, b = norm_chars(r["text"], L, lang), norm_chars(r["hyp"], L, lang)
        base.update(a)
        slots += sum(1 for i in tone_slots(a, lang))
        for op, i1, i2, j1, j2 in difflib.SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
            if op == "equal":
                continue
            x, y = a[i1:i2], b[j1:j2]
            if len(x) == len(y):
                subs.update(zip(x, y))
            elif len(x) == 1 and not y:
                subs[(x, "")] += 1
            elif not x and len(y) == 1 and y in tones:
                ins[y] += 1
    rules = {}
    for (x, y), n in subs.items():
        if x.isascii() or (y and y.isascii()):
            continue
        # 丢字只收声调符号、重复号 ໆ / ๆ、和带调类的前置 ຫ / ห（ຫຍ→ຍ 读音不变）；丢别的字多是没听清，不是“听成别的写法”
        if not y and not (x in tones or x in "\u0ec6\u0e46" or x in "\u0eab\u0e2b"):
            continue
        if n >= RULE_N and base[x] and n / base[x] >= RULE_MIN:
            rules[(x, y)] = round(n / base[x], 4)
    ins_rate = {t: round(n / slots, 4) for t, n in ins.items() if slots and n >= RULE_N}
    return rules, ins_rate


def tone_slots(s, lang):
    """可以插入声调符号的位置（下标，插在 s[i] 之前）：辅音（或辅音+上方元音）之后、后面还没有声调符号。"""
    tones, cons, upper = TONES[lang], CONS[lang], UPPER[lang]
    for i, ch in enumerate(s):
        nxt = s[i + 1] if i + 1 < len(s) else ""
        if nxt in tones:
            continue
        if ch in upper or (ch in cons and nxt not in upper and nxt != "ຼ"):
            yield i + 1


def corpus_hits(pats, corpus):
    """每个模式在语料（一行一句，已按匹配规则预处理）里出现在哪些行：{模式: {行号}}。用 grep -F；-o 只报不重叠的
    最长命中，被别的模式挡住的要再查一轮，直到没有新命中。"""
    lines = collections.defaultdict(set)
    todo = set(p for p in pats if p)
    pf = corpus + ".pat"
    while todo:
        Path(pf).write_text("\n".join(sorted(todo)) + "\n", encoding="utf-8")
        res = subprocess.run(["/usr/bin/grep", "-F", "-o", "-n", "-f", pf, corpus], capture_output=True, text=True,
                             encoding="utf-8", env=dict(os.environ, LC_ALL="C.UTF-8"))
        seen = set()
        for ln in res.stdout.splitlines():
            no, _, m = ln.partition(":")
            if m in todo:
                lines[m].add(int(no) - 1)
                seen.add(m)
        if not seen:
            break
        todo -= seen
    return lines


def variants(form, rules, ins_rate, lang, top_k=TOP_K):
    """form 的听错写法 {变体: 概率}（最多 MAX_EDITS 处错误，概率 ≥ P_MIN），外加声调全丢的写法。"""
    edits = []  # (起, 止, 换成, 概率)
    for i, ch in enumerate(form):
        for (x, y), p in rules.items():
            if x == ch and (y or ch not in "\u0eab\u0e2b" or form[i + 1:i + 2] in SONOR[lang]):
                edits.append((i, i + 1, y, p))
    for i in tone_slots(form, lang):
        for t, p in ins_rate.items():
            edits.append((i, i, t, p))
    out = {}
    for k in range(1, MAX_EDITS + 1):
        for combo in itertools.combinations(edits, k):
            p = 1.0
            for e in combo:
                p *= e[3]
            if p < P_MIN:
                continue
            spans = sorted(combo)
            if any(a[1] > b[0] or (a[0] == b[0]) for a, b in zip(spans, spans[1:])):
                continue  # 同一处只改一次
            s, last = [], 0
            for a, b, y, _ in spans:
                s.append(form[last:a] + y)
                last = b
            v = "".join(s) + form[last:]
            out[v] = max(out.get(v, 0), p)
    out.pop(form, None)
    out = {v: p for v, p in out.items() if v and unicodedata.category(v[0]) != "Mn"}
    out = dict(sorted(out.items(), key=lambda kv: -kv[1])[:top_k])
    bare = "".join(ch for ch in form if ch not in TONES[lang])
    if bare != form:
        out.setdefault(bare, 0.0)
    return out


def main(argv):
    lang = argv[0]
    opt = lambda k, d=None: argv[argv.index(k) + 1] if k in argv else d  # noqa: E731
    asr_paths = [p for p in (opt("--asr") or "").split(",") if p]
    neg_asr = asr_paths + [p for p in (opt("--asr-neg") or "").split(",") if p]
    old = json.loads(OUT.read_text(encoding="utf-8")) if OUT.exists() else {}
    # 基准词表：用 build.py 现做一份不带识别听错变体的（不然变体会再生变体），再加上本脚本的 BLOCK
    tmp0 = tempfile.NamedTemporaryFile(suffix=".json", delete=False)
    tmp0.close()
    subprocess.run([sys.executable, "-I", str(D / "build.py")], check=True, capture_output=True,
                   env=dict(os.environ, LEX_NO_ASR_VARIANTS="1", LEX_OUT=tmp0.name))
    lex = json.loads(Path(tmp0.name).read_text(encoding="utf-8"))
    os.unlink(tmp0.name)
    lex.setdefault("blockers", {})
    for l, ws in BLOCK.items():
        lex["blockers"][l] = list(dict.fromkeys(lex["blockers"].get(l, []) + ws))
    tmp = tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8")
    json.dump(lex, tmp, ensure_ascii=False)
    tmp.close()
    os.environ["LEX_PATH"] = tmp.name
    sys.path[:0] = [str(D.parent), str(D.parents[1] / "adult_dialogue")]
    import adult_lexicon as L  # noqa: E402
    import dialogue_entry as de  # noqa: E402

    rows = [json.loads(l) for p in asr_paths for l in open(p, encoding="utf-8") if l.strip()]
    rules, ins_rate = learn_rules(rows, L, lang)
    print(f"{lang}：学到 {len(rules)} 条单字错误、声调多写 {ins_rate}（{sum(1 for r in rows if r.get('source') == 'real')} 句真人单句）")

    weak, pair = L._WEAK.get(lang, set()), L._PAIR_TERMS.get(lang, set())
    have = {f for f, c, lv, _ in L._INDEX.get(lang, [])}
    base_forms = {}
    for f, c, lv, _ in L._INDEX.get(lang, []):
        if lv == 0 or (lv == 1 and f not in weak) or (lv == 2 and f in pair):
            if len(f) >= 2 and not f.isascii():
                base_forms.setdefault(f, (c["id"], lv))
    cands = collections.defaultdict(dict)  # 变体 -> {原说法: 概率}
    for f in list(base_forms):
        if not L._hit(L._prep(f, lang), f, lang):
            del base_forms[f]  # 说法本身被 blockers 抹掉（泰语 เหี้ย），它的变体会绕过 blockers，不生成
    protect = [L._norm_form(w, lang) for w in PROTECT.get(lang, [])]
    for f in base_forms:
        for v, p in variants(f, rules, ins_rate, lang).items():
            v = L._norm_form(v, lang)  # 改字后可能拼出 ຫ+ນ 这种要合一的写法，和匹配时一样统一
            if any(f.count(w) > v.count(w) for w in protect):
                continue
            if v != f:
                cands[v][f] = max(p, cands[v].get(f, 0))
    for f, vs in MANUAL.get(lang, {}).items():
        nf = L._norm_form(f, lang)
        if nf not in base_forms:
            print(f"{lang}：手工指定的 {f} 不是入口说法（话题词或 weak），它的变体进不了入口，不加：{vs}")
            continue
        if nf in base_forms:
            for v in vs:
                cands[L._norm_form(v, lang)][nf] = -1.0  # -1 = 手工指定
    for sub, vs in MANUAL_SUB.get(lang, {}).items():
        nsub = L._norm_form(sub, lang)
        for f in base_forms:
            if nsub in f and f != nsub:
                for v in vs:
                    cands[L._norm_form(f.replace(nsub, v), lang)][f] = -1.0
    print(f"{lang}：{len(base_forms)} 个原说法，候选变体 {len(cands)} 个")
    drop = collections.Counter()
    examples = collections.defaultdict(list)

    def reject(v, why):
        drop[why] += 1
        if len(examples[why]) < 12:
            examples[why].append(v)

    neg = [l.rstrip("\n") for l in open(opt("--neg"), encoding="utf-8")]
    n100k = len(neg) / 1e5
    work = tempfile.mkdtemp()
    corpus = os.path.join(work, "neg.txt")
    with open(corpus, "w", encoding="utf-8") as fo:
        for t in neg:
            fo.write(L._prep(t, lang).replace("\n", " ") + "\n")
    # 短的核心词（词表里 ≤4 个字的说法，任何级别）听错后如果正好是普通语料里的常用词（每 10 万句 ≥ COMMON 次：
    # ສີ້→ສີ 颜色、ເຍັດ→ເນັດ 网络），含这种改法的变体一律不要——网页语料里没碰上，口语里也很容易拼出来（ເນັດໄວໆ 网速快）
    cores = sorted({f for f, c, lv, _ in L._INDEX.get(lang, []) if 2 <= len(f) <= 4 and not f.isascii()})
    core_var = {}
    for w in cores:
        for v in variants(w, rules, ins_rate, lang, top_k=None):
            core_var.setdefault(L._norm_form(v, lang), set()).add(w)
    freq = corpus_hits(set(core_var), corpus)
    common = {(w, v) for v, ws in core_var.items() for w in ws if len(freq.get(v, ())) / n100k >= COMMON and v not in have}
    print(f"{lang}：核心词听错后成了常用词（不许出现在变体里）：" + "、".join(f"{w}→{v}" for w, v in sorted(common)))
    for v in list(cands):
        bad = [(w, x) for w, x in common if any(w in f and x in v and f.count(w) > v.count(w) for f in cands[v])]
        if bad:
            reject(v, "核心词听错后成了常用词")
            del cands[v]
    keep = {}
    for v, of in cands.items():
        if v in have:
            reject(v, "已是词表说法")
        elif len(v) < MIN_LEN:
            reject(v, "太短")
        else:
            keep[v] = of
    # 测试集里的普通台词（原文和各条件识别结果）：命中一次就不加
    scripts = de.load(lang)
    normal = [s["text"] for s in scripts if de.kind(s) == "normal"]
    kinds = {s["id"]: de.kind(s) for s in scripts}
    for r in (json.loads(l) for p in neg_asr for l in open(p, encoding="utf-8") if l.strip()):
        if r.get("source") == "real" or kinds.get(r["id"].split("@")[0]) == "normal":
            normal += [r["text"], r.get("hyp", "")]
    tnorm = "\n".join(L._prep(t, lang) for t in normal if t)
    for v in list(keep):
        if v in tnorm:
            reject(v, "测试集普通台词里有")
            del keep[v]
    # 普通语料：多判成人话的句子数（变体候选上万个，用 grep -F 多模式匹配，见 corpus_hits）
    adult_cache = {}
    stats = {}
    lines = corpus_hits(set(keep), corpus)
    for v in list(keep):
        extra = [j for j in lines.get(v, ()) if not adult_cache.setdefault(j, L.is_adult(neg[j], lang))]
        stats[v] = len(extra)
        if extra and opt("--dump"):
            with open(opt("--dump"), "a", encoding="utf-8") as fo:
                fo.write(f"{v}\t{len(extra)}\t{'/'.join(keep[v])}\t{' | '.join(neg[j][:80] for j in extra[:3])}\n")
        if v in REVIEWED.get(lang, ()):
            if len(extra) / n100k >= NEG_PER_100K:
                reject(v, f"普通语料每10万句≥{NEG_PER_100K:g}（人工看过的）")
                del keep[v]
        elif len(extra) > NEG_MAX:
            reject(v, "普通语料里多判成人话")
            del keep[v]
    shutil.rmtree(work)
    entries = collections.defaultdict(list)
    for v, of in sorted(keep.items()):
        f = max(of, key=lambda k: (of[k] == -1.0, of[k]))  # 手工指定的、概率大的优先
        entries[f].append(v)
    level = {f: base_forms[f][1] for f in entries}
    total_extra = sum(stats.get(v, 0) for v in keep)
    out = dict(old)
    out["说明"] = [
        "D-008 识别听错变体：由 gen_asr_variants.py 生成（说明见脚本开头），build.py 把每个变体加到原说法所在的意思里，",
        "级别和原说法一样（明确说法 / 只触发 / 证据 @ / 话题词表、撞车词表、weak、pair_terms 同步）。不要手改，改规则后重新生成。",
        "entries：of=原说法（已按老挝文合一写法、小写），lv=原说法的级别（0 明确 / 1 证据 / 2 pair_terms 话题词），v=听错写法；rules=学到的单字错误比例（x>y，y 为空=丢字），ins=声调多写比例。",
        "neg_extra_total=普通语料里变体让旧词表判不成、新词表判成成人话的句子数（只可能来自人工看过的 reviewed）；dropped=筛掉的原因和例子。"]
    out[lang] = {
        "source": "识别听错变体",
        "params": dict(RULE_MIN=RULE_MIN, RULE_N=RULE_N, P_MIN=P_MIN, MAX_EDITS=MAX_EDITS, TOP_K=TOP_K, MIN_LEN=MIN_LEN, NEG_MAX=NEG_MAX,
                       NEG_PER_100K_REVIEWED=NEG_PER_100K,
                       neg_sentences=len(neg), neg_extra_total=total_extra),
        "rules": {f"{x}>{y}": p for (x, y), p in sorted(rules.items(), key=lambda kv: -kv[1])},
        "ins": ins_rate,
        "manual": MANUAL.get(lang, {}),
        "manual_sub": MANUAL_SUB.get(lang, {}),
        "reviewed": REVIEWED.get(lang, []),
        "blockers": BLOCK.get(lang, []),
        "protect": PROTECT.get(lang, []),
        "dropped": {k: {"n": n, "e": examples[k]} for k, n in drop.items()},
        "entries": [{"of": f, "lv": level[f], "v": vs} for f, vs in sorted(entries.items())],
    }
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    os.unlink(tmp.name)
    print(f"{lang}：候选 {len(cands)}，加 {len(keep)} 个变体（{len(entries)} 个原说法），普通语料里一共多判 {total_extra} 句"
          f"（{total_extra / n100k:.2f}/10万句）；筛掉 {dict(drop)}")


if __name__ == "__main__":
    main(sys.argv[1:])
