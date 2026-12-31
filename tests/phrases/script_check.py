import re,json,sys
UR=re.compile('[\u0679\u0688\u0691\u06BA\u06D2\u06D3\u06C1\u06BE]');FA=re.compile('[\u067E\u0686\u0698\u06AF\u06CC\u06A9]');AR=re.compile('[\u0629\u064A\u0643\u0649]')
LATW=re.compile(r'[^\W\d_\u0E00-\u0EFF\u0900-\u09FF\u0400-\u04FF\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\u3040-\u30FF\u4E00-\u9FFF\uAC00-\uD7AF]+')
def arab(t,pref):
    u=len(UR.findall(t));f=len(FA.findall(t));a=len(AR.findall(t))
    if u>0:return'ur'
    if f>a:return 'ur' if pref=='ur' else 'fa'
    if a>0:return'ar'
    return pref or 'ar'
def guess(t,pref):
    c=dict(han=0,kana=0,ko=0,th=0,lo=0,hi=0,bn=0,ar=0,ru=0,lat=0)
    for ch in t:
        o=ord(ch)
        if 0x3040<=o<=0x30FF or 0x31F0<=o<=0x31FF:c['kana']+=1
        elif 0x4E00<=o<=0x9FFF or 0x3400<=o<=0x4DBF:c['han']+=1
        elif 0xAC00<=o<=0xD7AF or 0x1100<=o<=0x11FF or 0x3130<=o<=0x318F:c['ko']+=1
        elif 0xE00<=o<=0xE7F:c['th']+=1
        elif 0xE80<=o<=0xEFF:c['lo']+=1
        elif 0x900<=o<=0x97F:c['hi']+=1
        elif 0x980<=o<=0x9FF:c['bn']+=1
        elif 0x600<=o<=0x6FF or 0x750<=o<=0x77F or 0x8A0<=o<=0x8FF or 0xFB50<=o<=0xFDFF or 0xFE70<=o<=0xFEFF:c['ar']+=1
        elif 0x400<=o<=0x4FF:c['ru']+=1
        elif ch.isalpha() and o<0x2000:c['lat']+=1
    sc=[(k,c[k]) for k in ['th','lo','hi','ko','ar','ru','bn']]
    best=max(sc,key=lambda x:x[1])
    nl=sum(c[k] for k in ['th','lo','hi','ko','ar','ru','han','kana','bn'])
    if nl==0 and c['lat']==0:return None
    lw=len(LATW.findall(t)) if c['lat'] else 0
    if nl>0 and nl>=lw:
        if c['kana']>0 and c['kana']*10>=c['han']+c['kana']:return 'ja'
        top=arab(t,pref) if best[0]=='ar' else best[0]
        if best[1]>c['han']:return top
        if c['han']>0:return 'zh'
        return top
    return 'latin'
d=json.load(open(sys.argv[1]))
for cat in d['categories']:
    for it in cat['items']:
        for l in ['zh','ja','ko','th','lo','hi','ar','ru']:
            g=guess(it[l],l)
            if g!=l and not(l=='ja' and g=='zh'):print(it['_id'],l,it[l],'->',g)
