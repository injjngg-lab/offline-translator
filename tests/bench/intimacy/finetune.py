#!/usr/bin/env python3
"""微调“亲密程度”打分小模型（多语言小编码器 + 一个线性头），只在云端（CI）跑。

为什么：词表 + 字符特征的线性小模型，单句分不开“暗示”和“长得像的普通话”（D-005 实测）。
这里用 tests/bench/intimacy/corpus 的语料（直白/暗示 = 正例，长得像的普通话 = 硬反例）加上通用反例
（OpenSubtitles 字幕里离床戏远的句子、Tatoeba；老挝语用 NLLB 单语）微调一个多语言小编码器。

产出（--out 目录）：
  model/           微调后的编码器（给 llama.cpp 的 convert_hf_to_gguf.py 转 GGUF）
  head.json        线性头：logit = w·(句向量 L2 归一) + b
  sc-<lang>.json   测试集每句台词的分数（原始分 raw 和按通用反例分位数校准后的 scripts）
  stream-<lang>.npy / stream-<lang>.json   一段连续字幕流的分数和原文（查普通对话误触发）

用法：finetune.py --base intfloat/multilingual-e5-small --neg /tmp/neg --out /tmp/ft [--epochs 3]
  --neg 目录里要有 osub/<lang>.txt（字幕，一行一句；老挝语放 NLLB 单语）和 tato/<lang>.tsv（Tatoeba 导出）。
"""
import argparse
import json
import os
import random
import sys
import time
from pathlib import Path

import numpy as np
import torch

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import adult_lexicon as al  # noqa: E402
import dialogue_entry as de  # noqa: E402

LANGS = ("zh", "en", "ja", "vi", "th", "lo")
MAX_LEN = 48


def load_jsonl(p):
    return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]


