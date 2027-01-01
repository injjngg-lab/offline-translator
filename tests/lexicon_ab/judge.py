#!/usr/bin/env python3
"""词表整句交叉评审（D-009W，用户 12-25“反复检查，多智能体检查，交叉验证”“最后影响的词就删了”）。

拿 run.py ab 的结果（同一句：不带词表 raw / 带词表 list），只挑两版译文不一样、而且词表现在仍会这样动的句子，
交给两个互不知情的判官（不同模型、不同说法、两版译文先后对调，谁是带词表的都不告诉），
两边不一致的再交第三个裁定。最后按词条汇总：带词表让整句意思变错的次数多于变好的，列进待删清单。

用法：
  judge.py pick  <items.jsonl> <ab结果.jsonl...>     挑句子（用当前代码重算词表动了什么，对不上的不评）
  judge.py run   <items.jsonl> <out目录> [--budget 美元] [--limit 句数]
                                                     两判官 + 裁定（批量接口，半价），写 verdicts.jsonl、report.json、ledger.json
  judge.py report <out目录>                          只重算汇总
  judge.py blame <out目录> [--budget 美元]            对“带偏整句”的词条再问一次：是词条本身的错（删）、只是这句用法不对（加条件）、还是模型自己译乱（留）

密钥只从环境变量 ANTHROPIC_API_KEY 读；每次提交前先估花费，超过 --budget 不提交；实际花费按返回的用量记账。
"""
import collections
import hashlib
import json
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
LANG = {"zh": "Chinese", "en": "English", "ja": "Japanese", "ko": "Korean", "th": "Thai", "vi": "Vietnamese", "lo": "Lao"}
# 批量接口价格（美元 / 百万词元，标准价的一半）
PRICE = {"claude-sonnet-5-6": (1.0, 5.0), "claude-opus-5-6": (2.0, 10.0), "claude-opus-5-5": (2.0, 10.0), "claude-haiku-5-5": (0.05, 0.25)}
JUDGES = [("A", "claude-sonnet-5-6"), ("B", "claude-opus-5-6")]
ARBITER = "claude-opus-5-6"
OUT_EST = 250   # 按全量判官 A 实测校准（估 9.28 实 6.46 美元）
REUSE = {}   # 判官 -> 上次已跑完的批次编号（--reuse A=msgbatch_…）   # 每次评审估计输出词元（含思考），用于事前估价

SYS = {
    "A": (
        "You review machine translations for a phone speech-translation app used in everyday face-to-face conversation. "
        "Judge each translation by whole-sentence meaning first: would a native reader of the target language understand exactly what the speaker meant? "
        "Mapping every word correctly does not make a translation right if the sentence as a whole says something else. "
        "Watch for terms forced in wrongly: a word replaced although it was only part of a longer word, a name or slang sense used where the everyday sense was meant, "
        "or a mixed-in foreign word the reader would not understand. Only after meaning, consider natural, fluent, idiomatic wording. "
        "Return JSON only."
    ),
    "B": (
        "You are a bilingual editor checking two candidate translations of one utterance. The app's users are ordinary people; what matters most is that "
        "the translated sentence as a whole conveys the speaker's meaning so the listener understands it. Correct individual words do not save a sentence whose overall meaning is off. "
        "Flag candidates where a word was swapped for a wrong sense (part of a longer word, a proper name or slang reading that does not fit, a left-in untranslated word). "
        "Naturalness and fluency come second. Return JSON only."
    ),
}
INTIMATE_NOTE = (
    " Context: the user has switched on the app's intimate mode, so the conversation may be sexual; when the source is sex talk, "
    "the translation should carry the sexual meaning as explicitly as the source does (no softening, no exaggeration). "
    "When the source is an ordinary sentence, the everyday meaning is the right one even in this mode."
)
SCHEMA = {
    "type": "object",
    "properties": {
        "x_meaning_ok": {"type": "boolean"},
        "y_meaning_ok": {"type": "boolean"},
        "better": {"type": "string", "enum": ["X", "Y", "same"]},
        "reason": {"type": "string"},
    },
    "required": ["x_meaning_ok", "y_meaning_ok", "better", "reason"],
    "additionalProperties": False,
}


