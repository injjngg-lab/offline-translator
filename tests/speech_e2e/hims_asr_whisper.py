"""把 Hugging Face 上的 Whisper 微调模型（transformers 格式）转换成 sherpa-onnx 2.0.4 能加载的 int8 模型。

步骤：transformers 读权重 → 改名成 OpenAI whisper 格式（.pt）→ 用 sherpa-onnx v2.0.4 官方 scripts/whisper/export-onnx.py
导出 encoder/decoder（带 sherpa 需要的元数据）→ onnxruntime 动态量化 int8 → 只留 int8 + tokens.txt。
需要：torch（CPU）、transformers、openai-whisper、onnx、onnxruntime。只在 CI 里跑（要访问 huggingface.co）。

用法：python3 hims_asr_whisper.py <HF repo> <tiny|base|small|medium|turbo> <输出目录>
"""
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

EXPORT_URL = "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v2.0.4/scripts/whisper/export-onnx.py"
STD_VOCAB = {80: 51865, 128: 51866}   # 多语 Whisper 标准词表大小（large-v3/turbo 多了粤语）


def rename(k):
    k = k.replace("encoder.layer_norm.", "encoder.ln_post.").replace("decoder.layer_norm.", "decoder.ln.")
    k = k.replace("encoder.embed_positions.weight", "encoder.positional_embedding")
    k = k.replace("decoder.embed_positions.weight", "decoder.positional_embedding")
    k = k.replace("decoder.embed_tokens.", "decoder.token_embedding.")
    k = k.replace(".layers.", ".blocks.")
    k = k.replace(".self_attn_layer_norm.", ".attn_ln.").replace(".encoder_attn_layer_norm.", ".cross_attn_ln.")
    k = k.replace(".final_layer_norm.", ".mlp_ln.")
    k = k.replace(".self_attn.", ".attn.").replace(".encoder_attn.", ".cross_attn.")
    k = k.replace(".q_proj.", ".query.").replace(".k_proj.", ".key.").replace(".v_proj.", ".value.").replace(".out_proj.", ".out.")
    k = k.replace(".fc1.", ".mlp.0.").replace(".fc2.", ".mlp.2.")
    return k


def hf_to_openai(repo, out_pt):
    import torch
    import whisper
    from transformers import WhisperForConditionalGeneration, WhisperTokenizer
    m = WhisperForConditionalGeneration.from_pretrained(repo, torch_dtype=torch.float32)
    cfg = m.config
    dims = dict(n_mels=cfg.num_mel_bins, n_vocab=cfg.vocab_size, n_audio_ctx=cfg.max_source_positions,
                n_audio_state=cfg.d_model, n_audio_head=cfg.encoder_attention_heads, n_audio_layer=cfg.encoder_layers,
                n_text_ctx=cfg.max_target_positions, n_text_state=cfg.d_model, n_text_head=cfg.decoder_attention_heads,
                n_text_layer=cfg.decoder_layers)
    print("  HF 配置：", json.dumps(dims), flush=True)
    sd = {rename(k): v.detach() for k, v in m.model.state_dict().items()}   # 不复制，省内存（turbo/medium 全精度 3 GB）
    std = STD_VOCAB[dims["n_mels"]]
    if dims["n_vocab"] > std:
        # 自加的词元（如 mesolitica 的 <|transcribeprecise|>）排在最后：截掉，保持标准特殊词元编号
        print(f"  词表 {dims['n_vocab']} > 标准 {std}，截掉末尾 {dims['n_vocab'] - std} 个自加词元", flush=True)
        sd["decoder.token_embedding.weight"] = sd["decoder.token_embedding.weight"][:std].clone()
        dims["n_vocab"] = std
    # 核对特殊词元编号和 OpenAI 分词器一致（不一致说明自加词元插在中间，转换出来会乱码）
    try:
        hf_tok = WhisperTokenizer.from_pretrained(repo)
        oa = whisper.tokenizer.get_tokenizer(True, num_languages=dims["n_vocab"] - 51765 - 1)
        for name, tid in [("<|transcribe|>", oa.transcribe), ("<|notimestamps|>", oa.no_timestamps), ("<|hi|>", oa.to_language_token("hi")),
                          ("<|ms|>", oa.to_language_token("ms")), ("<|endoftext|>", oa.eot), ("<|startoftranscript|>", oa.sot)]:
            h = hf_tok.convert_tokens_to_ids(name)
            print(f"  {name}: HF {h} / OpenAI {tid}", flush=True)
            if h != tid:
                raise RuntimeError(f"特殊词元编号不一致：{name} HF={h} OpenAI={tid}")
        added = getattr(hf_tok, "added_tokens_encoder", {})
        extra = {k: v for k, v in added.items() if v >= dims["n_vocab"]}
        if extra:
            print("  截掉的自加词元：", extra, flush=True)
    except RuntimeError:
        raise
    except Exception as e:  # noqa  分词器读不了不致命
        print(f"  （没核对分词器：{e}）", flush=True)
    model = whisper.model.Whisper(whisper.model.ModelDimensions(**dims))
    missing, unexpected = model.load_state_dict(sd, strict=False)
    missing = [k for k in missing if k not in ("alignment_heads", "decoder.mask")]
    if missing or unexpected:
        raise RuntimeError(f"权重对不上：缺 {missing[:10]} 多 {unexpected[:10]}")
    del sd, m
    import gc
    gc.collect()
    torch.save({"dims": dims, "model_state_dict": model.state_dict()}, out_pt)


