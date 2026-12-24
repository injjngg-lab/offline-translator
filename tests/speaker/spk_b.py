"""实测 B：两人同时说话（声音叠在一起）时识别错多少；VoxLock 录过目标人声纹后提取，能救回多少。识别用 App 现用的 SenseVoice。"""
import json, sys, time, random, re, collections, os
import numpy as np, sherpa_onnx as so
sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__))); from spk_a import sessions, read
M="/tmp/spk/models"; SV=f"{M}/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
VL=f"{M}/sherpa-onnx-voxlock-int8"
rec=so.OfflineRecognizer.from_sense_voice(model=f"{SV}/model.int8.onnx",tokens=f"{SV}/tokens.txt",num_threads=2,use_itn=False,language="auto")
def asr(x):
    s=rec.create_stream(); s.accept_waveform(16000,x); rec.decode_stream(s); return s.result.text
def toks(t,lang):
    t=re.sub(r"<\|[^|]*\|>|\[[^\]]*\]|\([^)]*\)","",t.lower())
    t=re.sub(r"[^\w\s']","",t)
    return list(t.replace(" ","")) if lang=="zh" else t.split()
def ed(a,b):
    d=list(range(len(b)+1))
    for i in range(1,len(a)+1):
        p=d[:]; d[0]=i
        for j in range(1,len(b)+1): d[j]=min(p[j]+1,d[j-1]+1,p[j-1]+(a[i-1]!=b[j-1]))
    return d[-1]
txt={}
for l in ("en","zh"):
    for x in open(f"/tmp/spk/data/{l}/manifest.jsonl"):
        r=json.loads(x); txt[f"/tmp/spk/data/{l}/{r['wav']}"]=r["text"]
S=sessions(); rnd=random.Random(7)
pool={l:[(k,v) for k,v in S.items() if k[0]==l] for l in ("zh","en")}
def pick_target(l):
    while True:
        k,v=rnd.choice(pool[l]); r=rnd.choice(v)
        if not 2.0<=r["dur"]<=7: continue
        others=[o for o in v if o["spk"]==r["spk"] and o is not r and o["dur"]>=1.5]
        if sum(o["dur"] for o in others)<4: continue
        intf=[o for o in v if o["spk"]!=r["spk"] and o["dur"]>=1.5]
        if not intf: continue
        return k,v,r,others,intf
cases=[]
N=int(os.environ.get("N","50"))
for tl,il in (("zh","zh"),("en","en"),("zh","en"),("en","zh")):
    for _ in range(N):
        k,v,r,others,intf=pick_target(tl)
        if il==tl: i=rnd.choice(intf)
        else:
            while True:
                kk,vv=rnd.choice(pool[il]); cand=[o for o in vv if o["dur"]>=1.5]
                if cand: i=rnd.choice(cand); break
        rnd.shuffle(others); enr=[];tot=0
        for o in others:
            enr.append(o["wav"]); tot+=o["dur"]
            if tot>=6: break
        cases.append(dict(tl=tl,il=il,t=r["wav"],i=i["wav"],enr=enr,off=rnd.uniform(0,0.5)))
os.makedirs("/tmp/spk/enr",exist_ok=True)
dn_cache={}
def voxlock(key,enr,x):
    if key not in dn_cache:
        if len(dn_cache)>4: dn_cache.clear()
        p=f"/tmp/spk/enr/{abs(hash(key))}.wav"
        import soundfile as sf; sf.write(p,np.concatenate([read(w) for w in enr]),16000)
        mc=so.OfflineSpeechDenoiserModelConfig(num_threads=2)
        mc.voxlock=so.OfflineSpeechDenoiserVoxLockModelConfig(enroll_model=f"{VL}/enroll.onnx",chunk_model=f"{VL}/chunk_int8.onnx",voice_sample=p)
        dn_cache[key]=so.OfflineSpeechDenoiser(so.OfflineSpeechDenoiserConfig(model=mc))
    a=time.perf_counter(); out=dn_cache[key](x,16000); vt.append(((time.perf_counter()-a)*1000,len(x)/16000)); return np.asarray(out.samples,dtype=np.float32)
agg=collections.defaultdict(lambda:[0,0]); vt=[]; rows=[]
for c in cases:
    t=read(c["t"]); i=read(c["i"]); ref=toks(txt[c["t"]],c["tl"])
    rms=lambda a:np.sqrt(np.mean(a**2))+1e-9
    def add(name,hyp):
        h=toks(hyp,c["tl"]); e=ed(ref,h); agg[(c["tl"],c["il"],name)][0]+=e; agg[(c["tl"],c["il"],name)][1]+=len(ref); rows.append(dict(case=c["t"],cond=name,hyp=hyp,err=e,n=len(ref)))
    add("clean",asr(t))
    for sir in (0,6,12):
        off=int(c["off"]*len(t)); ii=np.zeros_like(t); seg=i[:len(t)-off]; ii[off:off+len(seg)]=seg
        ii=ii*rms(t)/rms(seg)/(10**(sir/20))
        mix=t+ii; mix=mix/max(1,np.abs(mix).max()/0.99)
        add(f"mix{sir}",asr(mix))
        y=voxlock("|".join(c["enr"]),c["enr"],mix)
        add(f"vox{sir}",asr(y))
    print(len(rows),file=sys.stderr,flush=True)
out={"|".join(k):round(100*e/n,1) for k,(e,n) in sorted(agg.items())}
out["voxlock_ms_per_s"]=sum(a for a,b in vt)/sum(b for a,b in vt)
print(json.dumps(out,ensure_ascii=False,indent=1))
json.dump(dict(summary=out,rows=rows,cases=cases),open("/tmp/spk/res_b.json","w"),ensure_ascii=False)
