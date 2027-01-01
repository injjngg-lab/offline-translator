"""越南语识别热词开/关对比（D-001O，12-24）：同一个 Zipformer 越南语模型、同样束宽 4，只差有没有成人词热词。
data 目录和整链路一样（data/real/vi、data/synth/vi 的 manifest.jsonl）；cond=noisy 时加 10 dB 白噪声。
用法：python3 tests/speech_e2e/vi_hotword_ab.py hw|no clean|noisy 数据目录 模型目录 结果.json
结果每条 {id, src, style, text, hyp}，两份结果按 id 对齐比错误率、看凭空冒出的热词。
"""
import json
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import sherpa_onnx as so
import soundfile as sf

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/asr"


def main():
    mode, cond, data, model, out = sys.argv[1:6]
    m = Path(model)
    kw = dict(encoder=str(next(m.glob("*encoder*.onnx"))), decoder=str(next(m.glob("*decoder*.onnx"))),
              joiner=str(next(m.glob("*joiner*.onnx"))), tokens=str(m / "tokens.txt"), num_threads=1, model_type="transducer",
              decoding_method="modified_beam_search", max_active_paths=4, hotwords_score=2.0, modeling_unit="bpe",
              bpe_vocab=str(ASSETS / "zipformer-vi-30M.bpe.vocab"))
    if mode == "hw":
        kw["hotwords_file"] = str(ASSETS / "hotwords-vi.txt")
    items = []
    for src in ("real", "synth"):
        d = Path(data) / src / "vi"
        if not (d / "manifest.jsonl").exists():
            continue
        for line in open(d / "manifest.jsonl", encoding="utf-8"):
            r = json.loads(line)
            if (r.get("check_err") or 0) > 0.15:
                continue
            items.append(dict(r, src=src, wav=str(d / r["wav"])))
    recs = [so.OfflineRecognizer.from_transducer(**kw) for _ in range(4)]

    def go(i):
        r = items[i]
        w, sr = sf.read(r["wav"], dtype="float32")
        if w.ndim > 1:
            w = w.mean(1)
        if sr != 16000:
            w = np.interp(np.linspace(0, len(w) - 1, int(len(w) * 16000 / sr)), np.arange(len(w)), w).astype(np.float32)
        if cond == "noisy":
            p = np.mean(w ** 2) + 1e-9
            w = (w + np.random.default_rng(i).normal(0, np.sqrt(p / 10), len(w))).astype(np.float32)
        rec = recs[i % 4]
        s = rec.create_stream()
        s.accept_waveform(16000, w)
        rec.decode_stream(s)
        return dict(id=r["id"], src=r["src"], style=r.get("style"), text=r["text"], hyp=s.result.text)

    with ThreadPoolExecutor(4) as ex:
        res = list(ex.map(go, range(len(items))))
    Path(out).write_text(json.dumps(res, ensure_ascii=False), encoding="utf-8")
    print(len(res))


if __name__ == "__main__":
    main()
