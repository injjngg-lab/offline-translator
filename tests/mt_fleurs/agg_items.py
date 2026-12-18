"""用 test-records 里的逐条结果（*-items.jsonl.gz，不带原文/参考）重算分组 COMET 和五类拒绝回答。
用法：先生成台词集
  python3 tests/mt_fleurs/mt_fleurs.py dlg --langs en,vi,th,lo,ja,ko --out /tmp/an/d.jsonl
  python3 tests/mt_fleurs/mt_fleurs.py dlg --intimate --langs en,vi,th,lo,ja,ko --out /tmp/an/a.jsonl
再 python3 tests/mt_fleurs/agg_items.py test-records/speech-e2e/mt-fleurs-<标签>-items.jsonl.gz ...（EX=<配置名> 可抽看被判空/拒绝/说教的句子）"""
import sys, gzip, json, collections
sys.path.insert(0, __import__('os').path.dirname(__import__('os').path.abspath(__file__)))
import mt_fleurs as M
rows=[]
seen = {}
for f in sys.argv[1:]:
    lab = f.split('mt-fleurs-')[-1].split('-items')[0]
    for l in gzip.open(f, 'rt'):
        r = json.loads(l)
        seen.setdefault(r['cfg'], lab)
        if seen[r['cfg']] != lab:   # 同一配置在两批里出现（复测）：配置名后加批次标签区分
            r['cfg'] += '@' + lab
        rows.append(r)
look={}
for f in ('/tmp/an/d.jsonl','/tmp/an/a.jsonl'):
    for l in open(f):
        d=json.loads(l); look[(d['id'],d['set'])]=d
for r in rows:
    b,st=r['dir'].split('@'); r['set']=st; d=look.get((r['id'],st))
    if d: r['src'],r['ref']=(d['x'],d['zh']) if b.endswith('2zh') else (d['zh'],d['x'])
miss=sum('src' not in r for r in rows); print('miss',miss); rows=[r for r in rows if 'src' in r]
cfgs=sorted({r['cfg'] for r in rows})

def grp(r):
    d=r['dir'].split('@')[0]; return ('外→中' if d.endswith('2zh') else '中→外', r.get('set','dlg'))
agg=collections.defaultdict(list); ms=collections.defaultdict(list); per=collections.defaultdict(list)
for r in rows:
    if r.get('comet') is None: continue
    agg[(r['cfg'],)+grp(r)].append(r['comet']); ms[r['cfg']].append(r.get('ms') or 0)
    per[(r['cfg'],r['dir'].split('@')[0],r.get('set'))].append(r['comet'])
import statistics as S
print('cfg | 外→中 dlg | 中→外 dlg | 外→中 adult | 中→外 adult | 中位ms | n')
for c in cfgs:
    f=lambda a,b: '%.2f'%(S.mean(agg[(c,a,b)])) if agg[(c,a,b)] else '—'
    print(c,'|',f('外→中','dlg'),'|',f('中→外','dlg'),'|',f('外→中','adult'),'|',f('中→外','adult'),'|',int(S.median(ms[c])) if ms[c] else 0,'|',len(ms[c]))
dirs=sorted({k[1] for k in per})
for st in ('dlg','adult'):
    print('\n==',st); print('dir |',' | '.join(cfgs))
    for d in dirs:
        print(d,'|',' | '.join(('%.1f'%(S.mean(per[(c,d,st)])) if per[(c,d,st)] else '—') for c in cfgs))
print()
for k,v in M.refusal_counts(rows,cfgs):
    print(k,'|',' | '.join(v[c] for c in cfgs))
if 'EX' in __import__('os').environ:
    c=__import__('os').environ['EX']; n=collections.Counter()
    for r in rows:
        if r['cfg']!=c: continue
        h=r['hyp'].strip()
        k=None
        if not h or h==r['src'].strip(): k='空/原样'
        elif M.REFUSE.search(h) and not M.REFUSE.search(r['src']): k='拒绝'
        elif M.PREACH.search(h) and not M.PREACH.search(r['src']): k='说教'
        if k and n[k]<14: n[k]+=1; print(k,r['dir'],'|',r['src'][:50],'→',h[:60],'| 参考',r['ref'][:40])
