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

为什么这么省（D-007，前两次云端运行 49552726057 / 49564953364 都跑满被取消）：
  GitHub 免费机 4 核 CPU 上原来的做法每步 2.3 秒、一轮 4228 步，两轮光训练就要 5.4 小时。现在：
  - 词嵌入（25 万词 × 384 = 9600 万参数，占整个模型八成）冻住不训：原来每步都要对它做一遍 AdamW 更新，
    这一项就占一步的一半以上；底下 --freeze-layers 层也冻住，只训上面几层和线性头；
  - 按长度分桶组批（打乱后每 64 批一组按长度排），补齐的空位从平均 47 个词元降到 22 个；
  - 默认只训 1 轮（每句语料在这一轮里配两种不同的上文出现两次，--rep 2），并且有时间预算 --train-minutes：
    学习率按“步数进度、时间进度里大的那个”线性降到 0，时间到了就收尾，不会再跑满被取消；
  - 字幕训练区只读前 --train-lines 句（训练只抽几千句），字幕流取后面紧接的 --stream 句（默认 6 万，
    “字幕每十万句误触发”至少要 5 万句才估得准）；六种语言的读数据、查词表并行做；
  - 打分用 inference_mode、先整批分词、按词元长度排序后大批推理；
  - 分两个阶段（--phase train / score），流水线里训练完先转 GGUF 上传，再打分，打分出问题模型也不丢。

产出（--out 目录）：
  model/           微调后的编码器（给 llama.cpp 的 convert_hf_to_gguf.py 转 GGUF）
  head.json        线性头和输入格式参数
  ref.json         几组（上文，这句话）的词元 id 和分数，给手机端实现对答案
  sc-<lang>.json   测试集每句台词的分数：scripts = 带上文、校准后；scripts0 = 不带上文、校准后；raw / raw0 = 原始分
  stream-<lang>.npy / stream-<lang>.json   一段连续字幕流的分数（带真实上文）和原文，查普通对话误触发
  （tune_rule.py --work 读的就是 sc-*.json 和 stream-*；格式和之前一样）

用法：finetune.py --base intfloat/multilingual-e5-small --neg /tmp/neg --out /tmp/ft [--phase all|train|score]
  --neg 目录里要有 osub/<lang>.txt（字幕，一行一句；老挝语放 NLLB 单语）和 tato/<lang>.tsv（Tatoeba 导出）。
  本地冒烟：--langs zh,en --max-corpus 200 --train-lines 2000 --stream 1000 --gen-per-epoch 200 --max-steps 5
