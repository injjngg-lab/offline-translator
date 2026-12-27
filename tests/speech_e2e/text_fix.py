"""测试集文字修正（E5，12-27）：清单里文字和录音对不上的句子，按 text_fix.json 改文字或先跳过。

为什么要修：
  - thai_elderly（泰国老年人语音，HF huangjianbyte2024 转存）：录音和文字整体配错——随机抽 12 段，连仓库自带的 metadata.csv 也有一半对不上，
    所有模型都错九成以上不是模型差。修法：这份语料是照题库念的（医疗/智能家居指令，共 4540 句），用两个不同的泰语模型
    （Chao Phraya CTC、icefall Zipformer 泰语）各听一遍，两个都在题库里挑中同一句、且和识别几乎一字不差（字错 ≤10%，
    或 ≤35% 且比第二接近的那句好 15 点以上）才改成那句；原文本来就对（字错 ≤25%）的不动；其余标 bad 先不打分。
    参考文字始终是题库里人写的句子，不是识别结果。150 句：原本就对 16、改对 117、先跳过 17。
  - yodas3_lo（YODAS 老挝语视频片段）：片段文字取自整段视频字幕，时间对不上，90 句快测里 81 句文字和录音不符。修法：每个视频取测试片段所在
    那一截（前后各 40 秒），用 omniASR CTC 300M 老挝语模型把这一截的字幕逐字强制对齐到录音上，片段里落着的字就是新文字（字幕原文，
    不是识别结果）；去掉开头半个音节的元音/声调符号。原文本来就对（和识别字错 ≤25%）的不动；对齐后和识别仍差一半以上、或这段没有字幕的
    标 bad。464 句：原本就对 16、改对 291、先跳过 157。注意：筛选时拿 omniASR 的识别当尺子，比模型时它会稍占便宜；字幕里的数字是阿拉伯数字，
    边界上偶尔多半个音节，所以修后各模型错误率仍在 30% 上下，只适合比相对高低。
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
