"""在 CPU 上用 LoRA 微调 Hy-MT3-1.8B（只训上面几层：下面的层不用反向传播，省一半多时间），限时，合并后存成 HF 格式。
  python3 tests/distill/train_lora.py --model hf --data train.jsonl --out merged --minutes 200 --top-layers 8
样本：user=App 的提示词（同一套聊天模板），只对 assistant 的译文算损失。按长度分组，批大小按词元数凑。
"""
import argparse
import json
import math
import random
import time
from pathlib import Path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--minutes", type=float, default=200)
    ap.add_argument("--top-layers", type=int, default=8)
    ap.add_argument("--rank", type=int, default=16)
    ap.add_argument("--lr", type=float, default=2e-4)
    ap.add_argument("--epochs", type=float, default=1.0)
    ap.add_argument("--tokens-per-batch", type=int, default=1024)
    ap.add_argument("--threads", type=int, default=0)
    ap.add_argument("--seed", type=int, default=16)
    a = ap.parse_args()
    import torch
    from peft import LoraConfig, get_peft_model
    from transformers import AutoModelForCausalLM, AutoTokenizer
    torch.manual_seed(a.seed)
    if a.threads:
        torch.set_num_threads(a.threads)
    tok = AutoTokenizer.from_pretrained(a.model)
    model = AutoModelForCausalLM.from_pretrained(a.model, dtype=torch.float32)
    model.config.use_cache = False
    n_layers = model.config.num_hidden_layers
    layers = list(range(n_layers - a.top_layers, n_layers))
    cfg = LoraConfig(r=a.rank, lora_alpha=2 * a.rank, lora_dropout=0.05, layers_to_transform=layers,
                     target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"],
                     task_type="CAUSAL_LM")
    model = get_peft_model(model, cfg)
    model.print_trainable_parameters()

    # 译文后面接什么（结束标记）按聊天模板自己算：渲染一段带 assistant 回答的对话，取回答后面的部分；
    # 前面部分必须和 add_generation_prompt 的提示词一致，否则训练和 App 推理的格式对不上
    probe = "QQXQQ"
    full = tok.apply_chat_template([{"role": "user", "content": "hi"}, {"role": "assistant", "content": probe}], tokenize=False)
    head = tok.apply_chat_template([{"role": "user", "content": "hi"}], tokenize=False, add_generation_prompt=True)
    eos = (full.split(probe, 1)[1] if probe in full else "") or tok.eos_token or ""
    if not full.startswith(head):
        print(f"注意：带回答的模板前缀和推理提示词不一致\n{full!r}\n{head!r}", flush=True)
    print(f"结束标记：{eos!r}", flush=True)
    rows = [json.loads(l) for l in open(a.data, encoding="utf-8")]
    data, dropped = [], 0
    for r in rows:
        p = tok.apply_chat_template([{"role": "user", "content": r["user"]}], tokenize=False, add_generation_prompt=True)
        pi = tok(p, add_special_tokens=False)["input_ids"]
        ti = tok(r["target"] + eos, add_special_tokens=False)["input_ids"]
        # 超过 256 词元的整条不要：以前截断后译文全被切掉，一批里全是 -100，损失 0/0=nan，权重随之全坏（s1n 第 ~105 步）
        if len(pi) + len(ti) > 256:
            dropped += 1
            continue
        data.append((pi + ti, [-100] * len(pi) + ti))
    print(f"超长丢掉 {dropped} 条", flush=True)
    print(f"样本 {len(data)}，平均 {sum(len(d[0]) for d in data) / max(1, len(data)):.0f} 词元；示例：\n{p}{rows[-1]['target']}{eos}", flush=True)

    rng = random.Random(a.seed)

    def batches():
        idx = sorted(range(len(data)), key=lambda i: len(data[i][0]) + rng.random())
        out, cur, mx = [], [], 0
        for i in idx:
            m = max(mx, len(data[i][0]))
            if cur and m * (len(cur) + 1) > a.tokens_per_batch:
                out.append(cur)
                cur, m = [], len(data[i][0])
            cur.append(i)
            mx = m
        if cur:
            out.append(cur)
        rng.shuffle(out)
        return out

    epoch_batches = batches()
    total = max(1, int(len(epoch_batches) * a.epochs))
    opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=a.lr, weight_decay=0.0)
    warm = max(1, total // 20)
    sched = torch.optim.lr_scheduler.LambdaLR(
        opt, lambda s: min(1.0, (s + 1) / warm) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / total))))
    pad = tok.pad_token_id if tok.pad_token_id is not None else 0
    model.train()
    t0, step, seen_tok, ema = time.time(), 0, 0, None
    deadline = t0 + a.minutes * 60
    order = []
    while len(order) < total:
        order += batches()
    for b in order[:total]:
        L = max(len(data[i][0]) for i in b)
        ids = torch.full((len(b), L), pad, dtype=torch.long)
        lab = torch.full((len(b), L), -100, dtype=torch.long)
        att = torch.zeros((len(b), L), dtype=torch.long)
        for k, i in enumerate(b):
            x, y = data[i]
            ids[k, :len(x)] = torch.tensor(x)
            lab[k, :len(y)] = torch.tensor(y)
            att[k, :len(x)] = 1
        loss = model(input_ids=ids, attention_mask=att, labels=lab).loss
        if not torch.isfinite(loss):   # 保险：坏批次跳过，不让 nan 进权重
            opt.zero_grad(set_to_none=True)
            print(f"步 {step + 1} 损失非有限值，跳过这一批", flush=True)
            step += 1
            sched.step()
            continue
        loss.backward()
        torch.nn.utils.clip_grad_norm_([p for p in model.parameters() if p.requires_grad], 1.0)
        opt.step()
        sched.step()
        opt.zero_grad(set_to_none=True)
        step += 1
        seen_tok += int(att.sum())
        ema = loss.item() if ema is None else 0.95 * ema + 0.05 * loss.item()
        if step % 10 == 0 or step == 1:
            el = time.time() - t0
            print(f"步 {step}/{total} 损失 {ema:.3f} 已用 {el / 60:.1f} 分钟，{seen_tok / el:.0f} 词元/秒", flush=True)
        if time.time() > deadline:
            print(f"到时间，停在第 {step}/{total} 步", flush=True)
            break
    model.save_pretrained(a.out + "-lora")   # 先存 LoRA 本身（几十 MB），后面合并/转换出错也不用重训
    model = model.merge_and_unload()
    model = model.to(torch.bfloat16)
    Path(a.out).mkdir(parents=True, exist_ok=True)
    model.save_pretrained(a.out, safe_serialization=True)
    # 不用 tok.save_pretrained：新版 transformers 存出来的分词器类名（TokenizersBackend）llama.cpp 转换脚本不认；
    # 分词器、配置一律拷原版文件（权重名和结构没变）
    import shutil
    for f in ("config.json", "generation_config.json", "tokenizer.json", "tokenizer_config.json", "special_tokens_map.json",
              "chat_template.jinja"):
        if (Path(a.model) / f).exists():
            shutil.copy(Path(a.model) / f, Path(a.out) / f)
    json.dump({"steps": step, "total": total, "loss_ema": ema, "minutes": (time.time() - t0) / 60, "samples": len(data),
               "top_layers": a.top_layers, "rank": a.rank, "lr": a.lr}, open(Path(a.out) / "distill_info.json", "w"),
              ensure_ascii=False)


if __name__ == "__main__":
    main()
