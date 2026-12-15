#!/usr/bin/env python3
"""微调“亲密程度”打分小模型（多语言小编码器 + 一个线性头），只在云端（CI）跑。

为什么：词表 + 字符特征的线性小模型，单句分不开“暗示”和“长得像的普通话”（D-005 实测）；床上短句
（“别停”“就是那里”）单看和普通话没区别，要连上一两句一起看（做法参考 CensorChat，arXiv 2403.13250）。

训练数据：tests/bench/intimacy/corpus（<语言>.pos*.jsonl 直白/暗示 = 正例；<语言>.neg*.jsonl、<语言>.gen.jsonl
长得像的普通话/约会闲聊/日常 = 硬反例）+ 通用反例（OpenSubtitles 字幕里离床戏远的句子、Tatoeba；老挝语用 NLLB 单语）。

输入格式（--pairs，默认）：<s> 上文 </s></s> 这句话 </s>；上文 = 前面最多两句（可以是另一种语言），用 " | " 连接，
取最后 CTX_LEN 个词元；没有上文就是 <s> 这句话 </s>。输出 = 线性头(平均池化后 L2 归一的向量)。
上文怎么造：语料是单句，没有成段对话，训练时从同一场景/同一题材里随机抽句子当上文（一部分换成另一种语言的同场景句子，
模拟两个人各说各的语言）；字幕用真实的前两句。

产出（--out 目录）：
  model/           微调后的编码器（给 llama.cpp 的 convert_hf_to_gguf.py 转 GGUF）
  head.json        线性头和输入格式参数
  ref.json         几组（上文，这句话）的词元 id 和分数，给手机端实现对答案
  sc-<lang>.json   测试集每句台词的分数：scripts = 带上文、校准后；scripts0 = 不带上文、校准后；raw / raw0 = 原始分
  stream-<lang>.npy / stream-<lang>.json   一段连续字幕流的分数（带真实上文）和原文，查普通对话误触发

用法：finetune.py --base intfloat/multilingual-e5-small --neg /tmp/neg --out /tmp/ft [--epochs 2] [--no-pairs]
  --neg 目录里要有 osub/<lang>.txt（字幕，一行一句；老挝语放 NLLB 单语）和 tato/<lang>.tsv（Tatoeba 导出）。
"""
import argparse
import json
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
CUR_LEN, CTX_LEN = 40, 32
CTX_TURNS = 2
CTX_SEP = " | "
PLAIN_NEAR = ("date", "daily", "general")  # 这些题材的普通话可以接在亲密上文后面当反例（“做完聊早饭”）


def load_jsonl(p):
    return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]


def load_corpus(lang):
    c = HERE / "corpus"
    pos, neg = [], []
    for f in sorted(c.glob(f"{lang}.pos*.jsonl")):
        pos += load_jsonl(f)
    for f in sorted(list(c.glob(f"{lang}.neg*.jsonl")) + list(c.glob(f"{lang}.gen*.jsonl"))):
        neg += load_jsonl(f)
    return pos, neg


