"""D-001K：生成 everyday.json 的 intimate_gate（亲密模式里“本句另有成人说法才给成人译法”的日常常用撞车词）。

做法：weak 表里的说法（日常高频撞车词和称呼），在 Tatoeba 日常句里假设亲密模式开着时被当成撞车词给了成人译法、
随机 15 万句里出现 ≥3 次的，列进 intimate_gate。イく、cock 这种日常句几乎不说的不列，照旧给成人译法。
用户 12-23 选“日英中三种一起改”；“手机翻译软件优先于日常的对话”。

用法：python3 gen_intimate_gate.py <Tatoeba per_language 目录（jpn_sentences.tsv.bz2 等）> [语言 ...]   # 默认 ja en zh
写回 everyday.json 的 intimate_gate[语言]，然后照常跑 build.py。

D-024：韩、越、泰、老挝 Tatoeba 句子少（韩 1.6 万、越 3.3 万、泰 0.7 万、老挝 200 多），再并上仓库里的普通句
（tests/mt_big/gen/<语言>-zh/normal-*.jsonl 字幕/原创日常句、tests/general），句子总数不到 5 万的门槛降为 2 次。
"""
import bz2
import json
import random
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import adult_lexicon as L  # noqa: E402

CODE = {"ja": "jpn", "en": "eng", "zh": "cmn", "ko": "kor", "vi": "vie", "th": "tha", "lo": "lao",
        "ru": "rus", "es": "spa", "pt": "por", "fr": "fra", "de": "deu", "id": "ind", "tl": "tgl"}
N, MIN_HITS, SEED = 150000, 3, 11
SMALL, MIN_HITS_SMALL = 50000, 2
# 不列进名单的（D-024）：越南语 sướng 日常也说“爽、舒服、开心”，成人译法“好爽”放在日常句里中文也自然；
# 亲密句里它常是唯一的提示（“Anh muốn thấy mặt em lúc em sướng”），列进去 1.8B 会译成“开心”
KEEP = {"vi": {"sướng"}}
ROOT = HERE.parents[2]


def extra_lines(s):
    """仓库里这种语言的普通句（D-024）：mt-big 普通集原文 + tests/general。"""
    out = []
    for p in sorted(ROOT.glob(f"tests/mt_big/gen/{s}-zh/normal-*.jsonl")) + sorted(ROOT.glob("tests/general/*.jsonl")):
        for line in open(p, encoding="utf-8"):
            try:
                c = json.loads(line)
            except Exception:
                continue
            if c.get("src_lang") == s and c.get("src"):
                out.append(c["src"])
    return out


def main():
    tdir = Path(sys.argv[1])
    langs = sys.argv[2:] or ["ja", "en", "zh"]
    L._GATE = {}   # 按没有这条规则时的样子数
    ev_path = HERE / "everyday.json"
    ev = json.loads(ev_path.read_text(encoding="utf-8"))
    gate = ev.setdefault("intimate_gate", {})
    for s in langs:
        t = "en" if s == "zh" else "zh"
        fn = tdir / f"{CODE[s]}_sentences.tsv.bz2"
        lines = [x.split("\t")[2].strip() for x in bz2.open(fn, "rt", encoding="utf-8")]
        random.seed(SEED)
        random.shuffle(lines)
        lines = lines[:N] + extra_lines(s)
        need = MIN_HITS_SMALL if len(lines) < SMALL else MIN_HITS
        weak = L._WEAK.get(s, set())
        c = Counter()
        # 整词匹配的语言先按词组查一遍有没有 weak 说法，没有就跳过（逐句全表查太慢：西语每句要比 4000 个说法）
        maxn = max((len(w.split()) for w in weak), default=1)

        def has_weak(x):
            if s not in L.WORD_LANGS:
                return True
            toks = L._prep(x, s).split()
            return any(" ".join(toks[i:i + n]) in weak for i in range(len(toks)) for n in range(1, min(maxn, len(toks) - i) + 1))
        for x in lines:
            if not has_weak(x):
                continue
            off = set(map(tuple, L.glossary(x, s, t)))
            for p in L.glossary(x, s, t, adult=True):
                k = L._norm_form(p[0], s)
                if tuple(p) not in off and k in weak:
                    c[k] += 1
        gate[s] = sorted(k for k, v in c.items() if v >= need and k not in KEEP.get(s, set()))
        print(s, f"{len(lines)} 句", f"weak 命中 {len(c)} 个说法，列入 {len(gate[s])} 个", flush=True)
    ev["intimate_gate"] = dict(sorted(gate.items()))
    ev_path.write_text(json.dumps(ev, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
