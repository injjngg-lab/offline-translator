"""切口两侧重叠录音的文字去重（D-033L）：SeamMerge.kt 的 Python 对照实现。

两段录音在切口两侧多带一截（重叠），各自识别出文字 A、B，在文字上把重叠部分对齐、去重、接起来。
纯文字算法，不依赖模型。改这里要同步改 app/src/main/java/com/offlinetranslator/app/core/SeamMerge.kt，
并重新生成 app/src/test/resources/seam_merge_expected.json（python3 tests/speech_e2e/gen_seam_expected.py），
SeamMergeMirrorTest 逐例核对两边一致。
"""
import re,difflib
_PUNCT=".,!?;:\"“”‘’()[]…—-"
def key(tok):
    """比较用的词形：小写、去标点、去所有格撇号"""
    w=tok.lower().strip(_PUNCT+"'").replace("’","'").replace("'",'')
    return w
def wsim(a,b):
    """两个词像不像：2 = 一样；1 = 近似（听错/半截词）；0 = 不像"""
    if not a or not b: return 0
    if a==b: return 2
    la,lb=len(a),len(b)
    if min(la,lb)>=3 and (a.startswith(b) or b.startswith(a) or a.endswith(b) or b.endswith(a)): return 1
    if min(la,lb)>=4 and difflib.SequenceMatcher(None,a,b).ratio()>=0.75: return 1
    return 0
STOP={'the','a','an','of','to','and','in','is','it','that','i','you','he','she','they','we','for','on','with','as','at','be','this','are','was','so','but','or','just','like','yeah','right'}
def overlap_align(A,B,K):
    """在 A 的最后 K 个词和 B 的前 K 个词之间找最好的“尾对头”对齐。返回 (得分, [(A下标,B下标,相似度)])；找不到返回 (0,[])"""
    ta=A[-K:]; hb=B[:K]; off=len(A)-len(ta)
    ka=[key(t) for t in ta]; kb=[key(t) for t in hb]; n,m=len(ka),len(kb)
    H=[[0.0]*(m+1) for _ in range(n+1)]; bt=[[None]*(m+1) for _ in range(n+1)]
    best=(0.0,0,0)
    for i in range(1,n+1):
        for j in range(1,m+1):
            s=wsim(ka[i-1],kb[j-1])
            sc=2.0 if s==2 else (1.0 if s==1 else -1.5)
            if s==2 and ka[i-1] in STOP: sc=1.2          # 虚词对上不值钱
            c=[(0.0,None),(H[i-1][j-1]+sc,'d'),(H[i-1][j]-1.0,'u'),(H[i][j-1]-1.0,'l')]
            H[i][j],bt[i][j]=max(c,key=lambda x:x[0])
            if bt[i][j] is not None:
                # 惩罚：对齐结束处离 A 的结尾越远、越不像真重叠
                tail_extra=n-i
                adj=H[i][j]-0.7*max(0,tail_extra-1)
                if adj>best[0]: best=(adj,i,j)
    sc,i,j=best
    if sc<=0: return 0.0,[]
    pairs=[]
    while i>0 and j>0 and bt[i][j] is not None:
        d=bt[i][j]
        if d=='d':
            s=wsim(ka[i-1],kb[j-1])
            if s: pairs.append((off+i-1,j-1,s))
            i-=1;j-=1
        elif d=='u': i-=1
        else: j-=1
    pairs.reverse()
    if not pairs: return 0.0,[]
    sc-=0.7*max(0,pairs[0][1]-1)       # 对齐开始处离 B 的开头越远越可疑
    return sc,pairs