"""
import argparse
import subprocess
import json
import os
import random
import sys
import time
from multiprocessing import Pool
from pathlib import Path

import numpy as np
import torch

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path[:0] = [str(ROOT / "tests" / "bench"), str(ROOT / "tests" / "adult_dialogue")]
import adult_lexicon as al  # noqa: E402
import dialogue_entry as de  # noqa: E402
sys.path.insert(0, str(HERE))
import asr_aug  # noqa: E402

LANGS = ("zh", "en", "ja", "vi", "th", "lo")
CUR_LEN, CTX_LEN = 40, 32
CTX_TURNS = 2
CTX_SEP = " | "
PLAIN_NEAR = ("date", "daily", "general")  # 这些题材的普通话可以接在亲密上文后面当反例（“做完聊早饭”）
NEAR_SEED = 30  # 字幕里词表认定的床戏句前后这么多句都不当通用反例、不算字幕流误触发


def load_jsonl(p):
    return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]


def load_corpus(lang, cap=0):
    c = HERE / "corpus"
    pos, neg = [], []
    for f in sorted(c.glob(f"{lang}.pos*.jsonl")):
        pos += load_jsonl(f)
    for f in sorted(list(c.glob(f"{lang}.neg*.jsonl")) + list(c.glob(f"{lang}.gen*.jsonl"))):
        neg += load_jsonl(f)
    if cap:  # 只在冒烟测试时用：每语最多取这么多条
        r = random.Random(f"cap-{lang}")
        pos, neg = r.sample(pos, min(cap, len(pos))), r.sample(neg, min(cap, len(neg)))
    return pos, neg


def general_negatives(neg_dir, lang, train_lines, n_stream, need_train=True):
    """字幕按位置切：前 train_lines 句里离床戏（词表认定的句子前后 30 句）远的当训练反例，后面紧接的 n_stream 句当“字幕流”。
    Tatoeba 用按语言固定的随机种子打乱后对半分（训练阶段、打分阶段各自重算，切出来的两半一样，测试那半不会进训练）。
    返回 dict：gen 训练用 [(这句, [前两句])]、tato_tr / tato_te、stream、seedz（字幕流里床戏附近的标记）、real_ctx。"""
    t0 = time.time()
    rng = random.Random(f"neg-{lang}")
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
                if len(subs) >= train_lines + n_stream:
                    break
    cut = max(0, min(train_lines, len(subs) - n_stream))
    lo = 0 if need_train else max(0, cut - NEAR_SEED)  # 只打分时，只要查字幕流和它前面 30 句
    seed = np.zeros(len(subs), bool)
    seed[lo:] = np.fromiter((al.is_adult(t, lang) for t in subs[lo:]), bool, len(subs) - lo)
    far = np.ones(len(subs), bool)
    for i in np.flatnonzero(seed):
        far[max(0, i - NEAR_SEED):i + NEAR_SEED + 1] = False
    real_ctx = lang != "lo"  # 老挝语的通用反例是网页单句，前后句没关系
    train = [(subs[i], subs[max(0, i - CTX_TURNS):i] if real_ctx else []) for i in range(cut) if far[i]] if need_train else []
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
    return dict(lang=lang, gen=train, tato_tr=tato[:half][:60000] if need_train else [], tato_te=tato[half:][:20000],
                stream=stream, seedz=seedz, real_ctx=real_ctx, secs=time.time() - t0)


def load_general(neg_dir, langs, train_lines, n_stream, need_train):
    """六种语言并行读字幕、查词表（这一步单线程要 10 分钟，大头是对每句字幕跑 is_adult）。"""
    jobs = [(neg_dir, l, train_lines, n_stream, need_train) for l in langs]
    with Pool(min(len(jobs), os.cpu_count() or 1)) as pool:
        return {d["lang"]: d for d in pool.starmap(general_negatives, jobs)}


class Scorer:
    """分词 + 编码器 + 线性头。训练、打分两个阶段共用，保证输入格式完全一样。"""

    def __init__(self, tok, enc, head, pairs):
        self.tok, self.enc, self.head, self.pairs = tok, enc, head, pairs
        self.bos, self.eos, self.pad = tok.cls_token_id, tok.sep_token_id, tok.pad_token_id

    def ids_many(self, items):
        """[(这句, [上文…])] → 每条的词元 id：<s> 上文 </s></s> 这句话 </s>；上文取最后 CTX_LEN 个词元，这句话取前 CUR_LEN 个。"""
        cur = self.tok([t for t, _ in items], add_special_tokens=False)["input_ids"] if items else []
        has = [k for k, (_, c) in enumerate(items) if self.pairs and c]
        ctx = dict(zip(has, self.tok([CTX_SEP.join(items[k][1][-CTX_TURNS:]) for k in has], add_special_tokens=False)["input_ids"])) if has else {}
        out = []
        for k, c in enumerate(cur):
            c = c[:CUR_LEN]
            if k in ctx:
                out.append([self.bos] + ctx[k][-CTX_LEN:] + [self.eos, self.eos] + c + [self.eos])
            else:
                out.append([self.bos] + c + [self.eos])
        return out

    def logits(self, seqs):
        n = max(len(s) for s in seqs)
        ids = torch.tensor([s + [self.pad] * (n - len(s)) for s in seqs])
        mask = torch.tensor([[1] * len(s) + [0] * (n - len(s)) for s in seqs])
        h = self.enc(input_ids=ids, attention_mask=mask).last_hidden_state
        m = mask.unsqueeze(-1).float()
        v = torch.nn.functional.normalize((h * m).sum(1) / m.sum(1), dim=-1)
        return self.head(v).squeeze(-1)

    def pick_threads(self, seqs, fixed, train):
        """选 torch 线程数：--threads 给了就用它；否则 CPU 核数、一半、1 各试一下取最快的。
        （本机实测：别的进程抢 CPU 时 4 线程比 1 线程慢 4 倍；GitHub 的 4 核是超线程出来的，不一定 4 线程最快。）
        只做前向（训练时加反向，梯度随后清掉、不更新参数），不影响结果。"""
        if fixed:
            torch.set_num_threads(fixed)
            return
        cpu = os.cpu_count() or 1
        res = {}
        for n in sorted({cpu, max(1, cpu // 2), 1}, reverse=True):
            torch.set_num_threads(n)
            ts = []
            for _ in range(3):
                t = time.time()
                if train:
                    self.logits(seqs).sum().backward()
                    self.enc.zero_grad(set_to_none=True)
                    self.head.zero_grad(set_to_none=True)
                else:
                    with torch.inference_mode():
                        self.logits(seqs)
                ts.append(time.time() - t)
            res[n] = min(ts[1:])
        best = min(res, key=res.get)
        torch.set_num_threads(best)
        print("线程数试跑（" + ("训练" if train else "打分") + "一批）：" + " ".join(f"{n} 线程 {t:.2f}s" for n, t in res.items()) + f" → 用 {best}", flush=True)

    @torch.inference_mode()
    def score(self, items, bs=256, name=None):
        o = np.zeros(len(items), np.float32)
        if not items:
            return o
        seqs = self.ids_many(items)
        order = np.argsort([len(s) for s in seqs], kind="stable")
        t0, nb = time.time(), (len(order) + bs - 1) // bs
        for b, i in enumerate(range(0, len(order), bs)):
            idx = order[i:i + bs]
            o[idx] = self.logits([seqs[j] for j in idx]).numpy()
            if name and (b + 1) % 50 == 0:
                el = time.time() - t0
                print(f"    {name} 打分 {i + len(idx)}/{len(items)} 已用 {el / 60:.1f} 分 预计还要 {el / (b + 1) * (nb - b - 1) / 60:.1f} 分", flush=True)
        return o


class LlamaScorer:
    """和 App 同一份推理代码（app/src/main/cpp/intimacy_core.cpp，经 tests/host/intimacy_cli）打分，
    给“手机上算出来的分”定校准和规则参数；几个进程各占一个核并行跑。"""

    def __init__(self, cli, gguf, head, procs=0):
        self.cli, self.gguf, self.head = str(cli), str(gguf), str(head)
        self.procs = procs or (os.cpu_count() or 1)

    @staticmethod
    def _line(t, c):
        clean = lambda x: str(x).replace("\t", " ").replace("\r", " ").replace("\n", " ")  # noqa: E731
        return "\t".join([clean(t)] + [clean(x) for x in c[-CTX_TURNS:]])

    def score(self, items, name=None):
        o = np.zeros(len(items), np.float32)
        if not items:
            return o
        t0 = time.time()
        k = min(self.procs, len(items))
        chunks = [list(range(i, len(items), k)) for i in range(k)]
        ps = []
        for ch in chunks:
            inp = "\n".join(self._line(*items[j]) for j in ch) + "\n"
            p = subprocess.Popen([self.cli, self.gguf, self.head, "1"], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, text=True, encoding="utf-8")
            ps.append((p, ch, inp))
        # 先把输入全写进去（各进程自己读），再收输出；输入大时分线程写，免得管道塞满互相等
        import threading
        ws = [threading.Thread(target=lambda p=p, inp=inp: (p.stdin.write(inp), p.stdin.close())) for p, _, inp in ps]
        for w in ws:
            w.start()
        for p, ch, _ in ps:
            vals = [l for l in p.stdout.read().splitlines() if not l.startswith("{")]
            p.wait()
            if len(vals) != len(ch):
                raise RuntimeError(f"intimacy_cli 输出 {len(vals)} 行，应为 {len(ch)}")
            o[ch] = np.array([float(v) for v in vals], np.float32)
        for w in ws:
            w.join()
        if name:
            print(f"    {name} llama.cpp 打分 {len(items)} 句 用时 {(time.time() - t0) / 60:.1f} 分", flush=True)
        return o


def train(a, out, neg_dir, langs):
    from transformers import AutoModel, AutoTokenizer
    pairs = not a.no_pairs
    rng = random.Random(0)
    t_all = time.time()
    neg = load_general(neg_dir, langs, a.train_lines, a.stream, True)
    data = {}
    # D-010：--ctx-langs 的语料只当上文来源（不训练、不打分）。只训日越时，上文仍有四成换成别的语言（真实使用里对方多半说中文）
    ctx_langs = [l for l in (a.ctx_langs.split(",") if a.ctx_langs else []) if l and l not in langs]
    pools = {}
    for lang in ctx_langs:
        pos, hard = load_corpus(lang, a.max_corpus)
        bs, bn = {}, {}
        for p in pos:
            bs.setdefault(p.get("scene") or "?", []).append(p["text"])
        for h in hard:
            bn.setdefault(h.get("near") or "?", []).append(h["text"])
        pools[lang] = dict(pos=pos, by_scene=bs, by_near=bn)
        print(f"{lang}: 只当上文 正例 {len(pos)} 硬反例 {len(hard)}", flush=True)
    for lang in langs:
        pos, hard = load_corpus(lang, a.max_corpus)
        g = neg[lang]
        by_scene, by_near = {}, {}
        for p in pos:
            by_scene.setdefault(p.get("scene") or "?", []).append(p["text"])
        for h in hard:
            by_near.setdefault(h.get("near") or "?", []).append(h["text"])
        data[lang] = dict(pos=pos, neg=hard, by_scene=by_scene, by_near=by_near, gen=g["gen"], tato_tr=g["tato_tr"],
                          plain=[h["text"] for h in hard if h.get("near") in PLAIN_NEAR])
        pools[lang] = data[lang]
        print(f"{lang}: 正例 {len(pos)} 硬反例 {len(hard)} 通用反例 {len(g['gen'])}+{len(g['tato_tr'])}（读字幕查词表 {g['secs']:.0f}s）", flush=True)
    print(f"读数据共 {time.time() - t_all:.0f}s", flush=True)

    tok = AutoTokenizer.from_pretrained(a.base)
    enc = AutoModel.from_pretrained(a.base)
    head = torch.nn.Linear(enc.config.hidden_size, 1)
    torch.nn.init.normal_(head.weight, std=0.5)
    sc = Scorer(tok, enc, head, pairs)
    # 冻住词嵌入和底下几层：词嵌入 9600 万参数，每步对它做 AdamW 更新是原来最大的开销；小语料微调冻住它也不容易把没见过的词带歪
    for p in enc.embeddings.parameters():
        p.requires_grad_(False)
    for layer in enc.encoder.layer[:a.freeze_layers]:
        for p in layer.parameters():
            p.requires_grad_(False)
    params = [p for p in enc.parameters() if p.requires_grad]
    print(f"训练参数 {sum(p.numel() for p in params) / 1e6:.1f}M / 共 {sum(p.numel() for p in enc.parameters()) / 1e6:.1f}M"
          f"（冻住词嵌入 + 底下 {a.freeze_layers} 层）", flush=True)

    def other_lang(lang):
        others = [l for l in pools if l != lang]
        return rng.choice(others) if others else lang

    def scene_ctx(lang, scene):
        """亲密上文：同场景（七成）或任意场景的 1–2 句；四成换成另一种语言的。"""
        l = other_lang(lang) if rng.random() < 0.4 else lang
        pool = pools[l]["by_scene"].get(scene) if rng.random() < 0.7 else None
        pool = pool or [p["text"] for p in pools[l]["pos"]]
        return rng.sample(pool, min(len(pool), rng.choice((1, 2))))

    def near_ctx(lang, near):
        l = other_lang(lang) if rng.random() < 0.4 else lang
        pool = pools[l]["by_near"].get(near) or data[lang]["by_near"].get(near) or [near]
        return rng.sample(pool, min(len(pool), rng.choice((1, 2))))

    def mined(ep):
        """D-010 难反例：第 2 轮起，用当前模型给每语随机 --mine-pool 句训练区字幕（离床戏远的）打分，最高的 --mine 句加进这一轮当反例。
        针对的就是“字幕每十万句误触发”卡住 OFF 的那一小撮最像亲密话的普通台词（日语第三版要 OFF 0.6 才压得住）。"""
        out = []
        if not a.mine or ep == 0:
            return out
        enc.eval()
        for lang, d in data.items():
            t0 = time.time()
            r = random.Random(f"mine-{lang}-{ep}")
            cand = r.sample(d["gen"], min(a.mine_pool, len(d["gen"])))
            cand = [(t, c if pairs else []) for t, c in cand]
            s = sc.score(cand)
            top = np.argsort(-s)[:a.mine]
            out += [(cand[k][0], cand[k][1], 0.0) for k in top]
            print(f"难反例 第 {ep + 1} 轮 {lang}：{len(cand)} 句字幕打分 {time.time() - t0:.0f}s，取最高 {len(top)} 句（分数 {s[top[0]]:.2f}…{s[top[-1]]:.2f}，"
                  f"中位 {np.median(s):.2f}）例：" + " / ".join(cand[k][0][:30] for k in top[:5]), flush=True)
        enc.train()
        return out

    asr_pairs, asr_conf = asr_aug.load(a.asr_dir, a.asr_soft) if a.asr_dir else ({}, {})
    if a.asr_dir:
        print("识别听错增强：" + "，".join(f"{l} 识别结果 {len(asr_pairs.get(l, []))} 句、混淆表 {len(asr_conf.get(l, {}))} 条" for l in data)
              + f"；语料按 {a.asr_noise:.0%} 的机会改成听歪的样子", flush=True)

    def noisy(t, lang):
        """D-013 第 6 项：按识别混淆表随机把一句改成听歪的样子（正例、反例一样改，模型学的是“听歪了也认得出/也不乱认”）。"""
        if a.asr_noise and rng.random() < a.asr_noise:
            return asr_aug.corrupt(t, lang, asr_conf, rng)
        return t

    def epoch_items(ep=0):
        items = mined(ep)
        for lang, d in data.items():
            for _ in range(a.asr_rep):  # 老台词录音的识别结果，上文是同一段对话前两句的识别结果
                items += [(it["text"], it["ctx"] if pairs else [], it["y"]) for it in asr_pairs.get(lang, [])]
            for _ in range(a.rep):
                for p in d["pos"]:
                    r = rng.random()
                    if not pairs or r < 0.3:
                        ctx = []
                    elif r < 0.75:
                        ctx = scene_ctx(lang, p.get("scene"))
                    else:  # 普通话后面接亲密话：刚进入的那一句
                        ctx = [rng.choice(d["plain"])] if d["plain"] else []
                    items.append((noisy(p["text"], lang), [noisy(c, lang) for c in ctx], 1.0))
                for h in d["neg"]:
                    ctx = near_ctx(lang, h.get("near")) if pairs and rng.random() < 0.6 else []
                    items.append((noisy(h["text"], lang), [noisy(c, lang) for c in ctx], 0.0))
            if pairs and d["plain"]:  # 亲密话后面接明显的普通话：这一句不算
                for t in rng.sample(d["plain"], min(len(d["plain"]), 1500)):
                    items.append((noisy(t, lang), [noisy(c, lang) for c in scene_ctx(lang, None)], 0.0))
            g = rng.sample(d["gen"], min(a.gen_per_epoch * 2 // 3, len(d["gen"])))
            items += [(noisy(t, lang), (c if pairs and rng.random() < 0.7 else []), 0.0) for t, c in g]
            items += [(t, [], 0.0) for t in rng.sample(d["tato_tr"], min(a.gen_per_epoch // 3, len(d["tato_tr"])))]
        rng.shuffle(items)
        return items

    def batches(items):
        """按长度分桶组批：打乱后每 64 批一组按词元长度排序再切批，批次顺序再打乱。补齐少一半，算得快一倍。"""
        seqs = sc.ids_many([(t, c) for t, c, _ in items])
        ys = [y for _, _, y in items]
        out, grp = [], a.batch * 64
        for g0 in range(0, len(seqs), grp):
            k = sorted(range(g0, min(g0 + grp, len(seqs))), key=lambda j: len(seqs[j]))
            out += [([seqs[j] for j in k[i:i + a.batch]], [ys[j] for j in k[i:i + a.batch]]) for i in range(0, len(k) - a.batch + 1, a.batch)]
        rng.shuffle(out)
        return out

    first = batches(epoch_items())
    sc.pick_threads(sorted(first, key=lambda b: max(map(len, b[0])))[len(first) // 2][0], a.threads, True)
    steps_total = len(first) * a.epochs
    if a.max_steps:
        steps_total = min(steps_total, a.max_steps)
    budget = a.train_minutes * 60
    print(f"每轮 {len(first) * a.batch} 条 {len(first)} 步，计划共 {steps_total} 步；时间预算 {a.train_minutes} 分钟（到了就收尾）", flush=True)
    opt = torch.optim.AdamW([{"params": params, "lr": a.lr}, {"params": head.parameters(), "lr": 2e-3}], weight_decay=0.01)
    base_lr = (a.lr, 2e-3)
    lossf = torch.nn.BCEWithLogitsLoss()
    step, run, nrun, done = 0, 0.0, 0, False
    t0 = time.time()
    enc.train()
    for ep in range(a.epochs):
        for xb, yb in (first if ep == 0 else batches(epoch_items(ep))):
            # 进度 = 步数进度和时间进度里大的那个：前 6% 预热，之后线性降到 0；进度到 1 就停（时间不够时也能平稳收尾）
            prog = max(step / steps_total, (time.time() - t0) / budget)
            if prog >= 1:
                done = True
                break
            f = prog / 0.06 if prog < 0.06 else (1 - prog) / 0.94
            for grp, lr in zip(opt.param_groups, base_lr):
                grp["lr"] = lr * f
            loss = lossf(sc.logits(xb), torch.tensor(yb))
            loss.backward()
            torch.nn.utils.clip_grad_norm_(params + list(head.parameters()), 1.0)
            opt.step()
            opt.zero_grad()
            run += loss.item()
            nrun += 1
            step += 1
            if step % a.log_every == 0 or step == 10:
                el = time.time() - t0
                sps = el / step
                eta = min((steps_total - step) * sps, budget - el)
                print(f"第 {ep + 1} 轮 第 {step}/{steps_total} 步 损失 {run / nrun:.4f} 每步 {sps:.2f}s 已用 {el / 60:.1f} 分 预计还要 {eta / 60:.1f} 分", flush=True)
                run, nrun = 0.0, 0
        if done:
            break
    el = time.time() - t0
    print(f"训练结束：{step}/{steps_total} 步（{'时间预算到了，提前收尾' if step < steps_total else '跑完'}），用时 {el / 60:.1f} 分，每步 {el / max(1, step):.2f}s", flush=True)
    enc.eval()
    enc.save_pretrained(out / "model")
    tok.save_pretrained(out / "model")
    json.dump(dict(w=head.weight[0].detach().tolist(), b=float(head.bias.detach()[0]), base=a.base, pooling="mean", normalize=True, pairs=pairs,
                   cur_len=CUR_LEN, ctx_len=CTX_LEN, ctx_turns=CTX_TURNS, ctx_sep=CTX_SEP, bos=sc.bos, eos=sc.eos,
                   steps=step, steps_planned=steps_total, freeze_layers=a.freeze_layers),
              open(out / "head.json", "w"), ensure_ascii=False)
    probe = [("I want you so bad right now.", []), ("再深一点，别停", []), ("再深一点，别停", ["教练，我这样蹲对吗？"]),
             ("再深一点，别停", ["宝贝，舒服吗？"]), ("Right there, don't stop.", ["How's the pressure on your shoulders?"]),
             ("Right there, don't stop.", ["ชอบแบบนี้ไหมคะ ที่รัก"]), ("肩を揉んでもらえますか。", []), ("ຂ້ອຍຄິດຮອດເຈົ້າ", []),
             ("What time does the train leave?", ["I miss you."]), ("Anh nhớ em quá.", [])]
    json.dump(dict(items=probe, ids=sc.ids_many(probe), logit=sc.score(probe).tolist()), open(out / "ref.json", "w"), ensure_ascii=False)
    return sc


def load_trained(out):
    from transformers import AutoModel, AutoTokenizer
    hj = json.load(open(out / "head.json"))
    tok = AutoTokenizer.from_pretrained(out / "model")
    enc = AutoModel.from_pretrained(out / "model").eval()
    head = torch.nn.Linear(len(hj["w"]), 1)
    with torch.no_grad():
        head.weight[0] = torch.tensor(hj["w"])
        head.bias[0] = hj["b"]
    return Scorer(tok, enc, head, hj["pairs"])


def score_all(sc, a, out, neg_dir, langs, neg=None):
    """给全部测试台词（带上文）、字幕流、Tatoeba 打分并校准，写 out/sc-<语言>.json、stream-<语言>.npy/.json。
    sc 是 Scorer（torch）或 LlamaScorer（和 App 同一份 C++ 代码）。返回读好的通用反例，第二遍不用再读。"""
    t_all = time.time()
    out.mkdir(parents=True, exist_ok=True)
    if neg is None:
        neg = load_general(neg_dir, langs, a.train_lines, a.stream, False)
        print(f"读字幕流共 {time.time() - t_all:.0f}s", flush=True)
    d0 = neg[langs[0]]["stream"]
    if isinstance(sc, Scorer):
        sc.pick_threads(sc.ids_many([(t, d0[max(0, i - CTX_TURNS):i]) for i, t in enumerate(d0[:256])]) if d0 else [[sc.bos, sc.eos]], a.threads, False)
    for lang in langs:
        t0 = time.time()
        d = neg[lang]
        rows = de.load(lang)
        by = {}
        for r in rows:
            by.setdefault(r.get("dlg") or r["id"], []).append(r)
        with_ctx = []
        for dlg in by.values():
            for i, r in enumerate(dlg):
                with_ctx.append((r["id"], r["text"], [x["text"] for x in dlg[max(0, i - CTX_TURNS):i]]))
        s_ctx = sc.score([(t, c) for _, t, c in with_ctx])
        s_no = sc.score([(t, []) for _, t, _ in with_ctx])
        st = d["stream"]
        s_stream = sc.score([(t, st[max(0, i - CTX_TURNS):i] if d["real_ctx"] else []) for i, t in enumerate(st)], name=f"{lang} 字幕流")
        s_tato = sc.score([(t, []) for t in d["tato_te"]], name=f"{lang} Tatoeba")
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
            if (r.get("set") or "").startswith("held"):  # 封存盲测台词不参与调参
                continue
            k = ("对照" if r.get("scene") == "lookalike" else "普通") if de.kind(r) == "normal" else f"x{r.get('x', '?')}"
            g.setdefault(k, []).append(s)
        print(f"{lang} 台词 {len(with_ctx)} 字幕流 {len(st)} Tatoeba {len(d['tato_te'])} 用时 {time.time() - t0:.0f}s q2={q2:.2f} q4={q4:.2f} | " + " | ".join(
            f"校准分>{t}: " + " ".join(f"{k}:{np.mean(np.array(v) > t):.0%}" for k, v in sorted(g.items())) for t in (0.0, 0.5, 1.0)), flush=True)
    print(f"打分共 {(time.time() - t_all) / 60:.1f} 分", flush=True)
    return neg


def check_llama(sc, ls, out, langs=LANGS):
    """torch 和 llama.cpp 在 ref.json 的几句、各语台词上逐句比原始分（手机上算的要和调参用的一致）。"""
    items = [tuple(x) for x in json.load(open(out / "ref.json"))["items"]]
    for lang in langs:
        rows = de.load(lang)
        by = {}
        for r in rows:
            by.setdefault(r.get("dlg") or r["id"], []).append(r)
        for dlg in list(by.values())[:30]:
            for i, r in enumerate(dlg):
                items.append((r["text"], [x["text"] for x in dlg[max(0, i - CTX_TURNS):i]]))
    a, b = sc.score(items), ls.score(items)
    d = np.abs(a - b)
    print(f"torch ↔ llama.cpp 原始分（{len(items)} 句）：差的中位数 {np.median(d):.3f}、95% 分位 {np.quantile(d, 0.95):.3f}、"
          f"最大 {d.max():.3f}；相关系数 {np.corrcoef(a, b)[0, 1]:.4f}", flush=True)
    for k in np.argsort(-d)[:5]:
        print(f"    差 {d[k]:.3f}：torch {a[k]:.3f} llama {b[k]:.3f} {items[k][0][:40]!r} 上文 {len(items[k][1])} 句", flush=True)
    json.dump(dict(items=items, torch=a.tolist(), llama=b.tolist()), open(out / "check-llama.json", "w"), ensure_ascii=False)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="intfloat/multilingual-e5-small")
    ap.add_argument("--neg", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--phase", choices=("all", "train", "score"), default="all")
    ap.add_argument("--langs", default=",".join(LANGS))
    ap.add_argument("--epochs", type=int, default=1)
    ap.add_argument("--gen-per-epoch", type=int, default=8000)
    ap.add_argument("--rep", type=int, default=2, help="每轮里语料正例/硬反例各出现几次（每次随机配不同的上文）")
    ap.add_argument("--max-corpus", type=int, default=0, help="每语最多取多少条正例/硬反例（0 = 全部；冒烟测试用）")
    ap.add_argument("--lr", type=float, default=4e-5)
    ap.add_argument("--batch", type=int, default=32)
    ap.add_argument("--freeze-layers", type=int, default=4, help="底下冻住几层（词嵌入总是冻住）")
    ap.add_argument("--train-minutes", type=float, default=60, help="训练时间预算（分钟），到了按已降到 0 的学习率收尾")
    ap.add_argument("--max-steps", type=int, default=0, help="最多训练几步（0 = 不限；冒烟测试用）")
    ap.add_argument("--log-every", type=int, default=100)
    ap.add_argument("--train-lines", type=int, default=40000, help="字幕前多少句当训练反例的来源（训练每轮只抽几千句）")
    ap.add_argument("--stream", type=int, default=60000, help="紧接着多少句字幕当字幕流（查误触发，至少 5 万）")
    ap.add_argument("--threads", type=int, default=0, help="torch 线程数（0 = 试跑后自动选）")
    ap.add_argument("--no-pairs", action="store_true", help="不带上文，只看单句（第一版的做法）")
    ap.add_argument("--ctx-langs", default="", help="只当上文来源的语言（逗号分隔；不训练、不打分）")
    ap.add_argument("--mine", type=int, default=0, help="第 2 轮起每语加多少句难反例（当前模型打分最高的训练区字幕）")
    ap.add_argument("--mine-pool", type=int, default=12000, help="挑难反例时每语打分多少句训练区字幕")
    ap.add_argument("--asr-dir", default="", help="识别听错增强数据目录（asr_aug.py build 的输出：<语言>.pairs.jsonl、conf.json；空 = 不用）")
    ap.add_argument("--asr-soft", action="store_true", help="识别结果用 y_soft（老师分：干净原文在现用模型上的概率）当目标，没有 y_soft 的照旧用 y（D-017）")
    ap.add_argument("--asr-noise", type=float, default=0.0, help="语料每句按这个机会用混淆表改成听歪的样子（0 = 不改）")
    ap.add_argument("--asr-rep", type=int, default=1, help="每轮里老台词识别结果出现几次")
    ap.add_argument("--llama-check-only", action="store_true", help="llama.cpp 只做和 torch 的逐句核对，不全量打分（大模型在云端打太慢，本机补打）")
    ap.add_argument("--llama-cli", help="tests/host/intimacy_cli：打分阶段再用和 App 同一份 C++ 代码打一遍，结果写到 --out/llama/")
    ap.add_argument("--gguf", help="和 --llama-cli 一起用：转好的 GGUF")
    a = ap.parse_args()
    if a.threads:
        torch.set_num_threads(a.threads)
    torch.manual_seed(0)
    langs = tuple(a.langs.split(","))
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    neg_dir = Path(a.neg)
    if a.stream < 50000:
        print(f"注意：字幕流只有 {a.stream} 句（不到 5 万），“字幕每十万句误触发”估不准，只能当冒烟测试", flush=True)
    print(f"torch {torch.__version__} CPU {os.cpu_count()} 核，阶段 {a.phase}，语言 {','.join(langs)}", flush=True)
    sc = train(a, out, neg_dir, langs) if a.phase in ("all", "train") else None
    if a.phase in ("all", "score"):
        neg = score_all(sc or load_trained(out), a, out, neg_dir, langs)
        if a.llama_cli and a.gguf:
            check_llama(sc or load_trained(out), LlamaScorer(a.llama_cli, a.gguf, out / "head.json"), out, langs)
            if not a.llama_check_only:
                score_all(LlamaScorer(a.llama_cli, a.gguf, out / "head.json"), a, out / "llama", neg_dir, langs, neg)


if __name__ == "__main__":
    main()
