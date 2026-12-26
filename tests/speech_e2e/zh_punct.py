"""给不带标点的中文识别结果加标点（D-035L）：ct-transformer 模型（sherpa-onnx-punct-ct-transformer-zh-en-vocab272727 int8），自己解码。

不用 sherpa 的 OfflinePunctuation，两个原因（12-25 实测）：
1. 输入里已经有逗号时会把后半句整段丢掉（“就那个谁嘛去年，……戴个眼镜儿我当时就觉得……”只剩前半）；
2. 它取分最高的，没把握的逗号常切在词中间（“外国护，照”“今晚肯定说，不过你”），译文跟着错。
这里：句中标点要有把握（MID）才加；句尾问号从宽（Q，或 走不走/有没有 这类问法）；一段一段地加，段内原有标点先去掉。"""
import re

MID = 0.70   # 句中逗号、句号、问号的最低把握
Q = 0.35     # 句尾问号
_COMMA, _STOP, _ASK, _PAUSE = 2, 3, 4, 5
_TOK = re.compile(r"[a-zA-Z0-9'.\-]+|[^\sa-zA-Z0-9]")
_ANOTA = re.compile(r"([\u4e00-\u9fff])[不没]\1")          # 走不走、好不好、有没有
_KNOW = re.compile(r"不知道|不管|无论|看看|不论")


def write_vocab(model, dst):
    """标点模型的字表（“词 编号”一行一个）给 App 用：[_TOK] 只会切出单个字符和英文数字串，多字中文词用不上，不写（27 万条剩几万，省内存）"""
    import onnx
    meta = {p.key: p.value for p in onnx.load(str(model), load_external_data=False).metadata_props}
    keep = {t: i for i, t in enumerate(meta["tokens"].split("|")) if len(t) == 1 or t == meta["unk_symbol"] or re.fullmatch(r"[a-z0-9'.\-]+", t)}
    with open(dst, "w", encoding="utf-8", newline="\n") as f:
        f.writelines(f"{t} {i}\n" for t, i in keep.items())


class ZhPunct:
    def __init__(self, model, threads=1):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        self.s = ort.InferenceSession(str(model), o, providers=["CPUExecutionProvider"])
        m = self.s.get_modelmeta().custom_metadata_map
        self.v = {t: i for i, t in enumerate(m["tokens"].split("|"))}
        self.unk = self.v[m["unk_symbol"]]
        self.names = [i.name for i in self.s.get_inputs()]

    def probs(self, toks):
        import numpy as np
        ids = np.array([[self.v.get(t.lower(), self.unk) for t in toks]], np.int32)
        y = self.s.run(None, dict(zip(self.names, (ids, np.array([len(toks)], np.int32)))))[0][0]
        p = np.exp(y - y.max(-1, keepdims=True))
        return p / p.sum(-1, keepdims=True)

    def segment(self, text):
        """一段识别结果（已经切好段）→ 带标点"""
        spans = [m for m in _TOK.finditer(re.sub(r"[，。？！、；：,?!]|\.(?=\s|$)", " ", text))]
        if not spans:
            return text
        p = self.probs([m.group() for m in spans])
        out, last = "", 0
        clean = re.sub(r"[，。？！、；：,?!]|\.(?=\s|$)", " ", text)
        for i, m in enumerate(spans):
            out += clean[last:m.end()]
            last = m.end()
            q = p[i]
            if i == len(spans) - 1:
                tail = re.split(r"[，。？]", out)[-1]
                ask = q[_ASK] >= Q or (_ANOTA.search(tail) and not _KNOW.search(tail))
                out += "？" if ask else "。"
            else:
                k = int(q[2:].argmax()) + 2
                if q[2:].sum() >= MID and k != _PAUSE:
                    out += {_COMMA: "，", _STOP: "。", _ASK: "？"}[k]
                elif k == _PAUSE and q[k] >= MID:
                    out += "、"
        return re.sub(r"(?<=[\u4e00-\u9fff，。？、]) +| +(?=[\u4e00-\u9fff，。？、])", "", out).strip()


_SPELL = re.compile(r"(?<![A-Za-z'])[A-Z](?: [A-Z](?![A-Za-z']))+")
_WORD = re.compile(r"[A-Za-z][A-Za-z']*")
# 三个字母以内的常见词改小写，其余按缩写保留大写（SM、VIP、KTV、PSD）
_SHORT = set("a am an and any app are as at be big bus but buy by can car cat cup cut day did do dog eat egg for fun get go got guy "
             "had has he her hi him his hot how if in is it its job key kid let low man map may me men my new no nor not now of off oh "
             "old on one or our out own pay pen per put red run sad say see set she sir sit six so sun tea ten the tip to too top try "
             "two up us use via was way we web who why win yes yet you".split())
_FIXED = {"WIFI": "WiFi", "IPHONE": "iPhone", "IPAD": "iPad", "OK": "OK", "I": "I", "NBA": "NBA"}


def fix_case(text):
    """小米特大的英文全是大写、缩写按字母拆开（“U S T C”“DRAW BACK”）→ USTC、draw back；中文不动"""
    if not re.search(r"[A-Z]", text):
        return text
    def spell(m):
        g = m.group()
        return g if g in ("I I", "A A") else g.replace(" ", "")
    text = re.sub(r"A A(?= ?制)", "AA", text)   # AA 制
    t = _SPELL.sub(spell, text)

    def word(m):
        w = m.group()
        if w in _FIXED:
            return _FIXED[w]
        if w.startswith("I'"):
            return "I" + w[1:].lower()
        if len(w) <= 3 and w.lower() not in _SHORT:
            return w
        if w in t_spelled:
            return w
        return w.lower()
    t_spelled = {m.group().replace(" ", "") for m in _SPELL.finditer(text)}
    return _WORD.sub(word, t)
