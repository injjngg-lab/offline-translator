"""实测 A：真人对话里逐句（按 App 切出的一段）按声音分人。在线聚类，和 App 的做法一样只看已经说过的句子。"""
import json, sys, time, collections, itertools, wave
import numpy as np, sherpa_onnx as so
from scipy.optimize import linear_sum_assignment
D="/tmp/spk/data"; M="/tmp/spk/models"
def read(p):
    with wave.open(p) as w: return np.frombuffer(w.readframes(w.getnframes()),dtype=np.int16).astype(np.float32)/32768
def sessions():
    out={}
    for l in "en zh ja ko hi".split():
        seen=set()
        for x in open(f"{D}/{l}/manifest.jsonl"):
            r=json.loads(x); c=r["corpus"]
            if c not in ("sbcsae","ramc_long","magichub_ja","magichub_ko","conv_hindi"): continue
            spk=r["speaker"]; dlg=r["dlg"]
            if c=="sbcsae": spk=spk.split("_")[-1]
            if c.startswith("magichub"): dlg="_".join(dlg.split("_")[:2]); spk=spk.split("/")[-1]
            k=(dlg,r["t0"],spk)
            if k in seen: continue
            seen.add(k)
            out.setdefault((l,c,dlg),[]).append(dict(spk=spk,t0=float(r["t0"]),dur=r["dur"],wav=f"{D}/{l}/{r['wav']}"))
    for v in out.values(): v.sort(key=lambda r:r["t0"])
    return {k:v for k,v in out.items() if len(set(r["spk"] for r in v))>=2}
def emb_all(model, S, threads=2):
    ex=so.SpeakerEmbeddingExtractor(so.SpeakerEmbeddingExtractorConfig(model=f"{M}/{model}.onnx",num_threads=threads))
    E={}; T=[]
    for k,v in S.items():
        for r in v:
            x=read(r["wav"]); s=ex.create_stream(); s.accept_waveform(16000,x); s.input_finished()
            t=time.perf_counter(); e=np.array(ex.compute(s)); T.append(((time.perf_counter()-t)*1000, r["dur"]))
            E[r["wav"]]=e/np.linalg.norm(e)
    return E,T
def online(embs, durs, th, min_new=1.0):
    cents=[];lab=[]
    for e,d in zip(embs,durs):
        if cents:
            sc=[float(e@(c/np.linalg.norm(c))) for c in cents]; b=int(np.argmax(sc))
            if sc[b]>=th or d<min_new: cents[b]+=e; lab.append(b); continue
        cents.append(e.copy()); lab.append(len(cents)-1)
    return lab
def err(true,pred):
    tl=sorted(set(true)); pl=sorted(set(pred))
    C=np.zeros((len(tl),len(pl)))
    for t,p in zip(true,pred): C[tl.index(t),pl.index(p)]+=1
    r,c=linear_sum_assignment(-C); return 1-C[r,c].sum()/len(true)
def change_acc(true,pred):
    ok=[(true[i]==true[i-1])==(pred[i]==pred[i-1]) for i in range(1,len(true))]
    return ok
if __name__=="__main__":
    S=sessions()
    print("sessions",collections.Counter((k[0],k[1]) for k in S), "utts",sum(map(len,S.values())),file=sys.stderr)
    res={}
    for model in sys.argv[1:]:
        E,T=emb_all(model,S)
        keys=sorted(S); dev=keys[0::2]; test=keys[1::2]
        def run(ks,th):
            errs=[];ch=[];n=0;by=collections.defaultdict(list);nspk=[]
            for k in ks:
                v=S[k]; tr=[r["spk"] for r in v]; pr=online([E[r["wav"]] for r in v],[r["dur"] for r in v],th)
                e=err(tr,pr); errs.append(e*len(v)); n+=len(v); ch+=change_acc(tr,pr); by[k[0]].append((e,len(v)))
                nspk.append(len(set(pr))-len(set(tr)))
                for r,t,p in zip(v,tr,pr): pass
            return sum(errs)/n, float(np.mean(ch)), {l:sum(a*b for a,b in x)/sum(b for a,b in x) for l,x in by.items()}, float(np.mean(np.abs(nspk)))
        ths=np.arange(0.2,0.81,0.025)
        best=min(ths,key=lambda t:run(dev,t)[0])
        te=run(test,best); al=run(keys,best)
        # 按时长分桶的同人/异人判别（两两比对，EER）
        pairs=collections.defaultdict(lambda:[[],[]])
        for k,v in S.items():
            for a,b in itertools.combinations(v,2):
                bucket=min(a["dur"],b["dur"]); bk="<1s" if bucket<1 else "1-2s" if bucket<2 else "2-4s" if bucket<4 else ">=4s"
                pairs[bk][a["spk"]==b["spk"]].append(float(E[a["wav"]]@E[b["wav"]]))
        def eer(neg,pos):
            neg=np.array(neg);pos=np.array(pos);best=1
            for t in np.linspace(-1,1,401):
                fa=(neg>=t).mean(); fr=(pos<t).mean(); best=min(best,max(fa,fr))
            return best
        ms=np.array([t for t,d in T]); ds=np.array([d for t,d in T])
        res[model]=dict(th=round(float(best),3),test_err=te[0],test_change_acc=te[1],all_err=al[0],all_change_acc=al[1],by_lang=al[2],spk_count_off=al[3],
            eer={k:eer(*v) for k,v in sorted(pairs.items())},ms_mean=float(ms.mean()),ms_p90=float(np.percentile(ms,90)),ms_per_s=float(ms.sum()/ds.sum()))
        print(model,json.dumps(res[model],ensure_ascii=False),flush=True)
    json.dump(res,open("/tmp/spk/res_a.json","w"),ensure_ascii=False,indent=1)