def convert(repo, base, out_dir: Path):
    out_dir = Path(out_dir).resolve()
    work = Path(tempfile.mkdtemp(prefix="whisper-export-", dir=str(out_dir.parent)))
    try:
        pt = work / "model.pt"
        print(f"  转换 {repo}（{base}）→ {pt}", flush=True)
        # 单独进程做，转完内存全部还回去（大模型导出时内存紧）
        subprocess.run([sys.executable, str(Path(__file__).resolve()), "--to-openai", repo, str(pt)], check=True)
        exp = work / "export_onnx.py"
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", str(exp), EXPORT_URL], check=True)
        # 用官方导出脚本，只把“读模型”和“参数”换掉
        drv = work / "drive.py"
        drv.write_text(f"""
import sys, argparse, whisper
sys.argv = ["export-onnx.py", "--model", {base!r}]
spec = __import__("importlib.util").util.spec_from_file_location("export_onnx", {str(exp)!r})
mod = __import__("importlib.util").util.module_from_spec(spec)
spec.loader.exec_module(mod)
mod.load_model = lambda name: whisper.load_model({str(pt)!r}, device="cpu")
import torch
torch.set_num_threads(4)
from whisper.model import disable_sdpa
with disable_sdpa():
    mod.main()
""", encoding="utf-8")
        subprocess.run([sys.executable, str(drv)], cwd=str(work), check=True)
        out_dir.mkdir(parents=True, exist_ok=True)
        for f in [f"{base}-encoder.int8.onnx", f"{base}-decoder.int8.onnx", f"{base}-tokens.txt"]:
            shutil.move(str(work / f), str(out_dir / f))
        # int8 文件若引用外部权重（大模型），一起搬
        for f in work.glob(f"{base}-*.int8*.weights"):
            shutil.move(str(f), str(out_dir / f.name))
        (out_dir / "SOURCE.txt").write_text(f"https://huggingface.co/{repo}\n转换：tests/speech_e2e/hims_asr_whisper.py（sherpa-onnx v2.0.4 export-onnx.py，int8）\n",
                                            encoding="utf-8")
        print("  完成：", sorted((p.name, p.stat().st_size // 1000000) for p in out_dir.iterdir()), flush=True)
    finally:
        shutil.rmtree(work, ignore_errors=True)
        cache = Path(os.environ.get("HF_HOME", Path.home() / ".cache/huggingface")) / "hub"
        for d in cache.glob("models--" + repo.replace("/", "--")):
            shutil.rmtree(d, ignore_errors=True)


if __name__ == "__main__":
    if sys.argv[1] == "--to-openai":
        hf_to_openai(sys.argv[2], sys.argv[3])
    else:
        convert(sys.argv[1], sys.argv[2], Path(sys.argv[3]))
