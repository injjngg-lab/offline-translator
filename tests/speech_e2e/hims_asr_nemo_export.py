"""把 Hugging Face 上的 NeMo 识别模型（.nemo）导出成 sherpa-onnx 格式（int8），给候选实测用。

照 sherpa-onnx 官方 scripts/nemo（v2.0.4）：
  - 转写器（RNNT / TDT，含混合 TDT+CTC 模型的转写器支）：parakeet-tdt-0.6b-v2/export_onnx.py、
    fast-conformer-hybrid-transducer-ctc/export-onnx-transducer-non-streaming.py
    → encoder.int8.onnx / decoder.int8.onnx / joiner.int8.onnx / tokens.txt（最后一行 <blk>）/ bpe.vocab（热词用）
    元数据写在 encoder 上：vocab_size、normalize_type、pred_rnn_layers、pred_hidden、subsampling_factor、feat_dim，
    TDT 模型另写 is_tdt=1（sherpa 2.0.4 只看 is_tdt 或 url 里有没有 "tdt" 来决定按 TDT 解码，不写就按普通 RNNT 解，结果全乱）。
  - CTC 支（混合模型的辅助 CTC 头）：fast-conformer-hybrid-transducer-ctc/export-onnx-ctc-non-streaming.py → model.int8.onnx
只在 CI 跑（要 huggingface.co、torch、nemo_toolkit[asr]、onnx、onnxruntime）。

用法：
  python3 hims_asr_nemo_export.py <HF repo> <输出目录> [tdt|ctc]   # 导出
  python3 hims_asr_nemo_export.py --fix-meta <sherpa 转写器目录>     # 只补 is_tdt 等元数据（第三方 sherpa 包用）
"""
import os
import re
import sys
from pathlib import Path


def add_meta(filename, meta, keep=True):
    """把 meta 写进 onnx 元数据（keep=True 保留原有的其它键）"""
    import onnx
    m = onnx.load(str(filename))
    old = {p.key: p.value for p in m.metadata_props} if keep else {}
    old.update({k: str(v) for k, v in meta.items()})
    while len(m.metadata_props):
        m.metadata_props.pop()
    for k, v in old.items():
        e = m.metadata_props.add()
        e.key, e.value = k, v
    onnx.save(m, str(filename))
    return old


def read_meta(filename):
    import onnx
    m = onnx.load(str(filename), load_external_data=False)
    return {p.key: p.value for p in m.metadata_props}


def joiner_out_dim(filename):
    import onnx
    m = onnx.load(str(filename), load_external_data=False)
    dims = m.graph.output[0].type.tensor_type.shape.dim
    v = dims[-1].dim_value if dims else 0
    return int(v or 0)


def fix_meta(d: Path):
    """第三方 sherpa 转写器包：joiner 输出维数 > 词表数 → 是 TDT（多出来的是时长），补 is_tdt=1。
    返回说明文字（打到日志里）。"""
    d = Path(d)
    enc = sorted(d.glob("encoder*.onnx"), key=lambda p: (".int8." not in p.name, len(p.name)))
    joi = sorted(d.glob("joiner*.onnx"), key=lambda p: (".int8." not in p.name, len(p.name)))
    if not enc or not joi:
        return "没有 encoder/joiner，不改"
    ntok = sum(1 for l in (d / "tokens.txt").read_text("utf-8").splitlines() if l.strip())
    out = joiner_out_dim(joi[0])
    msgs = []
    for e in enc:
        meta = read_meta(e)
        print(f"  {e.name} 原元数据：{meta}", flush=True)
        want = {}
        if out > ntok and meta.get("is_tdt") != "1" and "tdt" not in meta.get("url", ""):
            want["is_tdt"] = 1
        if "subsampling_factor" not in meta:
            want["subsampling_factor"] = 8
        if want:
            add_meta(e, want)
            msgs.append(f"{e.name} 补 {want}（joiner 输出 {out}，tokens {ntok}）")
    return "；".join(msgs) or f"元数据齐全（joiner 输出 {out}，tokens {ntok}）"


def _find_nemo(repo):
    if os.path.isfile(repo):   # 本地 .nemo（nemo-rel: 从 release 下载的微调模型）
        return repo
    from huggingface_hub import HfApi, hf_hub_download
    files = HfApi().list_repo_files(repo)
    print(f"  {repo} 文件：{files[:60]}", flush=True)
    nemo = sorted([f for f in files if f.endswith(".nemo")], key=lambda f: ("/" in f, bool(re.search(r"warmup|phase[A-Z0-9]|ckpt|epoch", f)), len(f)))   # 跳过训练中间产物（如 Koochik 仓库的 phaseA_rnnt_warmup.nemo）
    if not nemo:
        raise FileNotFoundError(f"{repo} 里没有 .nemo")
    for f in files:   # 许可/说明一并存下来备查
        if re.match(r"(README\.md|LICENSE.*|NOTICE.*|training_config\.json)$", f):
            try:
                p = hf_hub_download(repo, f)
                print(f"--- {f} ---\n{Path(p).read_text('utf-8', 'replace')[:3000]}", flush=True)
            except Exception as e:  # noqa
                print(f"  读不了 {f}：{e}", flush=True)
    return hf_hub_download(repo, nemo[0])


