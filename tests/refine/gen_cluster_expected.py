#!/usr/bin/env python3
"""生成 app/src/test/resources/refine_cluster_expected.json（RefineClusterTest 逐条核对 Kotlin 和 Python 一致）。
用 eval_cluster.py 缓存的“一台手机放中间”声纹（/tmp/spk/emb_room.npz）：挑几段真人对话（各语言，含整段分人改过在线结果的），
每段前 40 句；声纹保留 5 位小数再转成 float32（两边读进来完全一样）；另加几句故意去掉声纹的。
"""
import sys, os, json
import numpy as np
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, "..", "speaker")); sys.path.insert(0, H)
from spk_a import sessions
import offline_cluster as OC
import speaker_tracker as ST

E = np.load("/tmp/spk/emb_room.npz", allow_pickle=True)["E"].item()
S = sessions()


def online(embs, durs):
    t = ST.SpeakerTracker(OC.MAX_SPEAKERS); out = []
    for i, (e, d) in enumerate(zip(embs, durs)):
        if e is None: out.append(None); continue
        l, _ = t.classify(e, d); t.commit(i, l, e, d); out.append(l)
    return out


cases = []
for lang in ("zh", "en", "hi", "ja", "ko"):
    picked = 0
    for k in sorted(S):
        if k[0] != lang or picked >= (2 if lang in ("zh", "en") else 1):
            continue
        v = S[k][:40]
        embs = [[float(np.float32(round(float(x), 5))) for x in E[r["wav"]]] for r in v]
        durs = [round(float(r["dur"]), 3) for r in v]
        if picked == 1:
            for i in (3, 17, 18):
                if i < len(embs): embs[i] = None
        lab = OC.cluster(embs, durs)
        cases.append(dict(dialog=f"{lang}-{picked}", embs=[None if e is None else [round(x, 5) for x in e] for e in embs], durs=durs, labels=lab,
                          online=online(embs, durs)))
        picked += 1
root = dict(max_speakers=OC.MAX_SPEAKERS, min_share=OC.MIN_SHARE, refine_passes=OC.REFINE_PASSES, min_reliable=OC.MIN_RELIABLE,
            weight_cap=OC.WEIGHT_CAP, cases=cases)
p = os.path.join(H, "..", "..", "app", "src", "test", "resources", "refine_cluster_expected.json")
json.dump(root, open(p, "w"), ensure_ascii=False, separators=(",", ":"))
print(p, os.path.getsize(p), [(c["dialog"], c["labels"] != [x for x in c["online"]]) for c in cases])
