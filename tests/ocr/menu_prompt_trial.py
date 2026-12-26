"""D-001P 试验：菜名加“菜单场景”提示词 vs App 原提示词（读 ocr_mt_eval.py 的 rows，结果 test-records/ocr-bench/D-001P-menu-prompt-trial.json）。"""
import json,glob,subprocess,sys,sacrebleu
sys.path.insert(0,str(__import__('pathlib').Path(__file__).resolve().parents[1]/'host'))
from mt_test import LANGS
LANGS.update({"hi": ("印地语", "Hindi"), "ms": ("马来语", "Malay"), "lo": ("老挝语", "Lao")})
def P(text,src,tgt):
    ctx = "这是餐厅/咖啡馆菜单上的菜名、饮品名或说明。" if tgt=="zh" else "This is a dish, drink or note on a restaurant or cafe menu."
    if tgt=="zh":
        return f"{ctx}\n参考上面的信息，把下面的文本翻译成{LANGS[tgt][0]}，菜名按中文菜单的习惯说法译（有通行中文名用通行名，没有就意译并保留特色），注意不需要翻译上文，也不要额外解释：\n{text}"
    return f"{ctx}\nReferring to the information above, translate the following text into {LANGS[tgt][1]}, using the names customary on English menus; do not translate the context and do not explain:\n{text}"
rows=[]
for f in sorted(glob.glob('/tmp/ocrmt/rows-*.jsonl')):
    lang=f.split('-')[-1][:2]
    for l in open(f):
        r=json.loads(l)
        if 'menu' in r['image'] and r['kind']=='item': rows.append((lang,r))
prompts=[P(r['gt'],lang,'en' if lang=='zh' else 'zh').replace('\n','\\n') for lang,r in rows]
proc=subprocess.run([str(__import__('pathlib').Path(__file__).resolve().parents[2]/'build-host'/'mt_cli'),'/tmp/mtm/hy18.gguf','4'],input='\n'.join(prompts)+'\n',capture_output=True,text=True)
outs=[json.loads(l) for l in proc.stdout.splitlines() if l.startswith('{')][1:]
res=[]
for (lang,r),o in zip(rows,outs): res.append({'lang':lang,'gt':r['gt'],'ref':r['ref'],'base':r['mt_gt'],'menu':o['out']})
json.dump(res,open('/tmp/menup/res.json','w'),ensure_ascii=False)
by={}
for x in res: by.setdefault(x['lang'],[]).append(x)
for lang,xs in by.items():
    refs=[[x['ref'] for x in xs]]
    print(lang,len(xs),'base',round(sacrebleu.corpus_chrf([x['base'] for x in xs],refs).score,2),'menu',round(sacrebleu.corpus_chrf([x['menu'] for x in xs],refs).score,2))
