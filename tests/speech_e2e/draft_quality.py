#!/usr/bin/env python3
"""边说边出的草稿准不准（R68，用户 12-22：“这种方式识别，翻译效果如何”）。按 App 切段，每段每 1 秒出一次草稿，和停顿后的准确版比：

  识别  准确版错字率（对人工转写）；草稿里后来被准确版改掉的字占比（切出前最后一次显示的稳定原文 vs 准确版，按最长公共子序列）
  翻译  准确版 chrF（对参考译文）；“按小半句分开翻再接起来”的 chrF（草稿的翻法用在同一份准确原文上，只看分开翻损失多少）；
        切出前最后一次显示的草稿译文里，后来被准确版换掉的字占比

用法同 draft_bench：--vad --models --vnx cli:gguf --set ja=<目录> … [--n 12] [--longest]
"""
import argparse
import json
import sys
from pathlib import Path

import sacrebleu

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent / "media_cap")]
import app_chain as ac  # noqa: E402
import draft_bench as db  # noqa: E402
import live_caption as lc  # noqa: E402
import longform_bench as lb  # noqa: E402

SR = 16000


def keys(text, lang):
    return [k for k in (lc.key(t) for t in lc.tokens(text, lang)) if k]


def lcs(a, b):
    dp = [0] * (len(b) + 1)
    for x in a:
        prev = 0
        for j, y in enumerate(b):
            cur = dp[j + 1]
            dp[j + 1] = prev + 1 if x == y else max(dp[j + 1], dp[j])
            prev = cur
    return dp[len(b)]


def edit(a, b):
    dp = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        prev, dp[0] = dp[0], i
        for j, y in enumerate(b, 1):
            cur = dp[j]
            dp[j] = min(dp[j] + 1, dp[j - 1] + 1, prev + (x != y))
            prev = cur
    return dp[len(b)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--vad", required=True)
    ap.add_argument("--models", required=True)
    ap.add_argument("--vnx", required=True)
    ap.add_argument("--set", action="append", required=True)
    ap.add_argument("--n", type=int, default=12)
    ap.add_argument("--longest", action="store_true")
    ap.add_argument("--out")
    a = ap.parse_args()
    cli, gguf = a.vnx.rsplit(":", 1)
    vnx, rows = lb.Vnx(cli, gguf), []
    for item in a.set:
        lang, d = item.split("=", 1)
        tgt = "zh" if lang != "zh" else "en"
        man = [json.loads(line) for line in open(Path(d) / "manifest.jsonl")]
        man = [r for r in man if r.get("text")]
        man = sorted(man, key=lambda r: -r.get("dur", 0))[:a.n] if a.longest else man[::max(1, len(man) // a.n)][:a.n]
        asr = lb.Asr(Path(a.models), lang, db.PACK[lang])
        mu = 8 if lang in lc.CHAR_LANGS else 4
        brk = db.SENT_BREAKS if lang in ("ja", "ko") else db.ALL_BREAKS     # App: LiveDraft.breaksFor
        sep = "" if tgt in lc.CHAR_LANGS else " "
        err = ref_n = d_src = d_src_gone = d_tr = d_tr_gone = 0
        hyp_whole, hyp_clause, refs, samples = [], [], [], []
        for r in man:
            x = lb.read_wav(str(Path(d) / r["wav"]))
            finals, wholes, pieces = [], [], []
            for seg in ac.vad_segments(x, a.vad, silence=ac.pause_default(lang), lang=lang):
                ga, last_src, fixed_src, fixed_tr, tail_tr = lc.GrayAgreement(lang), "", [], [], ""
                t = 1.0
                while t < len(seg) / SR:
                    last_src = ga.feed(asr(seg[:int(t * SR)])[0])[0]
                    done, tail = db.clauses(lc.tokens(last_src, lang), lang, mu, brk)
                    for c in done[len(fixed_src):]:
                        fixed_src.append(c)
                        fixed_tr.append(lb.vnx_chunks(vnx, c, lang, tgt)[0])
                    tail_tr = lb.vnx_chunks(vnx, tail, lang, tgt)[0] if len(keys(tail, lang)) >= mu // 2 else ""
                    t += 1.0
                ftxt = asr(seg)[0]
                if not ftxt.strip():
                    continue
                whole = lb.vnx_chunks(vnx, ftxt, lang, tgt)[0]
                done, tail = db.clauses(lc.tokens(ftxt, lang), lang, mu, brk)
                piece = sep.join(lb.vnx_chunks(vnx, c, lang, tgt)[0] for c in done + ([tail] if tail else []))
                finals.append(ftxt); wholes.append(whole); pieces.append(piece)
                ds, fs = keys(last_src, lang), keys(ftxt, lang)
                d_src += len(ds); d_src_gone += len(ds) - lcs(ds, fs)
                dt, ft = keys(sep.join(fixed_tr + [tail_tr]), tgt), keys(whole, tgt)
                d_tr += len(dt); d_tr_gone += len(dt) - lcs(dt, ft)
                if len(samples) < 30:
                    samples.append({"draft_src": last_src, "final_src": ftxt, "draft_tr": sep.join(fixed_tr + [tail_tr]), "final_tr": whole})
            hk, rk = keys(lb.join_all(finals, lang), lang), keys(r["text"], lang)
            err += edit(hk, rk); ref_n += len(rk)
            hyp_whole.append(sep.join(wholes)); hyp_clause.append(sep.join(pieces)); refs.append(r.get(tgt) or "")
        chrf = lambda h: round(sacrebleu.corpus_chrf(h, [refs]).score, 1)  # noqa: E731
        row = {"lang": lang, "clips": len(man), "准确版错字率%": round(100 * err / max(1, ref_n), 1),
               "草稿原文被改掉%": round(100 * d_src_gone / max(1, d_src), 1),
               "草稿译文被换掉%": round(100 * d_tr_gone / max(1, d_tr), 1),
               # 没有参考译文的测试集：只能看“分开翻”和“整段翻”有多像
               "分开翻和整段翻相似度chrF": round(sacrebleu.corpus_chrf(hyp_clause, [hyp_whole]).score, 1)}
        if all(refs):
            row.update({"准确版chrF": chrf(hyp_whole), "按小半句分开翻chrF": chrf(hyp_clause)})
        print(json.dumps(row, ensure_ascii=False), flush=True)
        row["samples"] = samples
        rows.append(row)
    if a.out:
        Path(a.out).write_text(json.dumps(rows, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