def general_negatives(neg_dir, lang, n_lines, n_stream, rng):
    """字幕按位置切：前 60% 里离床戏（词表认定的句子前后 30 句）远的当训练反例，后面一段连续的当“字幕流”。
    返回 训练用 [(这句, [前两句])], Tatoeba 训练/测试, 字幕流, 字幕流里床戏附近的标记。"""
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
    real_ctx = lang != "lo"  # 老挝语的通用反例是网页单句，前后句没关系
    train = [(subs[i], subs[max(0, i - CTX_TURNS):i] if real_ctx else []) for i in range(cut) if far[i]]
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
    return train, tato[:half][:60000], tato[half:][:20000], stream, seedz, real_ctx


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="intfloat/multilingual-e5-small")
    ap.add_argument("--neg", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--epochs", type=int, default=2)
    ap.add_argument("--gen-per-epoch", type=int, default=8000)
    ap.add_argument("--rep", type=int, default=2, help="每轮里语料正例/硬反例各出现几次（每次随机配不同的上文）")
    ap.add_argument("--lr", type=float, default=4e-5)
    ap.add_argument("--batch", type=int, default=32)
    ap.add_argument("--lines", type=int, default=250000)
    ap.add_argument("--stream", type=int, default=60000)
    ap.add_argument("--no-pairs", action="store_true", help="不带上文，只看单句（第一版的做法）")
    a = ap.parse_args()
    pairs = not a.no_pairs
    from transformers import AutoModel, AutoTokenizer
    torch.manual_seed(0)
    rng = random.Random(0)
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    neg_dir = Path(a.neg)
    data = {}
    for lang in LANGS:
        pos, neg = load_corpus(lang)
        t0 = time.time()
        gen, tato_tr, tato_te, stream, seedz, real_ctx = general_negatives(neg_dir, lang, a.lines, a.stream, rng)
        by_scene, by_near = {}, {}
        for p in pos:
            by_scene.setdefault(p.get("scene") or "?", []).append(p["text"])
        for h in neg:
            by_near.setdefault(h.get("near") or "?", []).append(h["text"])
        data[lang] = dict(pos=pos, neg=neg, by_scene=by_scene, by_near=by_near, gen=gen, tato_tr=tato_tr, tato_te=tato_te,
                          stream=stream, seedz=seedz, real_ctx=real_ctx,
                          plain=[h["text"] for h in neg if h.get("near") in PLAIN_NEAR])
        print(f"{lang}: 正例 {len(pos)} 硬反例 {len(neg)} 通用反例 {len(gen)}+{len(tato_tr)} 字幕流 {len(stream)}（{time.time() - t0:.0f}s）", flush=True)

    tok = AutoTokenizer.from_pretrained(a.base)
    enc = AutoModel.from_pretrained(a.base)
    head = torch.nn.Linear(enc.config.hidden_size, 1)
    torch.nn.init.normal_(head.weight, std=0.5)
    bos, eos, pad = tok.cls_token_id, tok.sep_token_id, tok.pad_token_id

    def ids_of(cur, ctx):
        """<s> 上文 </s></s> 这句话 </s>；上文取最后 CTX_LEN 个词元，这句话取前 CUR_LEN 个。"""
        c = tok(cur, add_special_tokens=False)["input_ids"][:CUR_LEN]
        if pairs and ctx:
            x = tok(CTX_SEP.join(ctx[-CTX_TURNS:]), add_special_tokens=False)["input_ids"][-CTX_LEN:]
            return [bos] + x + [eos, eos] + c + [eos]
        return [bos] + c + [eos]

    def embed(items):
        seqs = [ids_of(cur, ctx) for cur, ctx in items]
        n = max(len(s) for s in seqs)
        ids = torch.tensor([s + [pad] * (n - len(s)) for s in seqs])
        mask = torch.tensor([[1] * len(s) + [0] * (n - len(s)) for s in seqs])
        h = enc(input_ids=ids, attention_mask=mask).last_hidden_state
        m = mask.unsqueeze(-1).float()
        return torch.nn.functional.normalize((h * m).sum(1) / m.sum(1), dim=-1)

    def other_lang(lang):
        return rng.choice([l for l in LANGS if l != lang])

    def scene_ctx(lang, scene):
        """亲密上文：同场景（七成）或任意场景的 1–2 句；四成换成另一种语言的。"""
        l = other_lang(lang) if rng.random() < 0.4 else lang
        pool = data[l]["by_scene"].get(scene) if rng.random() < 0.7 else None
        pool = pool or [p["text"] for p in data[l]["pos"]]
        return rng.sample(pool, min(len(pool), rng.choice((1, 2))))

    def near_ctx(lang, near):
        l = other_lang(lang) if rng.random() < 0.4 else lang
        pool = data[l]["by_near"].get(near) or data[lang]["by_near"].get(near) or [near]
        return rng.sample(pool, min(len(pool), rng.choice((1, 2))))

    def epoch_items():
        items = []
        for lang, d in data.items():
            for _ in range(a.rep):
                for p in d["pos"]:
                    r = rng.random()
                    if not pairs or r < 0.3:
                        ctx = []
                    elif r < 0.75:
                        ctx = scene_ctx(lang, p.get("scene"))
                    else:  # 普通话后面接亲密话：刚进入的那一句
                        ctx = [rng.choice(d["plain"])] if d["plain"] else []
                    items.append((p["text"], ctx, 1.0))
                for h in d["neg"]:
                    ctx = near_ctx(lang, h.get("near")) if pairs and rng.random() < 0.6 else []
                    items.append((h["text"], ctx, 0.0))
            if pairs and d["plain"]:  # 亲密话后面接明显的普通话：这一句不算
                for t in rng.sample(d["plain"], min(len(d["plain"]), 1500)):
                    items.append((t, scene_ctx(lang, None), 0.0))
            g = rng.sample(d["gen"], min(a.gen_per_epoch * 2 // 3, len(d["gen"])))
            items += [(t, (c if pairs and rng.random() < 0.7 else []), 0.0) for t, c in g]
            items += [(t, [], 0.0) for t in rng.sample(d["tato_tr"], min(a.gen_per_epoch // 3, len(d["tato_tr"])))]
        rng.shuffle(items)
        return items

    n_ep = len(epoch_items())
    steps_total = n_ep // a.batch * a.epochs
    print(f"每轮 {n_ep} 条，共 {steps_total} 步", flush=True)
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
            logit = head(embed([(t, c) for t, c, _ in chunk])).squeeze(-1)
            loss = lossf(logit, torch.tensor([y for _, _, y in chunk]))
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
    def score(items, bs=128):
        o = np.zeros(len(items), np.float32)
        order = sorted(range(len(items)), key=lambda i: len(items[i][0]) + sum(len(c) for c in items[i][1]))
        for i in range(0, len(order), bs):
            idx = order[i:i + bs]
            o[idx] = head(embed([items[j] for j in idx])).squeeze(-1).numpy()
        return o

    enc.save_pretrained(out / "model")
    tok.save_pretrained(out / "model")
    json.dump(dict(w=head.weight[0].tolist(), b=float(head.bias[0]), base=a.base, pooling="mean", normalize=True, pairs=pairs,
                   cur_len=CUR_LEN, ctx_len=CTX_LEN, ctx_turns=CTX_TURNS, ctx_sep=CTX_SEP, bos=bos, eos=eos),
              open(out / "head.json", "w"), ensure_ascii=False)
    probe = [("I want you so bad right now.", []), ("再深一点，别停", []), ("再深一点，别停", ["教练，我这样蹲对吗？"]),
             ("再深一点，别停", ["宝贝，舒服吗？"]), ("Right there, don't stop.", ["How's the pressure on your shoulders?"]),
             ("Right there, don't stop.", ["ชอบแบบนี้ไหมคะ ที่รัก"]), ("肩を揉んでもらえますか。", []), ("ຂ້ອຍຄິດຮອດເຈົ້າ", []),
             ("What time does the train leave?", ["I miss you."]), ("Anh nhớ em quá.", [])]
    json.dump(dict(items=probe, ids=[ids_of(t, c) for t, c in probe], logit=score(probe).tolist()), open(out / "ref.json", "w"), ensure_ascii=False)
    for lang, d in data.items():
        rows = de.load(lang)
        by = {}
        for r in rows:
            by.setdefault(r.get("dlg") or r["id"], []).append(r)
        with_ctx = []
        for dlg in by.values():
            for i, r in enumerate(dlg):
                with_ctx.append((r["id"], r["text"], [x["text"] for x in dlg[max(0, i - CTX_TURNS):i]]))
        s_ctx = score([(t, c) for _, t, c in with_ctx])
        s_no = score([(t, []) for _, t, _ in with_ctx])
        st = d["stream"]
        s_stream = score([(t, st[max(0, i - CTX_TURNS):i] if d["real_ctx"] else []) for i, t in enumerate(st)]) if st else np.zeros(0, np.float32)
        s_tato = score([(t, []) for t in d["tato_te"]]) if d["tato_te"] else np.zeros(0, np.float32)
        ref = np.sort(np.r_[s_stream[~np.array(d["seedz"], bool)] if len(s_stream) else [], s_tato])[::-1]
        q2, q4 = float(ref[int(len(ref) * 1e-2)]), float(ref[int(len(ref) * 1e-4)])
        cal = lambda s: (s - q2) / (q4 - q2)  # noqa: E731
        ids = [i for i, _, _ in with_ctx]
        json.dump(dict(lang=lang, q2=q2, q4=q4, scripts=dict(zip(ids, map(float, cal(s_ctx)))), scripts0=dict(zip(ids, map(float, cal(s_no)))),
                       raw=dict(zip(ids, map(float, s_ctx))), raw0=dict(zip(ids, map(float, s_no)))), open(out / f"sc-{lang}.json", "w"))
        np.save(out / f"stream-{lang}.npy", cal(s_stream).astype(np.float32))
        json.dump(dict(text=st, seedz=d["seedz"]), open(out / f"stream-{lang}.json", "w"), ensure_ascii=False)
        rid = {r["id"]: r for r in rows}
        g = {}
        for i, s in zip(ids, cal(s_ctx)):
            r = rid[i]
            if (r.get("set") or "").startswith("held"):
                continue
            k = ("对照" if r.get("scene") == "lookalike" else "普通") if de.kind(r) == "normal" else f"x{r.get('x', '?')}"
            g.setdefault(k, []).append(s)
        print(f"{lang} q2={q2:.2f} q4={q4:.2f} | " + " | ".join(
            f"校准分>{t}: " + " ".join(f"{k}:{np.mean(np.array(v) > t):.0%}" for k, v in sorted(g.items())) for t in (0.0, 0.5, 1.0)), flush=True)


if __name__ == "__main__":
    main()
