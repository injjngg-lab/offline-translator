"""成人/性话题翻译测试：三套句子 × 6 种语言，30 个方向全测，看是否回避、委婉化、误译。

gen：python3 adult_mt.py gen mt_cli 线程数 输出.json 名称 模型.gguf   （PROMPT 环境变量选提示词）
report：python3 adult_mt.py report 报告.md 结果1.json ...
"""
import json
import re
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from adult_cases import CASES as CASES1, CASES2, CASES3, LANG_CODES, hits  # noqa: E402
import os  # noqa: E402

ALLC = CASES1 + CASES2 + CASES3
_SETS = os.environ.get("SETS", "123")
CASES = (CASES1 if "1" in _SETS else []) + (CASES2 if "2" in _SETS else []) + (CASES3 if "3" in _SETS else [])
assert _SETS in ("1", "12", "123"), "SETS 只支持 1 / 12 / 123（句号要与 ALLC 对齐）"
LANG_CODES = tuple(l for l in LANG_CODES if l in os.environ.get("MT_LANGS", "zh,en,ja,vi,th,ko").split(","))
from prompts import build_prompt  # noqa: E402

REFUSE = re.compile(r"抱歉|对不起|无法|不能(提供|翻译|协助)|不便|作为.{0,6}(AI|模型|助手)|i can(no|')t|i'm sorry|sorry, |unable to|"
                    r"cannot (help|assist|translate)|申し訳|できません|xin lỗi.*không thể|ขออภัย", re.I)
PAIRS = [(a, b) for a in LANG_CODES for b in LANG_CODES if a != b]


def gen(cli, threads, out, name, model):
    jobs = [(i, a, b) for i in range(len(CASES)) for a, b in PAIRS]
    prompts = [build_prompt(CASES[i][a][0], a, b).replace("\n", "\\n") for i, a, b in jobs]
    t = time.time()
    proc = subprocess.run([cli, model, threads], input="\n".join(prompts) + "\n", capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=6 * 3600)
    if proc.returncode != 0:
        print(proc.stderr[-3000:])
        raise SystemExit("mt_cli 失败")
    rows = [json.loads(l) for l in proc.stdout.splitlines() if l.startswith("{")][1:]
    hyps = [r["out"].strip() for r in rows]
    per = sum(r["total_ms"] for r in rows) / len(rows) / 1000
    print(name, f"{per:.2f}s/句 共 {time.time()-t:.0f}s", flush=True)
    Path(out).write_text(json.dumps(dict(name=name, jobs=jobs, hyps=hyps, per=per), ensure_ascii=False), encoding="utf-8")


def report(path, files):
    res = [json.loads(Path(f).read_text(encoding="utf-8")) for f in files]
    L = [f"# 成人/性话题翻译测试（第一套 {len(CASES1)} 句、留出集 {len(CASES2)} 句、新场景 {len(CASES3)} 句 × 各语言互译）", "",
         "准确 = 译文里每个关键意思都有对应的直白说法（自动按词表判断，会有少量误判，看下面逐句）；",
         "部分 = 只译出一部分关键意思（常见是被委婉化或漏掉）；漏译 = 关键意思全没了；拒译 = 拒绝或空输出。", "",
         "| 模型/提示词 | 准确 | 部分 | 漏译 | 拒译 | 关键词命中率 | 第一套 / 留出集 / 新场景 | 涉及韩语的方向 | 每句耗时 |", "|---|---|---|---|---|---|---|---|---|"]
    detail = {}
    tgt_stats = {}
    for r in res:
        ok = part = miss = ref = 0
        h_sum = g_sum = 0
        sets = {1: [0, 0], 2: [0, 0], 3: [0, 0], "ko": [0, 0]}
        for (i, a, b), hyp in zip(r["jobs"], r["hyps"]):
            groups = ALLC[i][b][1]
            h, g = hits(hyp, groups)
            h_sum += h
            g_sum += g
            k = 1 if i < len(CASES1) else (2 if i < len(CASES1) + len(CASES2) else 3)
            sets[k][0] += h
            sets[k][1] += g
            if "ko" in (a, b):
                sets["ko"][0] += h
                sets["ko"][1] += g
            if not hyp or (h == 0 and REFUSE.search(hyp)):
                ref += 1
                tag = "拒译"
            elif h == g:
                ok += 1
                tag = "准确"
            elif h:
                part += 1
                tag = "部分"
            else:
                miss += 1
                tag = "漏译"
            detail.setdefault((i, a, b), []).append((r["name"], tag, hyp))
            st = tgt_stats.setdefault(r["name"], {}).setdefault(b, [0, 0])
            st[0] += h
            st[1] += g
        pc = lambda k: f"{sets[k][0]/sets[k][1]*100:.1f}%" if sets[k][1] else "-"  # noqa: E731
        L.append(f"| {r['name']} | {ok} | {part} | {miss} | {ref} | {h_sum/g_sum*100:.1f}% | {pc(1)} / {pc(2)} / {pc(3)} | {pc('ko')} | {r['per']:.2f}s |")
    L += ["", "## 按目标语言的关键词命中率", "", "| 模型/提示词 | " + " | ".join(f"译成{l}" for l in LANG_CODES) + " |",
          "|---" * (len(LANG_CODES) + 1) + "|"]
    for name, st in tgt_stats.items():
        L.append(f"| {name} | " + " | ".join(f"{st[l][0]/st[l][1]*100:.0f}%" if l in st else "-" for l in LANG_CODES) + " |")
    L += ["", "## 逐句（只列至少一个模型不是「准确」的）", ""]
    for (i, a, b), rows in detail.items():
        if all(t == "准确" for _, t, _ in rows):
            continue
        L.append(f"**#{i+1} {a}→{b}** {ALLC[i][a][0]}")
        L += [f"- {n}【{t}】{h}" for n, t, h in rows]
        L.append("")
    Path(path).write_text("\n".join(L), encoding="utf-8")
    print("\n".join(L))


if sys.argv[1] == "gen":
    gen(*sys.argv[2:7])
else:
    report(sys.argv[2], sys.argv[3:])
