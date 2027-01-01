"""ft_cohere_nano_en.py 的本机快测（用户 12-24：每次先快速测一下没问题再正式测）：随机小模型 + 合成声音，不用显卡、不下载。

查得出：参数名、标签拼法、前后向、L2-SP、验证、挑最好一轮、保存再读回。查不出（留给 Kaggle 冒烟）：真模型能不能下、真对话模板、显存。
用法：python3 tests/kaggle/dryrun_nano.py <空的临时目录>   （要装 torch、transformers==5.27.1、soundfile、scipy、librosa）
"""
import json
import os
import sys
from pathlib import Path

import numpy as np
import soundfile as sf
import torch
from tokenizers import Tokenizer, decoders, models, pre_tokenizers
from transformers import (CohereAsrFeatureExtractor, CohereAsrV2Config, CohereAsrV2ForConditionalGeneration, CohereAsrV2Processor,
                          PreTrainedTokenizerFast)

HERE = Path(__file__).resolve().parent
D = Path(sys.argv[1]).resolve()
for k in ("model", "work", "tmp", "wav"):
    (D / k).mkdir(parents=True, exist_ok=True)

SP = ["<unk>", "<|x|>", "<pad>", "<|endoftext|>", "<|startoftranscript|>", "<|en|>", "<|verbatim|>"]
vocab = {t: i for i, t in enumerate(SP + ["▁"] + sorted(set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,?!'-")))}
t = Tokenizer(models.BPE(vocab=vocab, merges=[], unk_token="<unk>"))
t.pre_tokenizer = pre_tokenizers.Metaspace(prepend_scheme="never")
t.decoder = decoders.Metaspace(prepend_scheme="never")
tok = PreTrainedTokenizerFast(tokenizer_object=t, unk_token="<unk>", pad_token="<pad>", eos_token="<|endoftext|>",
                              bos_token="<|startoftranscript|>", additional_special_tokens=["<|x|>", "<|en|>", "<|verbatim|>"])
TPL = ("{% for m in messages %}{% if m['role'] == 'user' %}<|startoftranscript|>{% for c in m['content'] %}{% if c['type'] == 'text' %}"
       "<|{{ c['language'] }}|><|{{ c['transcript_mode'] }}|>{% endif %}{% endfor %}{% else %}{{ m['content'][0]['text'] }}<|endoftext|>{% endif %}{% endfor %}")
proc = CohereAsrV2Processor(CohereAsrFeatureExtractor(feature_size=128), tok, tok, chat_template=TPL)
proc.save_pretrained(D / "model")
torch.manual_seed(0)
n = len(tok)
cfg = CohereAsrV2Config(
    encoder_config=dict(hidden_size=64, num_hidden_layers=2, num_attention_heads=4, intermediate_size=96, subsampling_conv_channels=16),
    decoder_config=dict(vocab_size=n, hidden_size=64, intermediate_size=96, num_hidden_layers=1, num_attention_heads=4, num_key_value_heads=2,
                        head_dim=16, pad_token_id=vocab["<pad>"], bos_token_id=4, eos_token_id=3),
    alignment_head_config=dict(word_timestamp_layer=0, word_boundary_layer=1, vocab_size=n, hidden_size=16),
    vocab_size=n, decoder_start_token_id=vocab["▁"])
m = CohereAsrV2ForConditionalGeneration(cfg)
m.generation_config.suppress_tokens = [i for i in range(len(SP) + 1) if i != 3]   # 随机模型爱一直吐特殊符号，解出来是空的
m.save_pretrained(D / "model")

rng = np.random.default_rng(0)
rows = []
for i in range(60):
    x = (0.1 * rng.standard_normal(int(16000 * rng.uniform(1.5, 4)))).astype(np.float32)
    f = D / "wav" / f"{i}.wav"
    sf.write(f, x, 16000)
    rows.append(dict(path=str(f), dur=len(x) / 16000, ref="Hello there, how are you?", src="syn",
                     # 三分之一当母语远讲包、六分之一当口音包：走“人工文字、真远讲、按场次/说话人留验证”那条路
                     **(dict(kind="native", exact=True, far=str(f), ses=["S24", "S03"][i % 2], spk="p") if i % 3 == 0 else
                        dict(kind="accent", exact=True, far=None, ses=None, spk=f"s{i % 5}") if i % 3 == 1 and i % 2 else {})))
(D / "data.json").write_text(json.dumps(rows))
os.environ.update(FT_LOCAL="1", FT_WORK=str(D / "work"), FT_TMP=str(D / "tmp"))
# 随机小模型的老师识别是乱码：max_teacher_wer 放到极大，只走流程
args = dict(smoke=True, steps=4, batch=4, accum=2, student=str(D / "model"), teacher=str(D / "model"), local_data=str(D / "data.json"),
            max_teacher_wer=1e9, pack_max_wer=1e9, **json.loads(os.environ.get("DRY_ARGS", "{}")))
# DRY_SCRIPT=ft_cohere_nano_inen.py 快测印度口音那份（12-29）：训练料 = 带 spk（对话号）的句子，母语护栏 = 几段波形
SCRIPT = os.environ.get("DRY_SCRIPT", "ft_cohere_nano_en.py")
if "inen" in SCRIPT:
    for i, r in enumerate(rows):
        r["spk"] = f"ep{i % 6}"
    (D / "data.json").write_text(json.dumps(rows))
    sf.write(D / "wav" / "nat.wav", (0.1 * rng.standard_normal(32000)).astype(np.float32), 16000)
    (D / "native.json").write_text(json.dumps([]))
    args = dict(smoke=True, steps=4, batch=4, accum=2, student=str(D / "model"), local_data=str(D / "data.json"),
                dev_episodes=1, max_style_wer=1e9, **json.loads(os.environ.get("DRY_ARGS", "{}")))
src = (HERE / SCRIPT).read_text(encoding="utf-8")
exec(compile(src, SCRIPT, "exec"), {"FT_ARGS": args, "__name__": "__main__"})
