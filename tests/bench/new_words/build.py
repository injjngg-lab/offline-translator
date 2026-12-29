"""从 tests/bench/new_words/src/<语言>.json（完整词条：写法、译法、普通说法、听错写法、例句）生成：
- app/src/main/assets/lexicon/new_words.json（App 和 tests/bench/new_words.py 读的精简版，不含例句）
- tests/new_words/cases.jsonl（新词翻译测试句：每条例句 × 每个要测的方向）
src/adult-<语言>.json 是成人向新词（adult: true，用户 12-22“只有打开亲密模式才用”）：App 只在亲密模式开着时用。
src/day-<语言>.json 是日常高频口语（称呼、吃的、店里的套话、外来语；D-001KO 起，韩语先做，别的语言照这个文件名加）。
src/phr2-<语言>.json、src/adult2-<语言>.json 是第二批（12-22 用户“远远不够”“热词，热短语，搭配等等”）：普通热短语/搭配、成人向。
用法：python3 tests/bench/new_words/build.py 版本号（版本号只增不减：App 有网时下载比自己新的版本）
"""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
LANGS = ["zh", "en", "vi", "th", "lo", "ja", "ko"]
KEEP = ["id", "src", "cat", "forms", "tr", "plain", "asr", "context", "exclude", "nofix", "adult", "sound", "scene", "acr", "sound_max", "asr_scene", "ph", "mis", "pl", "ph_mod", "ph_next"]


def main():
    ver = int(sys.argv[1])
    entries, cases = [], []
    seen_forms = {}
    ph = json.loads((HERE / "ph.json").read_text(encoding="utf-8")) if (HERE / "ph.json").exists() else {}
    pl = json.loads((HERE / "plain_pick.json").read_text(encoding="utf-8")) if (HERE / "plain_pick.json").exists() else {}
    # 删掉过的写法不许再加回同一条（用户 12-23“以前删掉的词也不会再被收回来”）；要换个意思收，另开一条带对的译文
    removed = {(r["src"], r["form"].lower(), r["id"]) for r in json.loads((HERE / "removed.json").read_text(encoding="utf-8"))}
    sys.path.insert(0, str(HERE.parent))
    import lexicon_removed
    xremoved = lexicon_removed.forms("new_words")   # D-009W 交叉评审删掉的写法：不认，但例句用例照留（R27）
    for lang, p in [(l, HERE / "src" / f"{pre}{l}.json") for pre in ("", "adult-", "phr2-", "adult2-", "adult3-", "adult4-", "adult5-", "adult6-", "vst2-", "day-") for l in LANGS]:
        if not p.exists():
            continue
        for e in json.loads(p.read_text(encoding="utf-8")):
            if e.get("drop"):
                continue
            for k in ("context", "exclude", "scene"):
                if e.get(k):
                    re.compile(e[k])
            ent = {k: e[k] for k in KEEP if e.get(k)}
            ent["forms"] = list(dict.fromkeys(f.lower() for f in e["forms"]))   # 同一条里大小写不同的写法并成一个
            ent["forms"] = [f for f in ent["forms"] if (lang, f) not in xremoved]
            if ent.get("asr"):   # 错写和本条写法一样的去掉（不然识别结果里写对的也会被“纠”成小写：FOMO→fomo、Swifties→swiftie）
                ent["asr"] = [a for a in ent["asr"] if a.lower() not in ent["forms"]]
                if not ent["asr"]:
                    del ent["asr"]
            for f in ent["forms"]:   # 去重：同一语言同一写法只能属于一条（新批次加词前先查已有的，见 new-words-expansion）
                k = (lang, f)
                assert (lang, f, e["id"]) not in removed, f"删掉过的写法又加回来了：{f}（{e['id']}，见 removed.json）"
                assert k not in seen_forms, f"写法重复：{k} 在 {seen_forms.get(k)} 和 {e['id']}"
                seen_forms[k] = e["id"]
            if ph.get(e["id"]):   # D-008W：译成这些语言时快模型用占位符（pick_ph.py 按实测定）
                ent["ph"] = ph[e["id"]]
            pls = [t for t in pl.get(e["id"], ()) if t not in ent.get("ph", ()) and ent.get("plain")]
            if pls:   # D-010W：译成这些语言时不用占位符的换成中文普通说法（pick_plain.py 按 API 盲评定）
                ent["pl"] = pls
            if ent["forms"]:
                entries.append(ent)
            tgts = [t for t in LANGS if t != lang and t in e["tr"]] if lang == "zh" else ["zh"]
            for i, x in enumerate(e["ex"]):   # cid：例句挪到拆出的新词条或换了位置时保留原用例编号（R27 用例不减）
                for t in tgts:
                    cases.append({"id": f"{x.get('cid') or e['id'] + '-' + str(i)}-{t}", "entry": e["id"], "src_lang": lang, "tgt_lang": t, "src": x["src"],
                                  "ref": x.get("ref", {}).get(t, ""), "want": [e["tr"][t]] + e.get("ok", {}).get(t, []), "adult": bool(e.get("adult"))})
            for i, x in enumerate(e.get("neg", [])):
                cases.append({"id": f"{e['id']}-neg{i}", "entry": e["id"], "src_lang": lang, "tgt_lang": "zh" if lang != "zh" else "en",
                              "src": x, "neg": True, "adult": bool(e.get("adult"))})
    # D-008W：英语名词类（译成中文用占位符的）自动补复数和连字符写法（ring light → ring lights、ring-light），别的词条已经占了、删掉过的不补
    for ent in entries:
        if ent["src"] != "en" or ent.get("adult") or "zh" not in ent.get("ph", ()):
            continue
        for f in list(ent["forms"]):
            last = f.split(" ")[-1]
            add = [f.replace(" ", "-")] if " " in f and "'" not in f else []
            if last.isascii() and last.isalpha() and len(last) > 3 and not last.endswith(("s", "x", "z", "ch", "sh", "y", "ed", "ing")):
                add += [f + "s"] + ([f.replace(" ", "-") + "s"] if " " in f and "'" not in f else [])
            for v in add:
                if ("en", v) not in seen_forms and ("en", v, ent["id"]) not in removed and ("en", v) not in xremoved:
                    seen_forms[("en", v)] = ent["id"]
                    ent["forms"].append(v)
    out = {"_comment": "新词表（R70，D-001W）：tests/bench/new_words/build.py 生成，别手改；改 src/<语言>.json。App: mt/NewWords.kt；对照 tests/bench/new_words.py。",
           "format": 1, "version": ver, "entries": entries}   # checked 由 tests/bench/lexicon_guard.py write 查过再写（D-009W）
    (ROOT / "app/src/main/assets/lexicon/new_words.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    d = ROOT / "tests/new_words"
    d.mkdir(exist_ok=True)
    (d / "cases.jsonl").write_text("".join(json.dumps(c, ensure_ascii=False) + "\n" for c in cases), encoding="utf-8")
    print(f"版本 {ver}：{len(entries)} 条，测试句 {len(cases)}")


main()
