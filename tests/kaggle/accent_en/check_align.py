"""核对训练录音和文字对不对得上：用 App 的 Nano / VoxNexus 识别一遍，看和给的文字差多少（D-014E）。

用法：python3 tests/kaggle/accent_en/check_align.py 清单.jsonl 声音目录 模型目录 [cohere2nano-en-cap|voxnexus-en] [最多几句]
清单每行 {id, wav, text}；差太多的多半是文字没对上（或口音太重），要逐句看，不能直接拿来训。
"""
import json
import re
import statistics
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "speech_e2e"))
import numpy as np  # noqa: E402
import soundfile as sf  # noqa: E402
from scipy import signal  # noqa: E402

import hims_asr as h  # noqa: E402


def clean(t):
    t = re.sub(r"<Speaker\d+>:|[<\[(][^>\])]*[>\])]|#\w*|!", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def main():
    man, root, models = sys.argv[1:4]
    key = sys.argv[4] if len(sys.argv) > 4 else "cohere2nano-en-cap"
    n = int(sys.argv[5]) if len(sys.argv) > 5 else 10 ** 9
    c = next(x for x in h.cands_for("en", [key]))
    rec = h.Rec(c, Path(models) / c["opts"].get("dir", key), "en", 4)
    out = []
    for line in list(open(man, encoding="utf-8"))[:n]:
        d = json.loads(line)
        x, sr = sf.read(Path(root) / d["wav"], dtype="float32")
        x = x.mean(axis=1) if x.ndim > 1 else x
        if sr != 16000:
            x = signal.resample_poly(x, 16000, sr).astype(np.float32)
        r = dict(text=clean(d["text"]), hyp=h.post(rec.decode(x), "en", c), corpus="x", audio_s=1, asr_s=1)
        h.score_rows([r], "en")
        out.append((r["_wer"], d["id"], r["text"], r["hyp"]))
    w = [o[0] for o in out]
    print(f"{man} {key}：{len(w)} 句，平均差 {100 * statistics.mean(w):.1f}%，中位 {100 * statistics.median(w):.1f}%，"
          f"差 ≤25% 的占 {100 * sum(v <= .25 for v in w) / len(w):.0f}%，差 >60% 的占 {100 * sum(v > .6 for v in w) / len(w):.0f}%")
    out.sort()
    for i in sorted({0, len(out) // 3, len(out) // 2, 2 * len(out) // 3, *range(max(0, len(out) - 8), len(out))}):
        print(f"  {out[i][0]:.2f} {out[i][1]} | {out[i][2][:160]} | {out[i][3][:160]}")


if __name__ == "__main__":
    main()