def key(r):
    return hashlib.md5((r["e"] + r["d"] + r["src"]).encode()).hexdigest()[:16]


def pick(argv):
    sys.path.insert(0, str(HERE))
    import run  # noqa: E402
    out, files = argv[0], argv[1:]
    c = collections.Counter()
    with open(out, "w", encoding="utf-8") as f:
        for fn in files:
            for line in open(fn, encoding="utf-8"):
                r = json.loads(line)
                if r.get("lost") or r["raw"].strip() == r["list"].strip():
                    c["same"] += 1
                    continue
                s, t = r["d"].split("-")
                now = [list(h) for h in run.touched(r["e"], r["src"], s, t)]
                if not now:
                    c["now_untouched"] += 1   # 现在的边界/实测规则已经不动这句了
                    continue
                if sorted(map(tuple, now)) != sorted(map(tuple, r["hits"])):
                    c["changed"] += 1        # 词表动法变了，旧译文不代表现在，留给下一轮重翻
                    continue
                r["k"] = key(r)
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
                c["picked"] += 1
    print(dict(c))


def user_msg(r, swap):
    s, t = r["d"].split("-")
    x, y = (r["list"], r["raw"]) if swap else (r["raw"], r["list"])
    return (f"Source ({LANG[s]}): {r['src']}\n\nTranslation X ({LANG[t]}): {x}\n\nTranslation Y ({LANG[t]}): {y}\n\n"
            "For X and Y: is the whole-sentence meaning correct? Which is better overall (meaning first, then naturalness), or the same? "
            "Give a one-sentence reason in Chinese.")


def swapped(r, who):
    b = int(hashlib.md5((who + r["k"]).encode()).hexdigest(), 16) & 1
    return bool(b) if who != "B" else not bool(int(hashlib.md5(("A" + r["k"]).encode()).hexdigest(), 16) & 1)