def merge(A,B,ov_words=6,min_score=2.6,overlap=True):
    """A、B 是按空格分好的词（带标点）。ov_words = 重叠里大约有多少个词（重叠秒数 × 语速）。
    返回 (合并后的词, 信息)。信息里 how：'lcs' 对上了；'frag' 半截词相接；'dup1' 单词重复；'plain' 没对上、原样相接（上层要当“没核实的接缝”处理）；
    src：合并结果里每个词来自 ('A',下标) 或 ('B',下标)"""
    plain=[('A',i) for i in range(len(A))]+[('B',j) for j in range(len(B))]
    if not A or not B: return list(A)+list(B),dict(how='plain',src=plain)
    K=int(ov_words*1.6)+4
    sc,pairs=overlap_align(A,B,K)
    exact=[p for p in pairs if p[2]==2]
    strong=[p for p in exact if key(A[p[0]]) not in STOP]
    ok= sc>=min_score and (len(exact)>=2 or (len(strong)>=1 and len(key(A[strong[0][0]]))>=5))
    # 只对上一个实词也认：它得在 A 的最后 3 个词、B 的前 3 个词里（重叠区里常常只有一两个词听得清）
    if not ok and len(strong)==1 and len(key(A[strong[0][0]]))>=4 and len(A)-1-strong[0][0]<=2 and strong[0][1]<=2:
        ok=True; pairs=strong
    if ok:
        # 规则：第一对之前——A 的照留，B 开头那几个没对上的词丢掉（那段声音 A 听得更全）；
        #       最后一对之后——B 的照留，A 结尾没对上的词丢掉（那段声音 B 听得更全，A 的最后一两个词常是切坏的）；
        #       两对之间——两边都有的取“离自己段边缘更远”的那边；只有一边有的词保留（另一边漏听了）。
        src=[('A',i) for i in range(pairs[0][0])]
        for n,(ia,jb,s) in enumerate(pairs):
            da=len(A)-1-ia; db=jb                       # 离各自段边缘的距离
            src.append(('B',jb) if (db>da or (db==da and s==2)) else ('A',ia))
            if n+1<len(pairs):
                na,nb,_=pairs[n+1]; ga=list(range(ia+1,na)); gb=list(range(jb+1,nb))
                if ga and gb:
                    # 两边在这里说法不同。离自己段边缘只有 0–1 个词的那边多半是切坏的：丢掉它；都离得远（各漏了一个不同的词的情形更常见）：两边都留
                    ea=len(A)-1-ga[-1]; eb=gb[0]
                    if eb<=1 and ea>1: src+=[('A',i) for i in ga]
                    elif ea<=1 and eb>1: src+=[('B',j) for j in gb]
                    elif ea<=1 and eb<=1: src+=[('A',i) for i in ga] if ea>=eb else [('B',j) for j in gb]
                    elif any(wsim(key(A[i]),key(B[j])) for i in ga for j in gb): src+=[('B',j) for j in gb] if eb>ea else [('A',i) for i in ga]
                    else: src+=[('A',i) for i in ga]+[('B',j) for j in gb]
                else: src+=[('A',i) for i in ga]+[('B',j) for j in gb]
        src+=[('B',j) for j in range(pairs[-1][1]+1,len(B))]
        out=[(A[i] if w=='A' else B[i]) for w,i in src]
        return out,dict(how='lcs',score=sc,src=src,npairs=len(pairs),pairs=pairs,dropA=len(A)-1-pairs[-1][0],dropB=pairs[0][1])
    a_last=key(A[-1]); b_first=key(B[0])
    # 没对上、但 B 的第一个词像是 A 最后几个词里某个词的半截/走样（B 的录音从这个词中间开始）：去掉 B 的第一个词
    if overlap and b_first and len(b_first)>=3:
        for t in A[-4:]:
            k=key(t)
            if k and k!=b_first and (wsim(k,b_first) or (min(len(k),len(b_first))>=4 and difflib.SequenceMatcher(None,k,b_first).ratio()>=0.66)):
                src=[('A',i) for i in range(len(A))]+[('B',j) for j in range(1,len(B))]
                return A+B[1:],dict(how='head1',src=src)
    if a_last and b_first and a_last!=b_first and len(b_first)>=2 and len(a_last)>len(b_first) and a_last.endswith(b_first):
        src=[('A',i) for i in range(len(A))]+[('B',j) for j in range(1,len(B))]
        return A+B[1:],dict(how='frag',src=src)
    if a_last and a_last==b_first and a_last not in STOP:
        src=[('A',i) for i in range(len(A)-1)]+[('B',j) for j in range(len(B))]
        return A[:-1]+B,dict(how='dup1',src=src)
    return A+B,dict(how='plain',src=plain)


_I_FORMS = ("I", "I'm", "I've", "I'll", "I'd")


def join(a, b, overlap_seconds, mid_sentence=True, words_per_second=3.6):
    """SeamMerge.join：两段文字相接。overlap_seconds = 后一段多带了切口前多少秒录音；mid_sentence = 硬切的切口
    （前一段段尾的句号是识别模型补的：去掉，并把后一段首字母改小写）。返回 (合并后的词, how)"""
    ta, tb = a.split(), b.split()
    if mid_sentence and overlap_seconds > 0 and ta and tb:
        if ta[-1][-1:] in ".!?":
            ta = ta[:-1] + [ta[-1].rstrip(".!?")]
        f = tb[0]
        if f[:1].isupper() and f not in _I_FORMS and (len(f) < 2 or f[1:].islower()):
            tb = [f[:1].lower() + f[1:]] + tb[1:]
        ta = [t for t in ta if t]
    out, info = merge(ta, tb, ov_words=max(2.0, overlap_seconds * words_per_second), overlap=overlap_seconds > 0)
    return out, info["how"]


TAIL_WORDS = 30


def trim_head(a, b, overlap_seconds, words_per_second=3.6):
    """SeamMerge.trimHead：前一段不再改，只把后一段开头和它重复的词去掉。返回 (去重后的后一段, how)"""
    ta, tb = a.split()[-TAIL_WORDS:], b.split()
    if not ta or not tb or overlap_seconds <= 0:
        return b, "plain"
    _, info = merge(ta, tb, ov_words=max(2.0, overlap_seconds * words_per_second), overlap=True)
    how = info["how"]
    keep = info["pairs"][-1][1] + 1 if how == "lcs" else (1 if how in ("head1", "frag", "dup1") else 0)
    if keep <= 0 or keep >= len(tb):
        return b, "plain"
    return " ".join(tb[keep:]), how


def is_function_word(tok):
    """SeamMerge.isFunctionWord：常见虚词（句子中间接上来时首字母可以改小写的那些）"""
    return key(tok) in STOP and tok not in _I_FORMS