def convert(repo, out, head="tdt"):
    import nemo.collections.asr as nemo_asr
    import torch
    from onnxruntime.quantization import QuantType, quantize_dynamic

    out = Path(out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    path = _find_nemo(repo)
    m = nemo_asr.models.ASRModel.restore_from(restore_path=path, map_location="cpu")
    m.eval()
    cls = type(m).__name__
    pre = m.cfg.preprocessor
    print(f"类 {cls}；前端 {pre}", flush=True)
    hybrid = hasattr(m, "ctc_decoder")
    vocab = list(m.joint.vocabulary) if hasattr(m, "joint") else list(m.decoder.vocabulary)
    with open(out / "tokens.txt", "w", encoding="utf-8") as f:
        for i, s in enumerate(vocab):
            f.write(f"{s} {i}\n")
        f.write(f"<blk> {len(vocab)}\n")
    try:   # 热词（modified_beam_search + hotwords_file，modeling_unit=bpe）要 bpe.vocab
        sp = m.tokenizer.tokenizer
        with open(out / "bpe.vocab", "w", encoding="utf-8") as f:
            for i in range(sp.get_piece_size()):
                f.write(f"{sp.id_to_piece(i)}\t{sp.get_score(i)}\n")
    except Exception as e:  # noqa
        print(f"  生成 bpe.vocab 失败（热词用不了）：{e}", flush=True)
    norm = pre.get("normalize", "") or ""
    if norm == "NA":
        norm = ""
    feat = int(pre.get("features", pre.get("n_mels", 80)) or 80)
    sub = int(m.cfg.encoder.get("subsampling_factor", 8) or 8)
    url = f"https://huggingface.co/{repo}"
    cwd = os.getcwd()
    os.chdir(out)   # NeMo export 在当前目录写临时文件
    try:
        with torch.no_grad():
            if head == "ctc":
                if not hybrid:
                    raise ValueError(f"{cls} 没有 CTC 头")
                m.change_decoding_strategy(decoder_type="ctc")
                m.set_export_config({"decoder_type": "ctc"})
                m.export("model.onnx")
                meta = dict(vocab_size=m.ctc_decoder.vocab_size if hasattr(m.ctc_decoder, "vocab_size") else len(vocab),
                            normalize_type=norm, subsampling_factor=sub, model_type="EncDecHybridRNNTCTCBPEModel",
                            version="1", model_author="NeMo", url=url, feat_dim=feat,
                            comment="Only the CTC branch is exported")
                add_meta("model.onnx", meta, keep=False)
                quantize_dynamic(model_input="model.onnx", model_output="model.int8.onnx", weight_type=QuantType.QUInt8)
                add_meta("model.int8.onnx", meta, keep=False)
                os.remove("model.onnx")
            else:
                if hybrid:
                    m.change_decoding_strategy(decoder_type="rnnt")
                    m.set_export_config({"decoder_type": "rnnt"})
                m.encoder.export("encoder.onnx")
                m.decoder.export("decoder.onnx")
                m.joint.export("joiner.onnx")
                n_dur = int(getattr(m.joint, "num_extra_outputs", 0) or 0)
                durs = list(m.cfg.get("model_defaults", {}).get("tdt_durations", []) or [])
                is_tdt = int(n_dur > 0 or bool(durs))
                print(f"  TDT：{bool(is_tdt)}（时长 {durs}，joint 额外输出 {n_dur}）", flush=True)
                meta = dict(vocab_size=m.decoder.vocab_size, normalize_type=norm,
                            pred_rnn_layers=m.decoder.pred_rnn_layers, pred_hidden=m.decoder.pred_hidden,
                            subsampling_factor=sub, model_type="EncDecHybridRNNTCTCBPEModel" if hybrid else "EncDecRNNTBPEModel",
                            version="2", model_author="NeMo", url=url, feat_dim=feat, is_tdt=is_tdt,
                            comment="Only the transducer branch is exported")
                for nm in ("encoder", "decoder", "joiner"):
                    quantize_dynamic(model_input=f"{nm}.onnx", model_output=f"{nm}.int8.onnx",
                                     weight_type=QuantType.QUInt8 if nm == "encoder" else QuantType.QInt8)
                add_meta("encoder.int8.onnx", meta, keep=False)
                for nm in ("encoder", "decoder", "joiner"):
                    os.remove(f"{nm}.onnx")
                for p in Path(".").glob("*.weights"):
                    p.unlink()
                print("  补元数据：", fix_meta(out), flush=True)
    finally:
        os.chdir(cwd)
    for p in out.iterdir():   # NeMo 导出留下的杂项
        if p.is_file() and not re.search(r"(\.int8\.onnx|tokens\.txt|bpe\.vocab)$", p.name):
            p.unlink()
    print(f"导出完成：{sorted((p.name, p.stat().st_size // 1000) for p in out.iterdir())}", flush=True)


if __name__ == "__main__":
    if sys.argv[1] == "--fix-meta":
        print(fix_meta(Path(sys.argv[2])))
    else:
        convert(sys.argv[1], Path(sys.argv[2]), sys.argv[3] if len(sys.argv) > 3 else "tdt")
