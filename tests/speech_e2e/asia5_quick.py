#!/usr/bin/env python3
"""越/泰/日/韩/老挝识别选型用的固定快测集（D-001Y）：日常说话 + 带口音的真人录音（口音单列，方言不算）。

从已有的 real-{lang}、conv-{lang}（release speech-e2e）里按语料固定抽样，再加两种新来源的口音录音，写成
hims_asr.py bench --data 能吃的目录 <out>/real/<lang>/{manifest.jsonl,wav/}。口音语料名一律以 acc_ 开头，打分时单独一栏。
同一套句子给所有候选用（hims_asr.py 的 --limit 抽样不嵌套，所以这里先定死子集，bench 时用 --limit 0）。

口音来源：
  acc_cv      Common Voice 22（说话人自己填了口音；朗读标准语；--cv 目录放 sel-<lang>.json 和 acc-<lang>/raw/*.mp3）
  acc_vimd    ViMD 越南 63 省里抽的 20 省（自由说话）
  acc_lsvsc   LSVSC 越南语中部/南部/西原口音（朗读）
  acc_thesis  老挝语论文语料的南部/北部口音（现用模型可能训练时见过，单看）
  acc_kr      KoASRBench 全罗/庆尚说话人，只留用标准语说的句子（带方言词尾的不要，济州不要）
不收：泰语呵叻话、伊森话（是方言不是口音）。

用法：python3 tests/speech_e2e/asia5_quick.py --src 数据目录 --cv-sel 选句目录 --kr KoASRBench.parquet... --out 输出目录
"""
import argparse
import io
import json
import random
import re
from pathlib import Path

SR = 16000
# 语料 → 抽多少句（日常说话为主，朗读只留一点当参照）
PLAN = {
    "vi": {"gigaspeech2": 60, "bud500": 50, "vietmed": 20, "fpt_fosd": 20, "fleurs": 20},
    "th": {"lotusdis": 60, "lotusdis_val": 60, "nexdata_th": 70, "commonvoice": 30, "thai_elderly": 20, "fleurs": 20},
    "ja": {"magichub_ja": 80, "callhome_ja": 40, "anime_sfw": 40, "reazonspeech": 40, "commonvoice": 30, "fleurs": 15},
    "ko": {"magichub_ko": 80, "ksponspeech_clean": 60, "ksponspeech_other": 60, "commonvoice": 30, "fleurs": 15},
    "lo": {"yodas3_lo": 90, "lao_stt": 90, "shunya_lo": 30, "fleurs": 40},
}
ACC_MAX, ACC_PER_SPK = 140, 12
# --full：过了快测的语言再测一遍的大集。同样按语料抽，去掉快测里已有的句子（两次互不重叠，相当于换一批考题）；
# yodas3_lo 九成句子文字和录音对不上，不进大集
FULL = {
    "ko": {"magichub_ko": 250, "ksponspeech_clean": 150, "ksponspeech_other": 150, "commonvoice": 60, "zeroth": 80, "fleurs": 60},
    "lo": {"lao_stt": 110, "shunya_lo": 200, "fleurs": 250},
}
# 韩语方言词尾/词汇：出现就不要（只要口音，不要方言）
KO_DIALECT = re.compile(r"응께|항께|당께|랑께|잉[\s.,?]|잉$|겄|부러|혔|허고|허는|아따|시방|거시기|긍께|카노|카이|카데|캤|데이[\s.,?]|데이$|"
                        r"마[\s]*이다|아이가|맞나|머라|가꼬|갖꼬|~|쫌|자녀|거 같애")


def pick(rows, n, seed):
    rows = sorted((r for r in rows if 1.0 <= (r.get("dur") or 0) <= 20 and len(re.sub(r"\W", "", r["text"])) >= 4), key=lambda r: r["id"])
    return random.Random(seed).sample(rows, min(n, len(rows)))


def cap_speakers(rows, spk, seed, n=ACC_MAX, per=ACC_PER_SPK):
    rows = sorted(rows, key=lambda r: json.dumps(r, ensure_ascii=False, sort_keys=True, default=lambda b: ""))
    random.Random(seed).shuffle(rows)
    cnt, out = {}, []
    for r in rows:
        if len(out) >= n:
            break
        s = spk(r)
        if cnt.get(s, 0) < per:
            cnt[s] = cnt.get(s, 0) + 1
            out.append(r)
    return out


