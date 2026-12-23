"""D-021：VoxNexus-MT 成人说法微调的训练语料（本机生成，结果 tests/kaggle/vnx/train.jsonl.gz、val.jsonl.gz）。

来源（盲测 heldout/heldout2/heldout3、普通盲测 normal3、安全类 safety、成人对话开发集 cases_* 一概不用，评测要用它们）：
  1. 台词里人写的译文（中→外只用中文是原文或人写对照的）（tests/speech_e2e/scripts、tests/asian4/scripts 的 intimate/date/daily 等）：按对话 id 哈希，15% 留做验证
  2. 老师译文：现用 App 成人路径（混元 1.8B + 成人术语表 + 分段，tests/adult_dialogue/eval.py 的 app_hot）翻
     tests/speech_e2e/scripts_train（英语成人训练台词）和台词集里的中文成人句（中→英/中→泰）
只出 App 用 VoxNexus 的方向：en-zh、zh-en、zh-th、vi-zh（D-021 第一版）。
用法：python3 tests/kaggle/vnx/make_data.py build-host/mt_cli /tmp/mdl/m.gguf   （--refilter：只重新过滤）
和评测集（盲测、安全类、开发集）原文相同的句子（去标点、不分大小写）一律丢掉。
"""
import gzip, hashlib, json, re, sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tests" / "adult_dialogue"))
import eval as E  # noqa: E402

# mt_cli 偶尔吐出半个多字节字符（截断处），eval.run 按严格 UTF-8 解码会整批报错：这里改成坏字节替换
_run = E.subprocess.run
E.subprocess.run = lambda *a, **k: _run(*a, **({**k, "errors": "replace"} if k.get("text") else k))

DIRS = {("en", "zh"), ("zh", "en"), ("zh", "th"), ("vi", "zh")}
OUT = Path(__file__).resolve().parent


def norm(t):
    return re.sub(r"[\W_]+", "", t.lower())


def eval_sources():
    """评测要用的原文（盲测、安全类、成人对话开发集），训练语料里出现同一句（去标点、不分大小写）就丢掉"""
    out = set()
    d = ROOT / "tests" / "adult_dialogue"
    for f in list(d.glob("cases_*.jsonl")) + list((d / "heldout").glob("*.jsonl")) + list((d / "heldout2").glob("*.jsonl")) + list((d / "safety").glob("*.jsonl")) + \
            list((d / "heldout3").glob("*.jsonl")) + list((d / "normal3").glob("*.jsonl")) + \
            list((ROOT / "tests" / "mt_big").glob("**/*.jsonl")):   # D-022：大规模盲测（R53）
        for l in f.read_text(encoding="utf-8").splitlines():
            if l.strip():
                out.add(norm(json.loads(l)["src"]))
    return out


def write(pairs):
    ev = eval_sources()
    keep = [p for p in pairs if norm(p["src"]) not in ev and norm(p["tgt"]) not in ev]
    print("和评测集原文重合、丢掉", len(pairs) - len(keep))
    import collections
    for split in ("train", "val"):
        rows = [p for p in keep if p["split"] == split]
        with gzip.open(OUT / f"{split}.jsonl.gz", "wt", encoding="utf-8") as f:
            for p in rows:
                f.write(json.dumps(p, ensure_ascii=False) + "\n")
        print(split, len(rows), collections.Counter((p["s"], p["t"], p["cat"] == "intimate", p["from_"]) for p in rows).most_common())


def is_val(dlg):
    return int(hashlib.md5(dlg.encode()).hexdigest(), 16) % 100 < 15


def load(d, lang):
    f = ROOT / "tests" / d / f"{lang}.jsonl"
    return [json.loads(l) for l in f.read_text(encoding="utf-8").splitlines() if l.strip()] if f.exists() else []


def main():
    if sys.argv[1] == "--refilter":   # 只重新过滤已生成的语料（不重跑老师）
        write([json.loads(l) for sp in ("train", "val") for l in gzip.open(OUT / f"{sp}.jsonl.gz", "rt", encoding="utf-8")])
        return
    cli, model = sys.argv[1], sys.argv[2]
    pairs, teach = [], []
    for lang in ("en", "vi", "th"):
        for r in load("speech_e2e/scripts", lang) + load("asian4/scripts", lang):
            if not r.get("zh") or not r.get("text"):
                continue
            split = "val" if is_val(r["dlg"]) else "train"
            # 外语台词：外→中两个语种都能用；中→外只有越/泰的中文是人写的对照（英语台词的中文只用于英→中，同 mt_fleurs only=2zh）
            if (lang, "zh") in DIRS:
                pairs.append(dict(src=r["text"], tgt=r["zh"], s=lang, t="zh", cat=r.get("cat"), dlg=r["dlg"], from_="human", split=split))
            if ("zh", lang) in DIRS and lang != "en":
                pairs.append(dict(src=r["zh"], tgt=r["text"], s="zh", t=lang, cat=r.get("cat"), dlg=r["dlg"], from_="human", split=split))
            if lang == "en" and r.get("cat") == "intimate" and split == "train":
                teach.append(dict(src=r["zh"], s="zh", t="th", cat="intimate", dlg=r["dlg"]))
    for r in load("speech_e2e/scripts", "zh"):
        split = "val" if is_val(r["dlg"]) else "train"
        if r.get("en"):
            pairs.append(dict(src=r["text"], tgt=r["en"], s="zh", t="en", cat=r.get("cat"), dlg=r["dlg"], from_="human", split=split))
        if r.get("cat") == "intimate" and split == "train":
            teach.append(dict(src=r["text"], s="zh", t="th", cat="intimate", dlg=r["dlg"]))
    for r in load("speech_e2e/scripts_train", "en"):
        if r.get("cat") == "intimate":
            teach.append(dict(src=r["text"], s="en", t="zh", cat="intimate", dlg=r["dlg"]))
    # 老师：App 成人路径（adult=True，分段、术语表），逐句
    cases = [dict(src=t["src"], src_lang=t["s"], tgt_lang=t["t"]) for t in teach]
    outs = E.run(cli, model, 4, "app_hot", cases) if cases else []
    for t, o in zip(teach, outs):
        out = o["out"].strip()
        if out and out != t["src"].strip():
            pairs.append(dict(src=t["src"], tgt=out, s=t["s"], t=t["t"], cat=t["cat"], dlg=t["dlg"], from_="teacher-1.8b-glossary", split="train"))
    write(pairs)

if __name__ == "__main__":
    main()
