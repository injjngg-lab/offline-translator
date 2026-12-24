"""C：能不能发现“两人同时说”（好提示用户重说/标“可能不准”）：sherpa 自带 pyannote 分段 3.0 + 声纹，整段分人，看有没有两个人的段重叠。"""
import json, sys, time, numpy as np, sherpa_onnx as so
sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__))); from spk_a import read
M="/tmp/spk/models"
B=json.load(open("/tmp/spk/res_b.json")); cases=B["cases"]
cfg=so.OfflineSpeakerDiarizationConfig(
    segmentation=so.OfflineSpeakerSegmentationModelConfig(pyannote=so.OfflineSpeakerSegmentationPyannoteModelConfig(model=f"{M}/sherpa-onnx-pyannote-segmentation-3-0/model.onnx"),num_threads=2),
    embedding=so.SpeakerEmbeddingExtractorConfig(model=f"{M}/3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx",num_threads=2),
    clustering=so.FastClusteringConfig(threshold=0.5),min_duration_on=0.2,min_duration_off=0.3)
sd=so.OfflineSpeakerDiarization(cfg)
def overlap(x):
    segs=sd.process(x).sort_by_start_time()
    s=[(g.start,g.end,g.speaker) for g in segs]; ov=0
    for i in range(len(s)):
        for j in range(i+1,len(s)):
            if s[i][2]!=s[j][2]: ov=max(ov,min(s[i][1],s[j][1])-max(s[i][0],s[j][0]))
    return ov, len(set(g[2] for g in s))
rms=lambda a:np.sqrt(np.mean(a**2))+1e-9
res={k:[] for k in ("clean","mix0","mix6","mix12")}; T=[]
for c in cases[::2]:
    t=read(c["t"]); i=read(c["i"])
    a=time.perf_counter(); res["clean"].append(overlap(t)); T.append(((time.perf_counter()-a)*1000,len(t)/16000))
    for sir in (0,6,12):
        off=int(c["off"]*len(t)); ii=np.zeros_like(t); seg=i[:len(t)-off]; ii[off:off+len(seg)]=seg
        ii=ii*rms(t)/rms(seg)/(10**(sir/20)); mix=t+ii; mix=mix/max(1,np.abs(mix).max()/0.99)
        res[f"mix{sir}"].append(overlap(mix))
out={}
for k,v in res.items():
    out[k]={"两人重叠≥0.3秒":round(100*np.mean([o>=0.3 for o,n in v]),1),"判出≥2人":round(100*np.mean([n>=2 for o,n in v]),1)}
out["ms_per_s"]=sum(a for a,b in T)/sum(b for a,b in T); out["n"]=len(res["clean"])
print(json.dumps(out,ensure_ascii=False,indent=1)); json.dump(out,open("/tmp/spk/res_c.json","w"),ensure_ascii=False,indent=1)
