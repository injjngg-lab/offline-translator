import sys, json, collections, numpy as np, pickle, os
sys.path.insert(0,__import__("os").path.dirname(__import__("os").path.abspath(__file__))); from spk_a import sessions, emb_all, err, change_acc
S=sessions(); keys=sorted(S); out={}
for model in sys.argv[1:]:
    pk=f"/tmp/spk/emb_{model[:30]}.pkl"
    if os.path.exists(pk): E=pickle.load(open(pk,"rb"))
    else: E,_=emb_all(model,S); pickle.dump(E,open(pk,"wb"))
    def online(v,th,maxk=None,min_new=1.0,unsure=None):
        cents=[];lab=[]
        for r in v:
            e=E[r["wav"]]; d=r["dur"]
            if cents:
                sc=[float(e@(c/np.linalg.norm(c))) for c in cents]; b=int(np.argmax(sc))
                if sc[b]>=th or d<min_new or (maxk and len(cents)>=maxk):
                    if unsure and d<unsure and sc[b]<th: lab.append(-1); continue
                    cents[b]+=e*min(d,4); lab.append(b); continue
            cents.append(e*min(d,4)); lab.append(len(cents)-1)
        return lab
    def run(ks,th,**kw):
        n=0;e=0;cov=0;by=collections.defaultdict(lambda:[0,0])
        for k in ks:
            v=S[k]; tr=[r["spk"] for r in v]; pr=online(v,th,**kw)
            # 标“不确定”的不算错也不算对，单独报覆盖率
            idx=[i for i,p in enumerate(pr) if p!=-1]
            er=err([tr[i] for i in idx],[pr[i] for i in idx]) if idx else 0
            e+=er*len(idx); n+=len(idx); cov+=len(v)-len(idx); by[k[0]][0]+=er*len(idx); by[k[0]][1]+=len(idx)
        tot=sum(len(S[k]) for k in ks)
        return round(100*e/n,1), round(100*cov/tot,1), {l:round(100*a/b,1) for l,(a,b) in by.items()}
    dev=keys[0::2]; test=keys[1::2]; ths=np.arange(0.2,0.8,0.025)
    res={}
    for name,kw in [("基础",{}),("最多3人",{"maxk":3}),("已知人数",None),("<1.5s不标",{"unsure":1.5}),("最多3人+<1.5s不标",{"maxk":3,"unsure":1.5})]:
        if kw is None:
            # 已知人数：每段对话的真实人数（App 里=用户选“几个人”）
            def run_known(ks,th):
                n=0;e=0;by=collections.defaultdict(lambda:[0,0])
                for k in ks:
                    v=S[k]; tr=[r["spk"] for r in v]; pr=online(v,th,maxk=len(set(tr)))
                    er=err(tr,pr); e+=er*len(v); n+=len(v); by[k[0]][0]+=er*len(v); by[k[0]][1]+=len(v)
                return round(100*e/n,1),0.0,{l:round(100*a/b,1) for l,(a,b) in by.items()}
            th=min(ths,key=lambda t:run_known(dev,t)[0]); res[name]=dict(th=round(float(th),3),test=run_known(test,th),all=run_known(keys,th))
        else:
            th=min(ths,key=lambda t:run(dev,t,**kw)[0]); res[name]=dict(th=round(float(th),3),test=run(test,th,**kw),all=run(keys,th,**kw))
        print(model[:30],name,res[name],flush=True)
    out[model]=res
json.dump(out,open("/tmp/spk/res_a2.json","w"),ensure_ascii=False,indent=1)
