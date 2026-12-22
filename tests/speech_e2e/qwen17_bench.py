"""D-001Q（同类差距调研 C3）：Qwen3-ASR-1.7B 和 0.6B 同条件比中英识别，按 App 方式切段，量准确率和 CPU 实时率。

为什么：普通话高质量档现在是 Qwen3-ASR 0.6B（sherpa int8），官方报告 1.7B 在极端噪声集 16.2% vs 0.6B 17.9%，
WenetSpeech 会议 5.88；云端顶尖对话榜（RW-Voice-EQ）英语最好的也是 1.7B。sherpa 还没有 1.7B 的包，
所以先用官方 qwen-asr（transformers，CPU float32）把两个尺寸放在同一个运行时里比（R38 公平：同运行时、同线程），
1.7B 明显好再做手机格式导出（sherpa 导出脚本 / int8）。

数据和声学条件与整链路完全一样（acoustics 按句子 id 定随机种子，同一句同一条件的录音逐样本相同），
所以结果能按 (id, cond) 和 speech-e2e 明细对上，直接和 App 现用模型逐句比。

  bench ：python3 qwen17_bench.py bench --lang zh --data data --vad silero_vad.onnx --shard 1/6 --out q-zh-1.jsonl
  report：python3 qwen17_bench.py report --out-dir rep q-*.jsonl [--e2e detail-asr.jsonl ...]
"""
import argparse
import collections
import json
import os
import random
import sys
import time
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import app_chain as ac  # noqa: E402
import e2e_bench as eb  # noqa: E402
import fair_norm  # noqa: E402

SR = 16000
MODELS = {"q06": "Qwen/Qwen3-ASR-0.6B", "q17": "Qwen/Qwen3-ASR-1.7B", "q06auto": "Qwen/Qwen3-ASR-0.6B"}
# 拆 App 高质量档和 float32 0.6B 的差距（d001q-q17：同一批句子 中文真人干净 10.2 vs 6.8）：
#   q06auto = float32 但不指定语言（App 的 sherpa 包也不指定）；s06i8 = App 用的 sherpa int8 包本身（同一套切段）。
#   q06auto≈s06i8 → 差在没指定语言；q06auto≈q06 而 s06i8 差 → 差在 int8 量化/sherpa 实现。
SHERPA = {"s06i8": "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"}
# C2 识别带上下文（D-001Q 下一步）：*ctx = 同一段对话前两句的文字当上下文（qwen-asr 的 context / sherpa 的 hotwords）。
#   用参考文字是上限（App 里是前两句的识别结果，九成左右是对的）；只在有对话编号的合成台词上有上下文，其余句子上下文为空。
CTX_MODELS = {"q06ctx": "q06", "s06i8ctx": "s06i8", "q17ctx": "q17"}
LANG_NAME = {"zh": "Chinese", "en": "English"}


