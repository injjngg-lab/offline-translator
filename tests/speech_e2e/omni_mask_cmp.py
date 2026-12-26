# 本地实验脚本（12-14）：比较 Omnilingual 原版与“只许天城文”偏置版在 real-hi 上的词错误率。路径写死 /tmp/e2e，换环境要改。
import sys, json, time, re, unicodedata, collections, numpy as np
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
import app_chain as ac, acoustics, e2e_bench as eb, sherpa_onnx as so
from pathlib import Path
lang = sys.argv[1]; dirs = sys.argv[2].split(","); per = int(sys.argv[3]); conds = sys.argv[4].split(",") if len(sys.argv) > 4 else ["clean"]
data = Path('/tmp/e2e/data'); models = Path('/tmp/e2e/models')
items = eb.load_items(data, lang, per)
vad = str(models / 'silero_vad.onnx')
def hnorm(s):
    s = unicodedata.normalize("NFC", s).replace("़", "").replace("ँ", "ं").replace("‍", "").replace("‌", "")
    return s
recs = {}
for d in dirs:
    p = models / d
    tok = str(p / "tokens.txt")
    onnxf = next(p.glob("model*.onnx"))
    recs[d] = so.OfflineRecognizer.from_omnilingual_asr_ctc(model=str(onnxf), tokens=tok, num_threads=4)
pool = [eb.read_wav(x['wav_path']) for x in items[:20]]
res = collections.defaultdict(lambda: [0, 0, 0.0, 0.0])
bycorp = collections.defaultdict(lambda: [0, 0])
ex = []
for it in items:
    w = eb.read_wav(it['wav_path'])
    for cond in conds:
        segs = ac.vad_segments(acoustics.apply(w, cond, it['id'], pool), vad)
        for d in dirs:
            t0 = time.time()
            hyp = ac.join_recognized([ac.cleanup(ac.decode(recs[d], s)[0], lang) for s in segs], lang)
            dt = time.time() - t0
            r, h = eb.norm_tokens(hnorm(it['text']), lang), eb.norm_tokens(hnorm(hyp), lang)
            e = sum(eb.edit_ops(r, h))
            a = res[(cond, d)]; a[0] += e; a[1] += len(r); a[2] += dt; a[3] += sum(len(s) for s in segs) / 16000
            b = bycorp[(cond, d, it['corpus'])]; b[0] += e; b[1] += len(r)
            if d == dirs[-1] and cond == conds[0] and len(ex) < 8 and e / max(len(r), 1) > 0.4:
                ex.append((it['text'][:70], hyp[:70]))
for k, (e, n, t, au) in sorted(res.items()):
    print(k, f"WER {100*e/n:.1f}  rtf {t/au:.3f}")
for k, (e, n) in sorted(bycorp.items()):
    print("  ", k, f"{100*e/n:.1f}")
for a, b in ex: print("  ex:", a, "=>", b)
