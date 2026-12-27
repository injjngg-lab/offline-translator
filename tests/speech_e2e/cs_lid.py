"""D-011L J9：中英夹杂（说普通话时夹英文词）在“中文 + 英语”自动模式下会不会被判成英语。

数据：CS-Dialogue（BAAI/CS-Dialogue，104 小时普通话-英语夹杂自由对话，短段测试集 data/index/short_wav/test 的 text + wav.scp）。
做法和 App 一样：整段先过 SenseVoice（自动语种），按 pick_lang(code, text, zh, en) 判断这句是中文还是英语。
判成英语的句子在 App 里会交给英语模型识别（标准档 VoxNexus-en / 高质量档 Parakeet），中文部分就全丢了。

按参考文字分三类：zh（只有中文）、mix（中文为主夹英文词）、en（英文为主），每类分 clean / phone / noisy 报：
  判成中文的比例、SenseVoice 识别错误率（中文按字、英文按词，混合打分）。

  python3 cs_lid.py run --index <short_wav/test 目录> --wavs <解开的音频根目录> --models models --n 600 --out cs-lid.jsonl
  python3 cs_lid.py report cs-lid.jsonl > cs-lid.md
"""
import argparse
import collections
import json
import os
import random
import re
import sys
import time
import unicodedata
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

HAN = re.compile(r"[\u4e00-\u9fff]")
ENW = re.compile(r"[A-Za-z][A-Za-z']*")


TAGS = re.compile(r"<[^>]*>|\*\*|\[[^\]]*\]")   # 参考里的 <FIL/> <SPK/>（语气词、杂音）和 **（听不清）不算字


def kind_of(text):
    text = TAGS.sub(" ", text)
    if len(HAN.findall(text)) + len(ENW.findall(text)) <= 2:
        return "short"   # 嗯/哦/对/OK 这类短应答单独算（全是语气词，判成哪边都没多大关系）
    han, en = len(HAN.findall(text)), len(ENW.findall(text))
    if en == 0:
        return "zh"
    if han == 0 or en >= han:   # 一个英文词大约顶两三个汉字，英文词数 ≥ 汉字数就是英文为主
        return "en"
    return "mix"


def tokens(s):
    """混合打分：汉字一个一个算，英文按词算（大小写、标点不计）"""
    s = unicodedata.normalize("NFKC", TAGS.sub(" ", s or "")).lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    return re.findall(r"[\u4e00-\u9fff]|[a-z0-9']+", s)


def read_kv(p):
    out = {}
    for line in open(p, encoding="utf-8"):
        k, _, v = line.rstrip("\n").partition(" ")
        if k:
            out[k] = v.strip()
    return out


