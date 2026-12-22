"""离线模拟：把中文同音纠错（app_chain.zh_fix）用到整链路明细里高质量档的识别结果上，看改对/改坏多少。
用法：python3 tests/speech_e2e/zhfix_sim.py <整链路明细 detail-asr.jsonl>"""
import json,sys,re,collections
sys.path.insert(0,'tests/speech_e2e'); sys.path.insert(0,'tests/bench')
import app_chain, adult_lexicon
def norm(s): return re.sub(r'[^\w]','',s or '').lower()
def ed(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(p[j]+1,q[-1]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
S=collections.defaultdict(lambda:[0,0,0,0,0,0,0])  # edits0, edits1, reflen, changed, adult0, adult1, n
ex=[]
for l in open(sys.argv[1]):
    d=json.loads(l)
    if d['tier']!='high': continue
    h=d['hyp'] or ''; f=app_chain.zh_fix(h) if h else h
    r=norm(d['text']); k=('intimate' if 'intimate' in d['group'] else ('real' if d['source']=='real' else 'synth-normal'), d['cond'])
    s=S[k]; e0=ed(norm(h),r); e1=ed(norm(f),r)
    s[0]+=e0; s[1]+=e1; s[2]+=len(r); s[3]+=h!=f; s[4]+=adult_lexicon.is_adult(h,'zh'); s[5]+=adult_lexicon.is_adult(f,'zh'); s[6]+=1
    if h!=f: ex.append((k,e1-e0,d['text'],h,f))
for k in sorted(S):
    s=S[k]; print(k,'n',s[6],'CER %.2f -> %.2f'%(100*s[0]/s[2],100*s[1]/s[2]),'改',s[3],'判成人',s[4],'->',s[5])
bad=[e for e in ex if e[1]>0]; good=[e for e in ex if e[1]<0]
print('改好',len(good),'改坏',len(bad),'不变',len(ex)-len(good)-len(bad))
for e in bad[:25]: print('坏',e[0],'|',e[2],'|',e[3],'=>',e[4])
for e in good[:12]: print('好',e[0],'|',e[2],'|',e[3],'=>',e[4])
