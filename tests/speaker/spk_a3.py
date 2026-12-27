"""A3：模拟“一台手机放中间、同一个房间”：同一段对话里每个人一条不同位置的房间混响（同一房间 RT60 0.5 s）+ 同一份底噪 15 dB，
把电话录音（每人各自手机，声道不同=偏容易）变得更像 App 实际收音。"""
import sys, json, collections, numpy as np, zlib
sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__))); sys.path.insert(0,__import__("os").path.join(__import__("os").path.dirname(__import__("os").path.abspath(__file__)),"..","speech_e2e"))
import acoustics as A
from spk_a import sessions, read, err
import sherpa_onnx as so
from scipy import signal
M="/tmp/spk/models"; S=sessions(); keys=sorted(S)
def room(k,v):
    rng=np.random.default_rng(zlib.crc32("|".join(k).encode()))
    hs={s:A.rir(0.5,rng,direct=rng.uniform(0.6,1.0)) for s in set(r["spk"] for r in v)}
    out={}
    for r in v:
        x=read(r["wav"]); y=signal.fftconvolve(x,hs[r["spk"]])[:len(x)].astype(np.float32)
        nz=A.pink(len(y),rng); y=y+nz*np.sqrt(np.mean(y**2)/np.mean(nz**2))/10**(15/20)
        out[r["wav"]]=y/max(1e-3,np.abs(y).max())*0.5
    return out
res={}
for model in sys.argv[1:]:
    ex=so.SpeakerEmbeddingExtractor(so.SpeakerEmbeddingExtractorConfig(model=f"{M}/{model}.onnx",num_threads=1))
    E={}
    for k in keys:
        for w,y in room(k,S[k]).items():
            s=ex.create_stream(); s.accept_waveform(16000,y); s.input_finished(); e=np.array(ex.compute(s)); E[w]=e/np.linalg.norm(e)
    def online(v,th,maxk=None):
        cents=[];lab=[]
        for r in v:
            e=E[r["wav"]]
            if cents:
                sc=[float(e@(c/np.linalg.norm(c))) for c in cents]; b=int(np.argmax(sc))
                if sc[b]>=th or r["dur"]<1.0 or (maxk and len(cents)>=maxk): cents[b]+=e*min(r["dur"],4); lab.append(b); continue
            cents.append(e*min(r["dur"],4)); lab.append(len(cents)-1)
        return lab
    def run(ks,th,mode):
        n=0;e=0;by=collections.defaultdict(lambda:[0,0])
        for k in ks:
            v=S[k]; tr=[r["spk"] for r in v]; mk={"base":None,"max3":3,"known":len(set(tr))}[mode]
            er=err(tr,online(v,th,mk)); e+=er*len(v); n+=len(v); by[k[0]][0]+=er*len(v); by[k[0]][1]+=len(v)
        return round(100*e/n,1),{l:round(100*a/b,1) for l,(a,b) in by.items()}
    ths=np.arange(0.2,0.8,0.025); r={}
    for mode in ("base","max3","known"):
        th=min(ths,key=lambda t:run(keys[0::2],t,mode)[0]); r[mode]=dict(th=round(float(th),3),test=run(keys[1::2],th,mode),all=run(keys,th,mode))
        print(model[:30],mode,r[mode],flush=True)
    res[model]=r
json.dump(res,open("/tmp/spk/res_a3.json","w"),ensure_ascii=False,indent=1)