def cmd_run(a):
    import acoustics
    import app_chain as ac
    from e2e_bench import edit_ops, read_wav
    texts, scp = read_kv(Path(a.index) / "text"), read_kv(Path(a.index) / "wav.scp")
    wavs = Path(a.wavs)
    have = {p.name: p for p in wavs.rglob("*.wav")}
    keys = [k for k in texts if k in scp and Path(scp[k]).name in have]
    print(f"测试集 {len(texts)} 句，音频在手 {len(keys)} 句", flush=True)
    rng = random.Random(20261219)
    by = collections.defaultdict(list)
    for k in keys:
        by[kind_of(texts[k])].append(k)
    print({k: len(v) for k, v in by.items()}, flush=True)
    # 夹杂句是重点：mix 取一半，zh / en 各四分之一（不够就全取）
    quota = {"mix": a.n // 2, "zh": a.n // 4, "en": a.n // 4}
    pick = [k for kd, q in quota.items() for k in rng.sample(by[kd], min(q, len(by[kd])))]
    sv = ac.build_recognizer(Path(a.models) / ac.M_SENSEVOICE, "zh", a.threads, lid=True)
    pool = [read_wav(have[Path(scp[k]).name]) for k in rng.sample(keys, min(40, len(keys)))]
    fo = open(a.out, "w", encoding="utf-8")
    t0 = time.time()
    for i, k in enumerate(pick):
        wav = read_wav(have[Path(scp[k]).name])
        ref = texts[k]
        for cond in a.conds.split(","):
            x, _ = acoustics.apply_meta(wav, cond, k, pool)
            txt, code = ac.decode(sv, x)
            picked = ac.pick_lang(code, txt, "zh", "en")
            r, h = tokens(ref), tokens(txt)
            de, ins, sub = edit_ops(r, h) if r else (0, len(h), 0)
            fo.write(json.dumps(dict(id=k, kind=kind_of(ref), cond=cond, ref=ref, hyp=txt, code=code, picked=picked,
                                     n=len(r), err=de + ins + sub), ensure_ascii=False) + "\n")
        if (i + 1) % 100 == 0:
            print(f"  {i + 1}/{len(pick)} {time.time() - t0:.0f}s", flush=True)
    fo.close()


def cmd_native(a):
    """对照：英语母语者的真人录音（speech-e2e 的 real-en，非朗读）在“中文 + 英语”自动模式下被判成中文的比例，
    看“SenseVoice 说英语但文字里有汉字就改判中文”这类规则会不会把外国人的话错当成中文。"""
    import acoustics
    import app_chain as ac
    from e2e_bench import load_items, read_wav
    items = [x for x in load_items(Path(a.data), "en", 0) if x["source"] == "real" and x.get("style") != "read"]
    rng = random.Random(20261219)
    pick = rng.sample(items, min(a.n, len(items)))
    sv = ac.build_recognizer(Path(a.models) / ac.M_SENSEVOICE, "zh", a.threads, lid=True)
    pool = [read_wav(x["wav_path"]) for x in pick[:40]]
    with open(a.out, "w", encoding="utf-8") as fo:
        for it in pick:
            wav = read_wav(it["wav_path"])
            for cond in a.conds.split(","):
                x, _ = acoustics.apply_meta(wav, cond, it["id"], pool)
                txt, code = ac.decode(sv, x)
                fo.write(json.dumps(dict(id=it["id"], kind="native_en", corpus=it.get("corpus"), cond=cond, ref=it["text"], hyp=txt, code=code,
                                         picked=ac.pick_lang(code, txt, "zh", "en"), n=0, err=0), ensure_ascii=False) + "\n")


def cmd_report(a):
    rows = [json.loads(l) for p in a.inputs for l in open(p, encoding="utf-8")]
    for r in rows:   # 按现在的规则重新分类、重算错误率（旧结果里 <FIL/> 被当成英文词）
        from e2e_bench import edit_ops
        if r["kind"] == "native_en":
            continue
        r["kind"] = kind_of(r["ref"])
        rt, ht = tokens(r["ref"]), tokens(r["hyp"])
        r["n"], r["err"] = len(rt), (sum(edit_ops(rt, ht)) if rt else len(ht))
    L = ["# 中英夹杂在“中文 + 英语”自动模式下的语种判断（CS-Dialogue 测试集，SenseVoice + App pick_lang）", "",
         "每格 = 判成中文的比例 %（句数）· SenseVoice 混合错误率 %（汉字按字、英文按词）。",
         "native_en = 英语母语者真人录音（对照，判成中文就是错）；zh = 只有中文，mix = 中文为主夹英文词（重点），en = 英文为主（判成英语才对），short = 两个字/词以内的应答（嗯、哦、对、OK）。", "",
         "| 类别 | clean | phone | noisy |", "|---|---|---|---|"]
    out = {}
    for kd in ("zh", "mix", "en", "short", "native_en"):
        cells = []
        for c in ("clean", "phone", "noisy"):
            x = [r for r in rows if r["kind"] == kd and r["cond"] == c]
            if not x:
                cells.append("—")
                continue
            zh = 100 * sum(r["picked"] == "zh" for r in x) / len(x)
            er = 100 * sum(r["err"] for r in x) / max(1, sum(r["n"] for r in x))
            cells.append(f"{zh:.1f}（{len(x)}）· {er:.1f}")
            out.setdefault(kd, {})[c] = dict(zh=round(zh, 1), err=round(er, 1), n=len(x))
        L.append(f"| {kd} | " + " | ".join(cells) + " |")
    L += ["", "## 中文为主却判成英语的例子（clean / phone）", ""]
    bad = [r for r in rows if r["kind"] == "mix" and r["picked"] == "en" and r["cond"] in ("clean", "phone")][:20]
    L += [f"- [{r['cond']}] {r['ref']} → {r['code']} {r['hyp']}" for r in bad] or ["（没有）"]
    tags = collections.Counter((r["kind"], r["code"]) for r in rows if r["cond"] == "clean")
    L += ["", "## SenseVoice 标签分布（clean）", "", ", ".join(f"{k[0]}:{k[1]} {v}" for k, v in sorted(tags.items()))]
    print("\n".join(L))
    if a.json:
        json.dump(out, open(a.json, "w"), ensure_ascii=False, indent=1)


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    r = sp.add_parser("run")
    r.add_argument("--index", required=True)
    r.add_argument("--wavs", required=True)
    r.add_argument("--models", required=True)
    r.add_argument("--n", type=int, default=600)
    r.add_argument("--conds", default="clean,phone,noisy")
    r.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    r.add_argument("--out", required=True)
    nv = sp.add_parser("native")
    nv.add_argument("--data", required=True)
    nv.add_argument("--models", required=True)
    nv.add_argument("--n", type=int, default=500)
    nv.add_argument("--conds", default="clean,phone,noisy")
    nv.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    nv.add_argument("--out", required=True)
    s = sp.add_parser("report")
    s.add_argument("--json")
    s.add_argument("inputs", nargs="+")
    a = p.parse_args()
    {"run": cmd_run, "native": cmd_native, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
