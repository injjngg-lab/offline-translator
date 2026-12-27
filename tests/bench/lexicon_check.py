"""词表误触发检查：在普通句子（FLEURS 各语言全部测试句 + adult_cases.NORMAL 日常歧义句）上跑术语表匹配，
统计有多少普通句子会被塞进成人术语，并逐条列出，便于把误触发的说法标 ~ 或加 blockers。
用法：python3 lexicon_check.py 报告.md
"""
import os
import sys
from pathlib import Path

import fsspec
import pyarrow.parquet as pq

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adult_cases  # noqa: E402
from adult_lexicon import LANGS, glossary  # noqa: E402

CFG = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "vi": "vi_vn", "th": "th_th", "ko": "ko_kr",
       "lo": "lo_la", "hi": "hi_in", "ms": "ms_my", "ar": "ar_eg"}


def fleurs(lang):
    texts = []
    for split in ("test", "validation"):
        url = f"https://huggingface.co/api/datasets/google/fleurs/parquet/{CFG[lang]}/{split}/0.parquet"
        try:
            with fsspec.open(url, "rb", block_size=8 << 20) as f:
                texts += [r["raw_transcription"] for r in pq.read_table(f, columns=["raw_transcription"]).to_pylist()]
        except Exception as e:  # noqa: BLE001
            print(lang, split, e)
    return list(dict.fromkeys(texts))


def main():
    out = Path(sys.argv[1])
    L = ["# 成人词表误触发检查（普通句子里命中了多少成人术语）", "",
         "| 语言 | FLEURS 句数 | 误触发句数 | 比例 | 日常歧义句 | 误触发 |", "|---|---|---|---|---|---|"]
    detail = []
    normal = getattr(adult_cases, "NORMAL", {})
    for lang in LANGS:
        texts = fleurs(lang)
        hit = [(t, glossary(t, lang, "en" if lang != "en" else "zh")) for t in texts]
        hit = [(t, g) for t, g in hit if g]
        ns = normal.get(lang, [])
        nh = [(t, glossary(t, lang, "en" if lang != "en" else "zh")) for t in ns]
        nh = [(t, g) for t, g in nh if g]
        L.append(f"| {lang} | {len(texts)} | {len(hit)} | {len(hit)/max(len(texts),1)*100:.2f}% | {len(ns)} | {len(nh)} |")
        detail.append(f"\n## {lang}\n")
        detail += [f"- FLEURS：{t[:120]} → {g}" for t, g in hit[:80]]
        detail += [f"- 日常：{t} → {g}" for t, g in nh]
    # 中文同音纠错的误改检查（普通句子不该被改）
    from zh_correct import correct
    zt = fleurs("zh") + list(normal.get("zh", []))
    ch = [(t, correct(t)[1]) for t in zt]
    ch = [(t, c) for t, c in ch if c]
    L += ["", f"中文同音纠错：{len(zt)} 句普通句子里改动了 {len(ch)} 句（应接近 0）。", ""]
    detail += ["\n## 中文同音纠错改动的普通句子\n"] + [f"- {t[:100]} → {c}" for t, c in ch]
    out.write_text("\n".join(L + detail), encoding="utf-8")
    print("\n".join(L + detail))


main()
