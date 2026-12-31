#!/usr/bin/env python3
"""测试集参考文字多模型核对（12-27 七种新语言建集时加；任何语言都能用）。

为什么：以往教训——测试集自带的参考文字本身会错（转存时文字和音频错位、YouTube 自动字幕、众包没复核），
拿错参考打分会选错模型。做法和 ref_clean.py 同一思路（几个互不相干的模型交叉比），但这一步在“建测试集”时做，
结果写回清单，之后所有测试直接按清单里的标记分栏，不用每次重算。

子命令：
  run    ：几个核对模型逐句识别（干净录音，整句送入，不切段；FLEURS 默认跳过），写明细 jsonl（格式同 hims_asr bench，
           ref_clean.py 可以直接读）
  apply  ：按明细给清单每句打标记，写回 manifest.jsonl：
             chk      = {模型: 和参考比的词错率}（统一写法 hims_asr.norm_text 后）
             ref_ok   = ok      至少 2 个不同模型和参考的词错率 ≤ OK_WER（参考可信，或至少说的就是这句）
                        ok1     只有 1 个模型和参考 ≤ OK_WER（菲律宾语、印尼语这类只有一个强核对模型的语言常见）
                        suspect 至少 2 个模型彼此一致（互相 ≤ OK_WER）但和参考都差 > BAD_WER（多半是参考错 / 错位）
                        hard    其余（模型之间也对不上：真难、吵、口音重，或参考错——只能留全集）
             main     = 进不进主表：人工转写的语料 ok、ok1、hard 都进（难句正是要测的）；弱参考语料（YouTube 字幕等，
                        WEAK_PREFIX）只有 ok、ok1 才进（参考至少和一个独立的强模型对得上）；suspect 一律不进主表（留在清单里，只归档不删）
  report ：各语料 ok/suspect/hard 比例和可疑例句（markdown）

局限（写进报告）：弱参考语料只收 ok 的句子，会偏容易，这几栏的数字偏乐观；核对模型以后也是候选时，
它在这些句子上天然占便宜，所以选型时这几栏只作参考，主要看人工转写的那几栏。

用法：
  python3 ref_check.py run   --data out/real --lang de --models /tmp/models --out chk-de.jsonl [--only parakeet,omni300,whisper]
  python3 ref_check.py apply --data out/real --lang de --detail chk-de.jsonl
  python3 ref_check.py report --data out/real --lang de --out-md ref-check-de.md
"""
import argparse
import collections
import io
import json
import os
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import hims_asr as H  # noqa: E402  统一写法和编辑距离用同一套

OK_WER = 0.30
BAD_WER = 0.50
# 弱参考语料：参考不是人工逐句转写的（YouTube 字幕、自动对齐）
WEAK_PREFIX = ("yodas", "callhome_")   # CallHome 转存的 transcription 一部分是机器重写的（和 original 对不上）