def general_negatives(neg_dir, lang, n_lines, n_stream, rng):
    """字幕按位置切：前 60% 里离床戏（词表认定的句子前后 30 句）远的当训练反例，后面一段连续的当“字幕流”。"""
    p = neg_dir / "osub" / f"{lang}.txt"
    subs = []
    if p.exists():
        with open(p, encoding="utf-8", errors="replace") as f:
            for l in f:
                l = " ".join(l.split())
                if not l:
                    continue
                if lang == "lo" and not (4 <= len(l) <= 120 and sum("຀" <= c <= "໿" for c in l) > len(l) * 0.6):
                    continue
                subs.append(l)
                if len(subs) >= n_lines:
                    break
    seed = np.fromiter((al.is_adult(t, lang) for t in subs), bool, len(subs))
    far = np.ones(len(subs), bool)
    for i in np.flatnonzero(seed):
        far[max(0, i - 30):i + 31] = False
    cut = int(len(subs) * 0.6)
    train = [subs[i] for i in range(cut) if far[i]]
    stream = subs[cut:cut + n_stream]
    seedz = (~far[cut:cut + n_stream]).tolist()
    tato = []
    tp = neg_dir / "tato" / f"{lang}.tsv"
    if tp.exists():
        for l in open(tp, encoding="utf-8", errors="replace"):
            c = l.rstrip("\n").split("\t")
            if len(c) >= 3 and 0 < len(c[2]) <= 150:
                tato.append(c[2])
    rng.shuffle(tato)
    half = len(tato) // 2
    return train, tato[:half][:60000], tato[half:][:20000], stream, seedz


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="intfloat/multilingual-e5-small")
    ap.add_argument("--neg", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--epochs", type=int, default=3)
    ap.add_argument("--gen-per-epoch", type=int, default=10000)
    ap.add_argument("--rep", type=int, default=3, help="每轮里语料正例/硬反例重复几次")
    ap.add_argument("--lr", type=float, default=4e-5)
    ap.add_argument("--batch", type=int, default=32)
    ap.add_argument("--lines", type=int, default=250000)
    ap.add_argument("--stream", type=int, default=60000)
    ap.add_argument("--extra", default="", help="额外语料目录：<lang>/*.jsonl，文件名带 pos 的是正例，其余硬反例")
    a = ap.parse_args()
    from transformers import AutoModel, AutoTokenizer
    torch.manual_seed(0)
    rng = random.Random(0)
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    neg_dir = Path(a.neg)
    data = {}
    for lang in LANGS:
        c = HERE / "corpus"
        pos = load_jsonl(c / f"{lang}.pos1.jsonl") + load_jsonl(c / f"{lang}.pos2.jsonl")
        hneg = load_jsonl(c / f"{lang}.neg.jsonl")
        if a.extra and (Path(a.extra) / lang).is_dir():
            for fn in sorted((Path(a.extra) / lang).iterdir()):
                (pos if "pos" in fn.name else hneg).extend(load_jsonl(fn))
        t0 = time.time()
        gen, tato_tr, tato_te, stream, seedz = general_negatives(neg_dir, lang, a.lines, a.stream, rng)
        data[lang] = dict(pos=[p["text"] for p in pos], hneg=[h["text"] for h in hneg], gen=gen + tato_tr,
                          tato_te=tato_te, stream=stream, seedz=seedz)
        print(f"{lang}: 正例 {len(pos)} 硬反例 {len(hneg)} 通用反例 {len(gen)}+{len(tato_tr)} 字幕流 {len(stream)}（{time.time() - t0:.0f}s）", flush=True)

    tok = AutoTokenizer.from_pretrained(a.base)
    enc = AutoModel.from_pretrained(a.base)
    head = torch.nn.Linear(enc.config.hidden_size, 1)
    torch.nn.init.normal_(head.weight, std=0.5)

    def embed(texts):
        b = tok(texts, padding=True, truncation=True, max_length=MAX_LEN, return_tensors="pt")
        h = enc(**b).last_hidden_state
        m = b["attention_mask"].unsqueeze(-1).float()
        return torch.nn.functional.normalize((h * m).sum(1) / m.sum(1), dim=-1)

    def epoch_items():
        items = []
        for lang, d in data.items():
            items += [(t, 1.0) for t in d["pos"]] * a.rep
            items += [(t, 0.0) for t in d["hneg"]] * a.rep
            items += [(t, 0.0) for t in rng.sample(d["gen"], min(a.gen_per_epoch, len(d["gen"])))]
        rng.shuffle(items)
        return items

    steps_total = sum(len(epoch_items()) // a.batch for _ in range(1)) * a.epochs
    opt = torch.optim.AdamW([{"params": enc.parameters(), "lr": a.lr}, {"params": head.parameters(), "lr": 2e-3}], weight_decay=0.01)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=[a.lr, 2e-3], total_steps=steps_total + 10, pct_start=0.06, anneal_strategy="linear")
    lossf = torch.nn.BCEWithLogitsLoss()
    step = 0
    t0 = time.time()
    enc.train()
    for ep in range(a.epochs):
        items = epoch_items()
        run = 0.0
        for i in range(0, len(items) - a.batch + 1, a.batch):
            chunk = items[i:i + a.batch]
            logit = head(embed([t for t, _ in chunk])).squeeze(-1)
            loss = lossf(logit, torch.tensor([y for _, y in chunk]))
            loss.backward()
            torch.nn.utils.clip_grad_norm_(list(enc.parameters()) + list(head.parameters()), 1.0)
            opt.step()
            if step < steps_total + 9:
                sched.step()
            opt.zero_grad()
            run += loss.item()
            step += 1
            if step % 200 == 0:
                print(f"第 {ep + 1} 轮 {i // a.batch}/{len(items) // a.batch} 损失 {run / 200:.4f} 已用 {time.time() - t0:.0f}s", flush=True)
                run = 0.0
    enc.eval()

    @torch.no_grad()
    def score(texts, bs=128):
        res = []
        order = sorted(range(len(texts)), key=lambda i: len(texts[i]))
        for i in range(0, len(order), bs):
            idx = order[i:i + bs]
            res.append((idx, head(embed([texts[j] for j in idx])).squeeze(-1).numpy()))
        o = np.zeros(len(texts), np.float32)
        for idx, s in res:
            o[idx] = s
        return o

    enc.save_pretrained(out / "model")
    tok.save_pretrained(out / "model")
    json.dump(dict(w=head.weight[0].tolist(), b=float(head.bias[0]), base=a.base, max_len=MAX_LEN, pooling="mean", normalize=True),
              open(out / "head.json", "w"))
    probe = ["I want you so bad right now.", "今晚来我家吧，室友不在。", "肩を揉んでもらえますか。", "Anh nhớ em quá.", "คิดถึงจัง", "ຂ້ອຍຄິດຮອດເຈົ້າ",
             "What time does the train leave?", "再深一点，别停"]
    json.dump(dict(sentences=probe, logit=score(probe).tolist()), open(out / "ref.json", "w"), ensure_ascii=False)
    for lang, d in data.items():
        rows = de.load(lang)
        s_rows = score([r["text"] for r in rows])
        s_stream = score(d["stream"]) if d["stream"] else np.zeros(0, np.float32)
        s_tato = score(d["tato_te"]) if d["tato_te"] else np.zeros(0, np.float32)
        ref = np.sort(np.r_[s_stream[~np.array(d["seedz"], bool)] if len(s_stream) else [], s_tato])[::-1]
        q2, q4 = float(ref[int(len(ref) * 1e-2)]), float(ref[int(len(ref) * 1e-4)])
        cal = lambda s: (s - q2) / (q4 - q2)  # noqa: E731
        json.dump(dict(lang=lang, q2=q2, q4=q4, scripts={r["id"]: float(cal(s)) for r, s in zip(rows, s_rows)},
                       raw={r["id"]: float(s) for r, s in zip(rows, s_rows)}), open(out / f"sc-{lang}.json", "w"))
        np.save(out / f"stream-{lang}.npy", cal(s_stream).astype(np.float32))
        json.dump(dict(text=d["stream"], seedz=d["seedz"]), open(out / f"stream-{lang}.json", "w"), ensure_ascii=False)
        g = {}
        for r, s in zip(rows, cal(s_rows)):
            if r.get("set") == "held":
                continue
            k = ("对照" if r.get("scene") == "lookalike" else "普通") if de.kind(r) == "normal" else f"x{r.get('x', '?')}"
            g.setdefault(k, []).append(s)
        print(f"{lang} q2={q2:.2f} q4={q4:.2f} | " + " | ".join(
            f"校准分>{t}: " + " ".join(f"{k}:{np.mean(np.array(v) > t):.0%}" for k, v in sorted(g.items())) for t in (0.0, 0.5, 1.0)), flush=True)


if __name__ == "__main__":
    main()