def est_cost(rows, model, sys_txt):
    pin, pout = PRICE[model]
    tok = sum(len((sys_txt + user_msg(r, False)).encode()) // 3 + 50 for r in rows)
    return (tok * pin + len(rows) * OUT_EST * pout) / 1e6


def batch(client, rows, model, who, sys_txt, ledger, budget):
    from anthropic.types.message_create_params import MessageCreateParamsNonStreaming
    from anthropic.types.messages.batch_create_params import Request
    if not rows:
        return {}
    old = REUSE.get(who)
    est = 0.0 if old else est_cost(rows, model, sys_txt)
    spent = sum(e["usd"] for e in ledger)
    print(f"[{who}] {model} {len(rows)} 句，估计 ${est:.2f}，已花 ${spent:.2f}，上限 ${budget:.2f}", flush=True)
    if spent + est > budget:
        sys.exit(f"[{who}] 估计会超过上限，不提交")
    if old:   # 上次已经跑完的批次直接取结果，不重复花钱（结果保留 29 天）
        return collect(client, old, model, who, len(rows), est, ledger, reused=True)
    reqs = [Request(custom_id=f"{who}-{r['k']}", params=MessageCreateParamsNonStreaming(
        model=model, max_tokens=4000,
        system=[{"type": "text", "text": sys_txt, "cache_control": {"type": "ephemeral"}}],
        output_config={"effort": "low", "format": {"type": "json_schema", "schema": SCHEMA}},
        messages=[{"role": "user", "content": user_msg(r, swapped(r, who))}])) for r in rows]
    b = client.messages.batches.create(requests=reqs)
    print(f"[{who}] 批次 {b.id}", flush=True)
    return collect(client, b.id, model, who, len(rows), est, ledger)


def collect(client, bid, model, who, n, est, ledger, reused=False):
    while client.messages.batches.retrieve(bid).processing_status != "ended":
        time.sleep(60)
    got, use = {}, collections.Counter()
    for res in client.messages.batches.results(bid):
        if res.result.type != "succeeded":
            continue
        m = res.result.message
        u = m.usage
        use["in"] += (u.input_tokens or 0) + (u.cache_creation_input_tokens or 0) * 1.25 + (u.cache_read_input_tokens or 0) * 0.1
        use["out"] += u.output_tokens or 0
        if m.stop_reason != "end_turn":
            continue
        txt = next((c.text for c in m.content if c.type == "text"), "")
        try:
            got[res.custom_id.split("-", 1)[1]] = json.loads(txt)
        except ValueError:
            pass
    pin, pout = PRICE[model]
    usd = 0.0 if reused else (use["in"] * pin + use["out"] * pout) / 1e6   # 复用的批次上次已记过账
    ledger.append({"who": who, "model": model, "batch": bid, "n": n, "ok": len(got), "est_usd": round(est, 3), "usd": round(usd, 3),
                   "in_tok": int(use["in"]), "out_tok": int(use["out"]), "reused": reused})
    print(f"[{who}] 完成 {len(got)}/{n}，{'复用上次结果' if reused else f'实花 ${usd:.2f}'}", flush=True)
    return got


def norm(v, r, who):
    """把 X/Y 还原成 带词表(list) / 不带(raw)"""
    if v is None:
        return None
    sw = swapped(r, who)
    lst_ok, raw_ok = (v["x_meaning_ok"], v["y_meaning_ok"]) if sw else (v["y_meaning_ok"], v["x_meaning_ok"])
    b = {"same": "same", "X": "list" if sw else "raw", "Y": "raw" if sw else "list"}[v["better"]]
    return {"list_ok": lst_ok, "raw_ok": raw_ok, "better": b, "reason": v["reason"]}


def outcome(n):
    """一位判官的结论归成三类，只看整句意思：worse（带词表整句意思错了、不带是对的）/ better（反过来）/ same。
    意思都对或都错时只比通顺，记作 same（顺不顺另记 style，不作为删词依据）"""
    if n["raw_ok"] and not n["list_ok"]:
        return "worse"
    if n["list_ok"] and not n["raw_ok"]:
        return "better"
    return "same"


def run_(argv):
    import anthropic
    items, outd = argv[0], Path(argv[1])
    budget = float(argv[argv.index("--budget") + 1]) if "--budget" in argv else 30.0
    limit = int(argv[argv.index("--limit") + 1]) if "--limit" in argv else 10 ** 9
    for i, x in enumerate(argv):
        if x == "--judge-b":   # 第二位判官换模型（省钱时用 Haiku 5.5，不一致的仍交 Opus 裁定）
            JUDGES[1] = ("B", argv[i + 1])
        if x == "--reuse":
            for kv in argv[i + 1].split(","):   # 可写多个：A=msgbatch_…,B=msgbatch_…
                w, bid = kv.split("=", 1)
                REUSE[w] = bid
    if "--intimate" in argv:   # 亲密模式复评：评审知道这是用户打开亲密模式后的对话（成人意思优先、忠实不软化），普通句仍按日常意思
        for w in list(SYS):
            SYS[w] += INTIMATE_NOTE
    outd.mkdir(parents=True, exist_ok=True)
    rows = [json.loads(x) for x in open(items, encoding="utf-8")][:limit]
    import os
    k = os.environ.get("ANTHROPIC_API_KEY", "")
    # 只报密钥的“样子”（长度、是不是 API 密钥开头、有没有多余空白），不打印内容
    print(f"密钥：长度 {len(k)}，API 密钥开头 {k.strip().startswith('sk-ant-api')}，管理员密钥 {k.strip().startswith('sk-ant-admin')}，sk-ant- 开头 {k.strip().startswith('sk-ant-')}，登录令牌 {k.strip().startswith('sk-ant-oat')}，引号包着 {k.strip()[:1] in chr(34)+chr(39)}，首尾空白 {k != k.strip()}", flush=True)
    client = anthropic.Anthropic(api_key=k.strip())
    ledger = []
    try:
        v = {who: batch(client, rows, m, who, SYS[who], ledger, budget) for who, m in JUDGES}
        res = []
        for r in rows:
            a, b = norm(v["A"].get(r["k"]), r, "A"), norm(v["B"].get(r["k"]), r, "B")
            res.append({**r, "A": a, "B": b})
        dis = [x for x in res if x["A"] and x["B"] and outcome(x["A"]) != outcome(x["B"])]
        z = batch(client, dis, ARBITER, "C", SYS["A"] + " Think carefully; another reviewer disagreed on this one.", ledger, budget)
        for x in res:
            x["C"] = norm(z.get(x["k"]), x, "C") if x in dis else None
    finally:
        (outd / "ledger.json").write_text(json.dumps(ledger, ensure_ascii=False, indent=1))
    with open(outd / "verdicts.jsonl", "w", encoding="utf-8") as f:
        for x in res:
            f.write(json.dumps(x, ensure_ascii=False) + "\n")
    report([str(outd)])


def final(x):
    if not (x.get("A") and x.get("B")):
        return None
    a, b = outcome(x["A"]), outcome(x["B"])
    if a == b:
        return a
    return outcome(x["C"]) if x.get("C") else None


def report(argv):
    outd = Path(argv[0])
    per = collections.defaultdict(lambda: {"worse": 0, "better": 0, "same": 0, "bad": []})
    tot = collections.Counter()
    for line in open(outd / "verdicts.jsonl", encoding="utf-8"):
        x = json.loads(line)
        o = final(x)
        tot[o or "undecided"] += 1
        if not o:
            continue
        for form, to in {tuple(h) for h in x["hits"]}:
            e = per[f"{x['d']}\t{form}\t{to}"]
            e[o] += 1
            if o == "same":
                st = [j["better"] for j in (x["A"], x["B"])]
                sk = "style_raw" if st.count("raw") == 2 else "style_list" if st.count("list") == 2 else "style_tie"
                e[sk] = e.get(sk, 0) + 1
            if o == "worse" and len(e["bad"]) < 3:
                j = x["C"] if x.get("C") else x["A"]
                e["bad"].append({"e": x["e"], "src": x["src"], "raw": x["raw"], "list": x["list"], "reason": j["reason"]})
    drop = {k: v for k, v in per.items() if v["worse"] >= 1 and v["worse"] > v["better"]}
    rep = {"sentences": dict(tot), "entries": len(per), "harmful": len(drop),
           "harmful_entries": dict(sorted(drop.items(), key=lambda kv: -kv[1]["worse"]))}
    (outd / "report.json").write_text(json.dumps(rep, ensure_ascii=False, indent=1))
    print("句子", dict(tot), "词条", len(per), "带偏整句的", len(drop))


BLAME_SYS = (
    "You audit entries of a translation lexicon used by a phone translator (an entry forces source form -> target term). "
    "Reviewers found sentences where using the entry made the whole-sentence meaning wrong, and sometimes sentences where it helped. "
    "Decide whether the entry itself is at fault. 'delete': the entry is wrong or misleading in ordinary use (wrong sense, wrong rendering, "
    "a common word mistaken for a name/brand/place, an untranslated word left for the reader, a form that is usually part of other words). "
    "'context': the entry is right for its intended sense but fires on other senses or inside longer words; it needs a boundary or context rule. "
    "'keep': the errors come from the translation model itself (word order, pronouns, tense, misspelling), not from the entry. "
    "Everyday conversation matters most. Return JSON only; reason in one Chinese sentence."
)
# D-010W：成人词表只在亲密模式用，亲密模式按产品规则从第一句起成人意思优先（R52★）。只在“亲密模式下说普通话”误触发的成人译法，
# 换这个提示词复核：词条在成人对话里本身译对的留，在成人对话里也译错、译偏、生硬的才删
BLAME_SYS_INTIMATE = (
    "You audit entries of an ADULT lexicon used by a phone translator only when the user has switched on intimate mode; "
    "in that mode the product deliberately prefers the sexual/adult reading from the first sentence. Reviewers ran ordinary sentences with intimate mode forced on "
    "and found the entry changed their meaning. That alone is by design, not a fault. Decide: 'delete' only if the entry is wrong even inside a real adult/sexual "
    "conversation (wrong sense, wrong or awkward rendering, wrong register, a fixed phrase forced onto a fragment, an everyday word whose adult sense is rare even in sex talk); "
    "'context': right in sex talk but its form is so common in everyday speech that it needs a context rule even in intimate mode; "
    "'keep': right in sex talk, the errors only come from ordinary sentences or from the translation model. Return JSON only; reason in one Chinese sentence."
)
BLAME_SCHEMA = {
    "type": "object",
    "properties": {"action": {"type": "string", "enum": ["delete", "context", "keep"]}, "reason": {"type": "string"}},
    "required": ["action", "reason"], "additionalProperties": False,
}


def blame(argv):
    import anthropic
    from anthropic.types.message_create_params import MessageCreateParamsNonStreaming
    from anthropic.types.messages.batch_create_params import Request
    outd = Path(argv[0])
    budget = float(argv[argv.index("--budget") + 1]) if "--budget" in argv else 6.0
    rep = json.loads((outd / "report.json").read_text())
    harm = rep["harmful_entries"]
    sys_txt = BLAME_SYS_INTIMATE if "--intimate" in argv else BLAME_SYS
    if "--only" in argv:   # 只复核这些词条（每行：方向\t写法\t译法）
        only = {l.rstrip("\n") for l in open(argv[argv.index("--only") + 1], encoding="utf-8") if l.strip()}
        harm = {k: v for k, v in harm.items() if k in only}
    ex = collections.defaultdict(lambda: {"worse": [], "better": []})
    for line in open(outd / "verdicts.jsonl", encoding="utf-8"):
        x = json.loads(line)
        o = final(x)
        if o not in ("worse", "better"):
            continue
        for form, to in {tuple(h) for h in x["hits"]}:
            k = f"{x['d']}\t{form}\t{to}"
            if k in harm and len(ex[k][o]) < (4 if o == "worse" else 2):
                j = x["C"] if x.get("C") else x["A"]
                ex[k][o].append(f"source: {x['src']}\nwithout entry: {x['raw']}\nwith entry: {x['list']}\nreviewer: {j['reason']}")
    keys = sorted(harm)
    msgs = {}
    for i, k in enumerate(keys):
        d, form, to = k.split("\t")
        s, t = d.split("-")
        v = harm[k]
        txt = (f"Entry ({LANG[s]} -> {LANG[t]}): {form} -> {to}\nSentences judged worse with the entry: {v['worse']}, better: {v['better']}, no change in meaning: {v['same']}\n\n"
               "Worse examples:\n" + "\n\n".join(ex[k]["worse"]) + ("\n\nBetter examples:\n" + "\n\n".join(ex[k]["better"]) if ex[k]["better"] else ""))
        msgs[f"e{i}"] = txt
    est = (sum(len((sys_txt + m).encode()) // 3 for m in msgs.values()) * PRICE[ARBITER][0] + len(msgs) * 300 * PRICE[ARBITER][1]) / 1e6
    print(f"[blame] {len(msgs)} 条，估计 ${est:.2f}，上限 ${budget:.2f}", flush=True)
    if est > budget:
        sys.exit("估计会超过上限，不提交")
    client = anthropic.Anthropic(api_key=__import__("os").environ["ANTHROPIC_API_KEY"].strip())
    b = client.messages.batches.create(requests=[Request(custom_id=c, params=MessageCreateParamsNonStreaming(
        model=ARBITER, max_tokens=3000, system=sys_txt,
        output_config={"effort": "low", "format": {"type": "json_schema", "schema": BLAME_SCHEMA}},
        messages=[{"role": "user", "content": m}])) for c, m in msgs.items()])
    print(f"[blame] 批次 {b.id}", flush=True)
    while client.messages.batches.retrieve(b.id).processing_status != "ended":
        time.sleep(60)
    use, out = collections.Counter(), {}
    for res in client.messages.batches.results(b.id):
        if res.result.type != "succeeded":
            continue
        m = res.result.message
        use["in"] += m.usage.input_tokens or 0
        use["out"] += m.usage.output_tokens or 0
        txt = next((c.text for c in m.content if c.type == "text"), "")
        try:
            out[keys[int(res.custom_id[1:])]] = json.loads(txt)
        except ValueError:
            pass
    usd = (use["in"] * PRICE[ARBITER][0] + use["out"] * PRICE[ARBITER][1]) / 1e6
    (outd / "blame.json").write_text(json.dumps({"batch": b.id, "usd": round(usd, 3), "entries": out}, ensure_ascii=False, indent=1))
    print("[blame] 完成", len(out), collections.Counter(v["action"] for v in out.values()), f"实花 ${usd:.2f}")


if __name__ == "__main__":
    {"pick": pick, "run": run_, "report": report, "blame": blame}[sys.argv[1]](sys.argv[2:])