# 核对模型：名字 → (适用语言, 构造方式, 目录)
CHECKERS = {
    "parakeet": (("es", "pt", "fr", "de", "en", "ru", "it"), "tdt", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"),
    # Omnilingual 300M 对葡语等大语种偏弱（葡语访谈 7 成句子它错 30% 以上，把可信参考也拉成“难句”），
    # 有 Parakeet 的语言改用 Parakeet + Whisper 两个强模型核对
    "omni300": (("ar", "id", "tl", "lo", "hi", "ms", "th", "vi", "tr", "fa", "bn", "ur"), "omni",
                "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05"),
    "whisper": (None, "whisper", "sherpa-onnx-whisper-turbo"),
}
WHISPER_LANG = {"tl": "tl"}


def weak(corpus):
    return str(corpus).startswith(WEAK_PREFIX)


def build(name, lang, models: Path, threads):
    import sherpa_onnx as so
    _, kind, sub = CHECKERS[name]
    d = models / sub
    f = lambda pat: str(sorted(d.glob(pat))[0])  # noqa: E731
    if kind == "tdt":
        return so.OfflineRecognizer.from_transducer(encoder=f("encoder*.onnx"), decoder=f("decoder*.onnx"),
                                                    joiner=f("joiner*.onnx"), tokens=f("*tokens.txt"),
                                                    model_type="nemo_transducer", num_threads=threads)
    if kind == "omni":
        return so.OfflineRecognizer.from_omnilingual_asr_ctc(model=f("model*.onnx"), tokens=f("tokens.txt"), num_threads=threads)
    if kind == "whisper":
        enc = sorted(d.glob("*encoder.int8.onnx")) or sorted(d.glob("*encoder*.onnx"))
        dec = sorted(d.glob("*decoder.int8.onnx")) or sorted(d.glob("*decoder*.onnx"))
        return so.OfflineRecognizer.from_whisper(encoder=str(enc[0]), decoder=str(dec[0]), tokens=f("*tokens.txt"),
                                                 language=WHISPER_LANG.get(lang, lang), task="transcribe",
                                                 num_threads=threads, tail_paddings=-1)
    raise ValueError(kind)


def read_manifest(data: Path, lang):
    p = data / lang / "manifest.jsonl"
    return [json.loads(x) for x in open(p, encoding="utf-8")]


def cmd_run(a):
    import soundfile as sf
    data, models = Path(a.data), Path(a.models)
    rows = read_manifest(data, a.lang)
    done = set()
    if os.path.exists(a.out):
        for x in open(a.out, encoding="utf-8"):
            r = json.loads(x)
            if r.get("type") == "row":
                done.add((r["cand"], r["id"]))
    names = [n for n in (a.only.split(",") if a.only else CHECKERS) if CHECKERS[n][0] is None or a.lang in CHECKERS[n][0]]
    with open(a.out, "a", encoding="utf-8") as fo:
        for name in names:
            todo = [r for r in rows if (name, r["id"]) not in done and (a.include_fleurs or r["corpus"] != "fleurs")]
            if name == "whisper":   # 最慢（CPU 实时率约 0.3）：FLEURS 是专业校对过的不跑；--whisper-weak 时只跑弱参考语料
                todo = [r for r in todo if r["corpus"] != "fleurs" and (not a.whisper_weak or weak(r["corpus"]))]
            if not todo:
                continue
            t0 = time.time()
            rec = build(name, a.lang, models, a.threads)
            fo.write(json.dumps({"type": "meta", "cand": name, "src": CHECKERS[name][2], "load_s": round(time.time() - t0, 1)}) + "\n")
            print(f"== {a.lang} {name}：{len(todo)} 句", flush=True)
            tot_a = tot_t = 0.0
            for k, r in enumerate(todo):
                w, sr = sf.read(str(data / a.lang / r["wav"]), dtype="float32")
                if w.ndim > 1:
                    w = w.mean(axis=1)
                t1 = time.time()
                s = rec.create_stream()
                if name == "whisper":   # 教训：sherpa 的 Whisper 默认每秒音频最多 6 个词元，快语速句子会被截断
                    s.set_option("max_tokens_per_second", "15")   # 15 够正常快语速（同 hims_asr），再高复读时白耗 CPU
                    s.set_option("max_context_tokens", "-1")
                s.accept_waveform(sr, w)
                rec.decode_stream(s)
                dt = time.time() - t1
                tot_a += len(w) / sr
                tot_t += dt
                fo.write(json.dumps({"type": "row", "lang": a.lang, "cand": name, "id": r["id"], "corpus": r["corpus"],
                                     "style": r.get("style"), "text": r["text"], "hyp": s.result.text.strip(),
                                     "audio_s": round(len(w) / sr, 2), "asr_s": round(dt, 3), "cond": "clean",
                                     "dlg": r.get("dlg"), "t0": r.get("t0")}, ensure_ascii=False) + "\n")
                if k % 200 == 199:
                    fo.flush()
                    print(f"   {k + 1}/{len(todo)}  实时率 {tot_t / max(tot_a, 1e-6):.3f}", flush=True)
            del rec


def wer(ref, hyp, lang):
    rw, hw = H.norm_text(ref, lang).split(), H.norm_text(hyp, lang).split()
    if lang in H.CHAR_LANGS:
        rw, hw = list("".join(rw)), list("".join(hw))
    rw, hw = H.merge_compound(rw, hw), H.merge_compound(hw, rw)
    return sum(H.ops(rw, hw)) / max(len(rw), 1)


def classify(r, hyps, lang):
    chk = {k: round(wer(r["text"], h, lang), 3) for k, h in hyps.items()}
    good = [k for k, v in chk.items() if v <= OK_WER]
    if len(good) >= 2:
        ok = "ok"
    else:
        ks = list(hyps)
        pair = any(wer(hyps[x], hyps[y], lang) <= OK_WER and hyps[x].strip()
                   for i, x in enumerate(ks) for y in ks[i + 1:])
        ok = ("suspect" if pair and all(v > BAD_WER for v in chk.values())
              else "ok1" if good else "hard")
    main = ok in ("ok", "ok1") or (ok == "hard" and not weak(r["corpus"]))
    return chk, ok, main


def cmd_apply(a):
    data = Path(a.data)
    rows = read_manifest(data, a.lang)
    hyps = collections.defaultdict(dict)
    for x in open(a.detail, encoding="utf-8"):
        d = json.loads(x)
        if d.get("type") == "row" and d.get("lang") == a.lang:
            hyps[d["id"]][d["cand"]] = d["hyp"]
    n = collections.Counter()
    for r in rows:
        h = hyps.get(r["id"])
        if not h or len(h) < 2:
            if r.get("corpus") == "fleurs" and "ref_ok" not in r:
                r["main"] = True   # 专业校对过，不核对、直接进主表
            continue
        r["chk"], r["ref_ok"], r["main"] = classify(r, h, a.lang)
        n[r["ref_ok"]] += 1
    p = data / a.lang / "manifest.jsonl"
    with open(p, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print(a.lang, dict(n))


def cmd_report(a):
    data = Path(a.data)
    rows = read_manifest(data, a.lang)
    per = collections.defaultdict(collections.Counter)
    mins = collections.Counter()
    for r in rows:
        if "ref_ok" not in r:
            continue
        for key in ("_全部", r["corpus"]):
            per[key][r["ref_ok"]] += 1
            per[key]["main"] += bool(r["main"])
            per[key]["n"] += 1
        if r["main"]:
            mins[r["corpus"]] += r["dur"] / 60
    models = sorted({k for r in rows for k in r.get("chk", {})})
    md = [f"### {H.LANG_ZH.get(a.lang, a.lang)}（{a.lang}）参考文字核对", "",
          f"核对模型：{', '.join(models)}；ok = 至少 2 个模型和参考词错率 ≤ {int(OK_WER * 100)}%；"
          f"ok1 = 只有 1 个模型对得上；suspect = 模型彼此一致但和参考都差 > {int(BAD_WER * 100)}%（多半参考错）；hard = 其余。"
          "人工转写的语料 suspect 以外都进主表；弱参考语料只收 ok、ok1。FLEURS 是专业校对的，不核对、直接进主表。", "",
          "| 语料 | 句数 | ok | ok1 | hard | suspect | 进主表 | 主表分钟 | 参考 |", "|---|---|---|---|---|---|---|---|---|"]
    for cp in sorted(per, key=lambda c: (c != "_全部", c)):
        c = per[cp]
        md.append(f"| {cp} | {c['n']} | {c['ok']} | {c['ok1']} | {c['hard']} | {c['suspect']} | {c['main']} | "
                  f"{(sum(mins.values()) if cp == '_全部' else mins[cp]):.0f} | {'—' if cp == '_全部' else '弱' if weak(cp) else '人工'} |")
    sus = [r for r in rows if r.get("ref_ok") == "suspect"]
    if sus:
        md += ["", "参考可疑例句（前 8）：", "", "| 语料 | 参考 | 各模型词错 |", "|---|---|---|"]
        for r in sus[:8]:
            md.append(f"| {r['corpus']} | {r['text'][:80]} | {' '.join(f'{k} {v:.2f}' for k, v in r['chk'].items())} |")
    out = "\n".join(md) + "\n"
    if a.out_md:
        open(a.out_md, "w", encoding="utf-8").write(out)
    print(out)


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    q = sp.add_parser("run")
    q.add_argument("--data", required=True)
    q.add_argument("--lang", required=True)
    q.add_argument("--models", required=True)
    q.add_argument("--out", required=True)
    q.add_argument("--only", default="")
    q.add_argument("--include-fleurs", action="store_true", help="FLEURS 是专业转写校对过的，默认不核对（省 CPU）")
    q.add_argument("--whisper-weak", action="store_true", help="Whisper 只跑弱参考语料（已有另外两个模型核对的语言用）")
    q.add_argument("--threads", type=int, default=4)
    q = sp.add_parser("apply")
    q.add_argument("--data", required=True)
    q.add_argument("--lang", required=True)
    q.add_argument("--detail", required=True)
    q = sp.add_parser("report")
    q.add_argument("--data", required=True)
    q.add_argument("--lang", required=True)
    q.add_argument("--out-md", default="")
    a = ap.parse_args()
    {"run": cmd_run, "apply": cmd_apply, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
