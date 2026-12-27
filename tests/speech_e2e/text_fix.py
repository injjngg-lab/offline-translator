"""测试集文字修正（E5，12-27）：清单里文字和录音对不上的句子，按 text_fix.json 改文字或先跳过。

为什么要修：
  - thai_elderly（泰国老年人语音，HF huangjianbyte2024 转存）：录音和文字整体配错——随机抽 12 段，连仓库自带的 metadata.csv 也有一半对不上，
    所有模型都错九成以上不是模型差。修法：这份语料是照题库念的（医疗/智能家居指令，共 4540 句），用两个不同的泰语模型
    （Chao Phraya CTC、icefall Zipformer 泰语）各听一遍，两个都在题库里挑中同一句、且和识别几乎一字不差（字错 ≤10%，
    或 ≤35% 且比第二接近的那句好 15 点以上）才改成那句；原文本来就对（字错 ≤25%）的不动；其余标 bad 先不打分。
    参考文字始终是题库里人写的句子，不是识别结果。150 句：原本就对 16、改对 117、先跳过 17。
用法：
    import text_fix; rows = text_fix.apply(rows)      # 清单行（有 id、text）；改好文字，bad 的去掉
    text_fix.fix_row(r) -> 改好的行 / None（bad）
"""
import json
import os

_FIX = None


def _load():
    global _FIX
    if _FIX is None:
        p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "text_fix.json")
        d = json.load(open(p, encoding="utf-8")) if os.path.exists(p) else {}
        _FIX = {}
        for k, v in d.items():
            if isinstance(v, dict) and not k.startswith("_"):
                _FIX.update(v)
    return _FIX


def fix_row(r):
    f = _load().get(r.get("id"))
    if not f or r.get("text") != f.get("old"):
        return r
    if f.get("bad"):
        return None
    return dict(r, text=f["new"], text_fixed=True)


def apply(rows):
    out = []
    for r in rows:
        x = fix_row(r)
        if x is not None:
            out.append(x)
    return out
