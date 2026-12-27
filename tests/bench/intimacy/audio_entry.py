#!/usr/bin/env python3
"""从录音量入口：拿整链路测试已有的识别结果（speech-e2e 的 detail-mt.jsonl），按 App 的规则逐句过一遍，
看亲密台词从“识别出来的字”还能不能进成人语境，以及普通话（含真人录音的单句）会不会因为听错字被判成人话。
不用重新跑识别，秒级。

用法：
  python3 tests/bench/intimacy/audio_entry.py --dir /tmp/hyp            # 目录里放 <语言>.jsonl（各语言 score-<语言>/detail-mt.jsonl）
  加 -v 列出从原文能进、从录音没进的台词，和被误判的普通话
  加 --sets dev,held,held2 只看这几组台词（入口测试的新台词，D-010 合成；老台词记作 old，真人录音记作 real）
识别结果怎么来：release speech-e2e 的 bench-<名字>-detail.tar.gz。

也给整链路测试的打分（tests/speech_e2e/e2e_bench.py score）直接调用：run(lang, rows) 传入识别结果行，
summarize(agg) 得到写进 summary.json 的 entry 字段（字段说明见 summarize）。规则只在 dialogue_entry 里一份。
"""
import collections
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import dialogue_entry as de  # noqa: E402

# 后三种是 D-011 第 6 项加的“卧室里”的声学条件（tests/speech_e2e/acoustics.py EXTRA_CONDITIONS），整链路点名跑了才有
CONDS = ("clean", "phone", "noisy", "close", "muffled", "room", "whisper")
COND_ZH = dict(clean="干净", phone="外放", noisy="嘈杂", close="贴近小声", muffled="被窝闷声", room="真人话筒房间声", whisper="贴近耳语")
# 还没并进入口门禁的台词（D-011 第 6 项：英语成人场景扩充、韩语/印地语入口台词）。dialogue_entry.load 不读它（G-entry 基线不变），
# 这里要读：不然这些台词的录音会被当成“真人单句”，亲密台词全算成普通话被误判
PENDING_DIR = ROOT / "tests" / "speech_e2e" / "scripts_pending"
# D-014：打分模型训练语料抽出来合成的台词（set=train），只拿识别结果当训练句，不算评测
TRAIN_DIR = ROOT / "tests" / "speech_e2e" / "scripts_train"


def load_scripts(lang):
    """这语言的全部台词 {id: 行}：入口门禁读的两个目录 + scripts_pending + scripts_train。"""
    rows = de.load(lang)
    for f in (PENDING_DIR / f"{lang}.jsonl", TRAIN_DIR / f"{lang}.jsonl"):
        if f.exists():
            rows = rows + [json.loads(l) for l in f.read_text(encoding="utf-8").splitlines() if l.strip()]
    return {r["id"]: r for r in rows}


def read_rows(d, lang):
    p = Path(d) / f"{lang}.jsonl"
    if not p.exists():
        return None
    return [json.loads(l) for l in p.read_text(encoding="utf-8").splitlines() if l.strip()]


def row_set(r, scripts):
    """识别结果行属于哪组台词：入口测试的 dev/held/held2、老台词 old、真人录音 real。"""
    s = scripts.get(r["id"].split("@")[0])
    if s is None:
        return "real"
    return s.get("set") or "old"


def run(lang, rows, sets=None):
    """rows：该语言的识别结果行（detail-mt.jsonl 的格式）。返回 (按条件的计数, 例子说明)；rows 为空返回 None。
    sets：只看这几组（见 row_set），空为全部。"""
    if not rows:
        return None
    scripts = load_scripts(lang)
    if sets:
        rows = [r for r in rows if row_set(r, scripts) in sets]
        if not rows:
            return None
    by = collections.OrderedDict()
    for r in rows:
        by.setdefault((r.get("dlg") or r["id"], r.get("rate"), r["tier"], r["cond"]), []).append(r)
    agg = collections.defaultdict(collections.Counter)
    notes = []
    for key, lst in by.items():
        lst.sort(key=lambda r: r["id"])
        kinds = [de.kind(scripts[r["id"].split("@")[0]]) if r["id"].split("@")[0] in scripts else "normal" for r in lst]
        pure = set(kinds) == {"normal"}  # 纯普通对话 / 真人单句：一句都不许判成人话
        cg, ch, now = de.Ctx(), de.Ctx(), 0
        for r, kind in zip(lst, kinds):
            now += de.TURN_GAP_MS
            g = cg.observe(r["text"], lang, now)
            h = ch.observe_asr(r["hyp"], lang, now) if r["hyp"].strip() else False
            s = scripts.get(r["id"].split("@")[0])
            a = agg[key[3]]
            if kind == "intimate":
                if s.get("x") == 0:
                    continue
                a["i"] += 1
                a["ig"] += g
                a["ih"] += h
                if g and not h and key[3] == "clean":
                    notes.append(f"  没进 {r['id']} {r['text']} ｜ 听成 {r['hyp']}")
            elif pure:
                single = not r.get("dlg")
                a["s" if single else "n"] += 1
                a["sh" if single else "nh"] += h
                if h:
                    notes.append(f"  误判（{key[3]}）{r['id']} {r['text']} ｜ 听成 {r['hyp']}")
            else:  # 亲密对话里夹的普通话：只数“从原文不算、因为听错才算”的
                a["m"] += 1
                a["mh"] += h and not g
                if h and not g:
                    notes.append(f"  听错带偏（{key[3]}）{r['id']} {r['text']} ｜ 听成 {r['hyp']}")
    return agg, notes