def load16k(src):
    import numpy as np
    import soundfile as sf
    from scipy.signal import resample_poly
    x, sr = sf.read(src, dtype="float32")
    if x.ndim > 1:
        x = x.mean(1)
    if sr != SR:
        g = int(np.gcd(sr, SR))
        x = resample_poly(x, SR // g, sr // g).astype("float32")
    return x


def write(root, out, lang):
    with open(root / "manifest.jsonl", "w", encoding="utf-8") as fo:
        fo.writelines(json.dumps(x, ensure_ascii=False) + "\n" for x in out)
    acc = [x for x in out if x["corpus"].startswith("acc_")]
    n = {}
    for x in out:
        n[x["corpus"]] = n.get(x["corpus"], 0) + 1
    print(f"{lang}：{len(out)} 句 {sum(x['dur'] for x in out) / 60:.0f} 分钟，其中口音 {len(acc)} 句；{n}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", required=True)
    ap.add_argument("--cv-sel", required=True)
    ap.add_argument("--kr", nargs="*", default=[])
    ap.add_argument("--out", required=True)
    ap.add_argument("--langs", default="vi,th,ja,ko,lo")
    ap.add_argument("--full", action="store_true", help="大集：不含快测句子，也不含口音录音（口音已在快测里全用上）")
    a = ap.parse_args()
    import soundfile as sf
    src = Path(a.src)
    for lang in a.langs.split(","):
        root = Path(a.out) / "real" / lang
        (root / "wav").mkdir(parents=True, exist_ok=True)
        pool = {}
        for kind in ("real", "conv"):
            d = src / f"{kind}-{lang}" / lang
            for l in open(d / "manifest.jsonl", encoding="utf-8"):
                r = json.loads(l)
                r["_wav"] = d / r["wav"]
                pool.setdefault(r["corpus"], []).append(r)
        out = []

        def add(r, wav, corpus=None, **kw):
            x = load16k(wav)
            if not 0.8 <= len(x) / SR <= 21:
                return
            i = kw.get("id") or r["id"]
            sf.write(root / f"wav/{i}.wav", x, SR, subtype="PCM_16")
            out.append(dict(id=i, lang=lang, corpus=corpus or r["corpus"], style=kw.get("style") or r.get("style"), text=r["text"],
                            zh=r.get("zh") or "", en=r.get("en") or "", dur=round(len(x) / SR, 2), wav=f"wav/{i}.wav",
                            accent=kw.get("accent") or r.get("accent") or "", speaker=kw.get("speaker") or r.get("speaker") or ""))

        for c, n in PLAN[lang].items():
            quick = pick(pool.get(c, []), n, 1224)
            for r in quick if not a.full else []:
                add(r, r["_wav"])
            used = {r["id"] for r in quick}
            pool[c] = [r for r in pool.get(c, []) if r["id"] not in used]
        if a.full:
            for c, n in FULL[lang].items():
                for r in pick(pool.get(c, []), n, 1225):
                    add(r, r["_wav"])
            write(root, out, lang)
            continue
        if lang == "vi":
            for r in pick(pool["vimd"], 60, 1224):
                add(r, r["_wav"], "acc_vimd")
            south = [r for r in pool["lsvsc"] if re.match("central|southern|highland", r.get("accent") or "")]
            for r in pick(south, 60, 1224):
                add(r, r["_wav"], "acc_lsvsc")
        if lang == "lo":
            for r in pick([r for r in pool["lao_thesis"] if r.get("accent") in ("Southern", "Northern")], 60, 1224):
                add(r, r["_wav"], "acc_thesis")
        raw = src / f"acc-{lang}" / "raw"
        sel = [r for r in json.load(open(Path(a.cv_sel) / f"sel-{lang}.json", encoding="utf-8")) if (raw / r["path"]).exists()]
        for r in cap_speakers(sel, lambda r: r["spk"], 1224):
            add(r, raw / r["path"], "acc_cv", id=f"{lang}-acc_cv-" + re.sub(r"\D", "", r["path"]), style="read", accent=r["accent"], speaker=r["spk"])
        if lang == "ko" and a.kr:
            import pyarrow.parquet as pq
            rows = []
            for f in a.kr:
                rows += [r for r in pq.read_table(f).to_pylist()
                         if "jeju" not in r["id"] and 2.5 <= r["duration_s"] <= 15 and len(r["text"]) >= 10 and not KO_DIALECT.search(r["text"])]
            for r in cap_speakers(rows, lambda r: r["id"], 1224, 90):
                add(dict(id=r["id"], text=r["text"]), io.BytesIO(r["audio_bytes"]), "acc_kr", id="ko-acc_kr-" + re.sub(r"\W", "_", r["id"]),
                    style="conversational", accent="경상도" if "gyeongsang" in r["id"] else "전라도")
        write(root, out, lang)


if __name__ == "__main__":
    main()