def pick_items(data, lang, per_corpus, n_synth, seed=20261222):
    items = eb.load_items(Path(data), lang)
    rng = random.Random(seed)
    by = collections.defaultdict(list)
    for x in items:
        by[x["group"]].append(x)
    out = []
    for g, xs in sorted(by.items()):
        xs = sorted(xs, key=lambda x: x["id"])
        rng.shuffle(xs)
        out += xs[: per_corpus if g.startswith("real:") else max(1, n_synth * len(xs) // max(1, sum(len(v) for k, v in by.items() if k.startswith("synth:"))))]
    return out


def cmd_bench(a):
    import torch
    import acoustics
    from qwen_asr import Qwen3ASRModel
    torch.set_num_threads(a.threads)
    lang = a.lang
    items = [x for x in pick_items(a.data, lang, a.per_corpus, a.synth) if eb.in_shard(x["id"], a.shard)
             and (not a.only_dialog or x.get("dlg"))]
    real_paths = [x["wav_path"] for x in eb.load_items(Path(a.data), lang) if x["source"] == "real"]
    pool = [eb.read_wav(p) for p in random.Random(7).sample(real_paths, min(40, len(real_paths)))]   # 同 e2e_bench
    conds = a.conds.split(",")
    # 对话上文：同一 dlg 里按轮次排，取前两句（@n/@f 等变体是同一句，只算一次）
    turns = collections.defaultdict(dict)
    for x in eb.load_items(Path(a.data), lang):
        if x.get("dlg"):
            base = x["id"].split("@")[0]
            try:
                k = int(base.rsplit("-", 1)[1])
            except (IndexError, ValueError):
                continue
            turns[x["dlg"]][k] = x["text"]

    def context_of(it):
        if not it.get("dlg"):
            return ""
        try:
            k = int(it["id"].split("@")[0].rsplit("-", 1)[1])
        except (IndexError, ValueError):
            return ""
        prev = [turns[it["dlg"]][j] for j in sorted(turns[it["dlg"]]) if j < k][-2:]
        return " ".join(prev)
    # 先切段（两个模型用同一批段）
    clips = []
    for it in items:
        wav = eb.read_wav(it["wav_path"])
        for c in conds:
            x, meta = acoustics.apply_meta(wav, c, it["id"], pool)
            segs = ac.vad_segments(x, a.vad)
            segs = ac.loudness_gate(segs) if ac.GATE_ON else segs
            clips.append((it, c, meta, segs))
    print(f"{lang} 分片 {a.shard}：{len(items)} 句 × {conds} = {len(clips)} 段录音", flush=True)
    fo = open(a.out, "w", encoding="utf-8")
    for tag in a.models.split(","):
        t0 = time.time()
        base_tag = CTX_MODELS.get(tag, tag)
        use_ctx = tag in CTX_MODELS
        if base_tag in SHERPA:
            rec0 = ac.build_recognizer(Path(a.sherpa_dir) / SHERPA[base_tag], lang, threads=a.threads)
            cache = {"": rec0}

            def rec_for(hw):
                # sherpa 的 Qwen3 不支持每条流单独给热词（“Only transducer models support contextual biasing”），
                # 只能建识别器时给 → 上文变了就重建一次（加载约 3 秒，只缓存最近一个）
                if hw not in cache:
                    import sherpa_onnx as so
                    d = Path(a.sherpa_dir) / SHERPA[base_tag]
                    tz = ac._f(d, "*tokenizer*.json", required=False) or ac._f(d, "*vocab.json")
                    for k in [k for k in cache if k]:
                        del cache[k]
                    cache[hw] = so.OfflineRecognizer.from_qwen3_asr(
                        conv_frontend=ac._f(d, "*conv*frontend*.onnx"), encoder=ac._f(d, "*encoder*.onnx"),
                        decoder=ac._f(d, "*decoder*.onnx"), tokenizer=str(Path(tz).parent), num_threads=a.threads, hotwords=hw)
                return cache[hw]

            def run(s, ctx=""):
                # 热词按英文逗号分隔：把上文按标点切成短语
                hw = ",".join(w for w in __import__("re").split(r"[，。！？、,.!?;；：:\s]+", ctx) if w)[:400] if ctx else ""
                return ac.decode(rec_for(hw), s)[0]
        else:
            m = Qwen3ASRModel.from_pretrained(MODELS[base_tag], dtype=torch.float32, device_map="cpu", max_inference_batch_size=1, max_new_tokens=256)
            ln = None if base_tag.endswith("auto") else LANG_NAME[lang]

            def run(s, ctx="", m=m, ln=ln):
                return m.transcribe(audio=(s, SR), context=ctx, language=ln)[0].text
        print(f"加载 {tag} {time.time() - t0:.0f}s", flush=True)
        tot_a = tot_t = 0.0
        for k, (it, c, meta, segs) in enumerate(clips):
            texts, dt = [], 0.0
            for s in segs:
                ts = time.time()
                txt = run(s, context_of(it) if use_ctx else "")
                dt += time.time() - ts
                texts.append(ac.post(txt or "", lang, ac.M_QWEN3_ASR))
            hyp = ac.join_recognized(texts, lang) if texts else ""
            au = sum(len(s) for s in segs) / SR
            tot_a, tot_t = tot_a + au, tot_t + dt
            row = {kk: it.get(kk) for kk in ("id", "lang", "source", "group", "corpus", "text")}
            row.update(meta)
            row.update(cond=c, model=tag, hyp=hyp, audio_s=round(au, 2), asr_s=round(dt, 3))
            fo.write(json.dumps(row, ensure_ascii=False) + "\n")
            if (k + 1) % 50 == 0:
                fo.flush()
                print(f"  {tag} [{k + 1}/{len(clips)}] 实时率 {tot_t / max(tot_a, 1e-9):.3f}", flush=True)
        print(f"{tag} 完：实时率 {tot_t / max(tot_a, 1e-9):.3f}（{a.threads} 线程 CPU）", flush=True)
        m = rec = run = None
    fo.close()


def err(rows, lang, fair):
    e = n = 0
    for r in rows:
        if fair:
            rt, ht = fair_norm.fair_tokens(r["text"], lang, True, eb.norm_tokens), fair_norm.fair_tokens(r["hyp"], lang, False, eb.norm_tokens)
        else:
            rt, ht = eb.norm_tokens(r["text"], lang), eb.norm_tokens(r["hyp"], lang)
        d, i, s = eb.edit_ops(rt, ht)
        e, n = e + d + i + s, n + len(rt)
    return round(100 * e / max(n, 1), 1)


def cmd_report(a):
    rows = [r for f in a.inputs for r in eb.read_jsonl(f)]
    # App 现用模型（speech-e2e 明细，标准档/高质量档）按 (id, cond) 对上同一批句子
    app = {}
    for f in a.e2e or []:
        for r in eb.read_jsonl(f):
            app[(r["id"], r["cond"], r["tier"])] = r
    out = Path(a.out_dir)
    out.mkdir(parents=True, exist_ok=True)
    L = ["# Qwen3-ASR 1.7B vs 0.6B（同运行时 qwen-asr / CPU float32），中英，按 App 方式切段", "",
         "两个数 = 原口径 / 业界口径（fair_norm.py）。App 列 = 同一批句子在整链路里 App 现用模型的结果（标准档 / 高质量档）；给了 App 明细时每列都只算 App 两档都有的句子。", ""]
    summ = {}
    for lang in sorted({r["lang"] for r in rows}):
        lr = [r for r in rows if r["lang"] == lang]
        conds = [c for c in eb.ALL_CONDS if any(r["cond"] == c for r in lr)]
        tags = [t for t in list(MODELS) + list(SHERPA) + list(CTX_MODELS) if any(r["model"] == t for r in lr)]
        L += [f"## {eb.LANG_ZH.get(lang, lang)}", "", "| 来源 | 模型 | " + " | ".join(conds) + " | 实时率 |", "|---|---|" + "---|" * (len(conds) + 1)]
        for src in ("real", "synth"):
            for tag in tags + ["app-standard", "app-high"]:
                cells = []
                for c in conds:
                    # 所有列都在同一批句子上比：App 明细里两档都有的句子（没给 App 明细就是全部）
                    ids = {r["id"] for r in lr if r["source"] == src and r["cond"] == c and r["model"] == tags[0]}
                    both = {i for i in ids if (i, c, "standard") in app and (i, c, "high") in app}
                    if both:   # 这个条件 App 明细里没有就用全部句子（App 两列显示 —）
                        ids = both
                    if tag.startswith("app-"):
                        sel = [dict(r, hyp=app[(r["id"], c, tag[4:])]["hyp"]) for r in lr
                               if r["model"] == tags[0] and r["source"] == src and r["cond"] == c and r["id"] in ids
                               and (r["id"], c, tag[4:]) in app]
                    else:
                        sel = [r for r in lr if r["source"] == src and r["cond"] == c and r["model"] == tag and r["id"] in ids]
                    if sel:
                        v = (err(sel, lang, False), err(sel, lang, True))
                        summ.setdefault(lang, {}).setdefault(src, {}).setdefault(tag, {})[c] = v
                        cells.append(f"{v[0]} / {v[1]}（{len(sel)}）")
                    else:
                        cells.append("—")
                mr = [r for r in lr if r["source"] == src and r["model"] == tag]
                rtf = f"{sum(r['asr_s'] for r in mr) / max(sum(r['audio_s'] for r in mr), 1e-9):.3f}" if mr else "—"
                L.append(f"| {src} | {tag} | " + " | ".join(cells) + f" | {rtf} |")
        sc = [r for r in lr if r.get("scene")]
        if sc:   # R61 按场景
            import acoustics
            L += ["", "按场景（原口径，近讲 / 远讲）：", "", "| 场景 | " + " | ".join(tags) + " |", "|---|" + "---|" * len(tags)]
            for name in acoustics.SCENES:
                L.append(f"| {acoustics.SCENE_ZH[name]} | " + " | ".join(
                    " / ".join(str(err([r for r in sc if r["scene"] == name and r["model"] == tag and r["cond"] == c], lang, False))
                               if any(r["scene"] == name and r["model"] == tag and r["cond"] == c for r in sc) else "—"
                               for c in ("scene_near", "scene_far")) for tag in tags) + " |")
        nz = [r for r in lr if r["cond"] == "noisy" and r.get("snr") is not None]
        if nz:
            snrs = sorted({r["snr"] for r in nz}, reverse=True)
            L += ["", "嘈杂按信噪比（真人+合成，原口径）：", "", "| 模型 | " + " | ".join(f"{x} dB" for x in snrs) + " |", "|---|" + "---|" * len(snrs)]
            for tag in tags:
                L.append(f"| {tag} | " + " | ".join(str(err([r for r in nz if r["snr"] == x and r["model"] == tag], lang, False)) for x in snrs) + " |")
        L.append("")
    (out / "report.md").write_text("\n".join(L), "utf-8")
    (out / "summary.json").write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")
    print("\n".join(L))


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    b = sp.add_parser("bench")
    b.add_argument("--lang", required=True)
    b.add_argument("--data", required=True)
    b.add_argument("--vad", required=True)
    b.add_argument("--out", required=True)
    b.add_argument("--shard", default="")
    b.add_argument("--per-corpus", type=int, default=40)
    b.add_argument("--synth", type=int, default=120, help="合成台词一共抽多少句（按类别比例）")
    b.add_argument("--only-dialog", action="store_true", help="只测有对话编号的句子（C2 上下文实验）")
    b.add_argument("--conds", default="clean,near,far,noisy")
    b.add_argument("--models", default="q06,q17")
    b.add_argument("--threads", type=int, default=4)
    b.add_argument("--sherpa-dir", default="models", help="sherpa 模型包解压目录（s06i8 用）")
    r = sp.add_parser("report")
    r.add_argument("--out-dir", required=True)
    r.add_argument("--e2e", nargs="*")
    r.add_argument("inputs", nargs="+")
    a = p.parse_args()
    {"bench": cmd_bench, "report": cmd_report}[a.cmd](a)


if __name__ == "__main__":
    main()