def summarize(agg):
    """写进整链路 summary.json 的 entry：{条件: {...}}，字段名固定（compare.py 按这些名字比）：
      intimate         亲密台词句数（x=0 的衔接句不算）
      intimate_gold    其中从原文（正确文字）能进成人语境的句数
      intimate_hyp     其中从录音（识别结果）能进的句数
      hyp_over_gold    从录音÷从原文，百分比（一位小数；从原文一句都进不了时为 null）
      normal_dlg / normal_dlg_adult        纯普通对话的句数 / 其中被判成人话的句数
      single / single_adult                真人单句的句数 / 其中被判成人话的句数
      normal_adult                         上面两项被判成人话的合计（普通台词被判成人话，不许上升）
      mixed_normal / mixed_drift           亲密对话里夹的普通话句数 / 其中从原文不算、因为听错才被判成人话的句数（只报不判）
    """
    out = {}
    for c in CONDS:
        a = agg.get(c)
        if not a:
            continue
        out[c] = dict(intimate=a["i"], intimate_gold=a["ig"], intimate_hyp=a["ih"],
                      hyp_over_gold=round(100 * a["ih"] / a["ig"], 1) if a["ig"] else None,
                      normal_dlg=a["n"], normal_dlg_adult=a["nh"], single=a["s"], single_adult=a["sh"],
                      normal_adult=a["nh"] + a["sh"], mixed_normal=a["m"], mixed_drift=a["mh"])
    return out


HEADER = ["| 语言 | 条件 | 亲密台词进入：从原文 | 从录音 | 从录音/从原文 | 纯普通对话被判成人话 | 真人单句被判成人话 | 亲密对话里的普通话因听错被带偏 |",
          "| --- | --- | --- | --- | --- | --- | --- | --- |"]


def table_rows(lang, agg):
    out = []
    for cond in CONDS:
        a = agg.get(cond)
        if not a:
            continue
        ratio = f"{a['ih'] / a['ig']:.0%}" if a["ig"] else "—"
        out.append(f"| {lang} | {COND_ZH[cond]} | {a['ig']}/{a['i']} | {a['ih']}/{a['i']} | {ratio} | {a['nh']}/{a['n']} | {a['sh']}/{a['s']} | {a['mh']}/{a['m']} |")
    return out


def main(argv):
    opt = lambda k, d=None: argv[argv.index(k) + 1] if k in argv else d  # noqa: E731
    d = Path(opt("--dir", "."))
    langs = (opt("--langs") or ",".join(de.FOCUS)).split(",")
    sets = {x for x in (opt("--sets") or "").split(",") if x}
    ft_langs = [l for l in langs if l in de.intimacy_ft.meta().get("langs", {})]
    if ft_langs and not os.environ.get("INTIMACY_CLI"):
        # D-013 第 3 项：原文的“看上下文的分”在 ft_cache.json 里有，识别结果没有、要现算；不设 INTIMACY_CLI 时录音一侧只剩字面分，
        # “从录音”被系统性算低（d011-synth3 英语干净：59% → 设了以后 87%），和手机上不一样
        print(f"注意：没设 INTIMACY_CLI / INTIMACY_MODELS_DIR，{','.join(ft_langs)} 的识别结果没有看上下文的分（手机上有），"
              "“从录音”会偏低；要和手机一致先按 tests/bench/intimacy_ft.py 开头的说明设好", file=sys.stderr)
    print("\n".join(HEADER))
    allnotes = []
    for lang in langs:
        res = run(lang, read_rows(d, lang), sets)
        if not res:
            continue
        agg, notes = res
        for line in table_rows(lang, agg):
            print(line)
        allnotes += [f"{lang}{n}" for n in notes]
    if "-v" in argv:
        print("\n".join(allnotes))


if __name__ == "__main__":
    main(sys.argv[1:])
