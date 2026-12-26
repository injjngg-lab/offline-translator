#!/usr/bin/env python3
"""
拼接再截（D-007E，App 里 mt/SeamSplice.kt 的对照实现，两边必须一致）。

真机诊断：一口气说太久，录音每 12 秒被硬切一刀，切口常在句子中间（“…it's incredibly easy to look at that screen. / And see this
glamorous low barrier entry ticket.”）。识别还会在切口补个句号，快模型（VoxNexus，不吃上文）把后半截当成独立的一句翻，
就出“来看看这张低门槛入场券吧”这种错话。

做法：硬切后的下一段，把它第一句和上一段最后一句接起来一起交给快模型翻，再从译文里截掉和“上一句单独译文”重合的前缀，
只显示新的部分。截不干净（重合不到一半、截完太短、截完什么也不剩）就照旧单独翻这一句。

回放（两次真机诊断的 51 处切口，Claude 逐条看）：接上的 33 处里 14 处变好、1 处变差、18 处差不多；
退回混元带上文翻不比快模型好，还慢（云端中位 2.6 秒），所以退回快模型。
"""
import json
import re
import sys
from pathlib import Path

# 句子之间：句末标点后跟空白
SENT = re.compile(r"(?<=[.?!])\s+")
# 一句太短（少于几个词）就再带一句
MIN_WORDS = 4
# 译文里不参与对齐的字符
PUN = set("，。！？、,.!?；;：: \"“”…—")
# 只在这些标点后面切
CUT = set("，。！？,!?；;：—")
# 重合部分至少占上一句译文的一半
MIN_COV = 0.5
# 截剩的长度至少是按词数估计的 0.8
MIN_LEN_RATIO = 0.8


def words(s):
    return len(s.split())


def last_sentence(text):
    """上一段的最后一句（太短就带上倒数第二句）"""
    ss = [x for x in SENT.split(text.strip()) if x]
    if not ss:
        return ""
    out = ss[-1]
    if words(out) < MIN_WORDS and len(ss) > 1:
        out = ss[-2] + " " + out
    return out


def first_sentence(text):
    """这一段的第一句（太短就多带几句）和剩下的部分"""
    ss = [x for x in SENT.split(text.strip()) if x]
    if not ss:
        return "", ""
    head = ss[0]
    i = 1
    while words(head) < MIN_WORDS and i < len(ss):
        head += " " + ss[i]
        i += 1
    return head, " ".join(ss[i:])


def join(prev, head):
    """上一句去掉切口补的句末标点，接上这一句（句首字母改小写；I、缩写词不改）"""
    a = prev.rstrip().rstrip(".…").rstrip()
    w = head.split(" ", 1)[0] if head else ""
    keep = w == "I" or w.startswith("I'") or (len(w) > 1 and w[1].isupper())
    b = head if keep or not head else head[0].lower() + head[1:]
    return a + " " + b


def trim(prev_out, spliced, prev_words, head_words):
    """在 spliced（上一句+这一句一起翻的译文）里截掉和 prev_out（上一句单独译文）重合的前缀。
    切点只取 spliced 里的标点后面，取“2×重合字数 − 前缀字数”最大的那个（前缀里一半以上的字对得上才算重合）。
    截不干净返回 None。"""
    a = [c for c in prev_out if c not in PUN]
    n, m = len(a), len(spliced)
    if n == 0 or m == 0:
        return None
    prev = [0] * (m + 1)
    for i in range(1, n + 1):
        cur = [0] * (m + 1)
        ai = a[i - 1]
        for j in range(1, m + 1):
            cur[j] = prev[j - 1] + 1 if ai == spliced[j - 1] else max(prev[j], cur[j - 1])
        prev = cur
    best_score, best_k = None, 0
    cnt = 0
    for k in range(1, m + 1):
        ch = spliced[k - 1]
        if ch not in PUN:
            cnt += 1
        if ch in CUT:
            sc = 2 * prev[k] - cnt
            if best_score is None or sc > best_score:
                best_score, best_k = sc, k
    if best_score is None or best_score <= 0 or prev[best_k] < MIN_COV * n:
        return None
    rest = spliced[best_k:].lstrip("".join(PUN))
    if not rest:
        return None
    est = m * head_words / max(1, prev_words + head_words)
    if len(rest) < MIN_LEN_RATIO * est:
        return None
    return rest


# (上一段原文, 这一段原文, 上一句单独译文, 拼接译文) —— 自己编的句子，不含真机原话
CASES = [
    ("We got there late. It was easy to look at the menu.", "And pick the cheapest dish. Then we left.",
     "看菜单很容易。", "看菜单、挑最便宜的菜很容易。然后我们就走了。"),
    ("The town is quiet, and the size of it is just...", "Amazing. Every day thousands of people visit.",
     "这个小镇很安静,它的规模简直......", "这个小镇很安静,它的规模之大简直令人惊叹。每天都有成千上万的人来参观。"),
    ("She left the job, but not because of the long hours.", "She left because her boss kept pushing her.",
     "她辞职了,但并不是因为工作时间长。", "她辞职了,但并不是因为工作时间长,而是因为老板一直逼她。"),
    ("It's a big one.", "So that is our plan for today.",
     "这是个大的。", "没错,这确实是个大计划,也就是我们今天的计划。"),
    ("Yeah.", "At five in the morning.",
     "是的。", "是的,在早上五点。"),
    ("He told a story about a man named Leo.", "Because he isn't a young dancer. He is a teacher.",
     "他讲了一个名叫Leo的男人的故事。", "他讲了一个名叫Leo的男人的故事,因为他并不是年轻的舞者。他是一名老师。"),
    ("I think so.", "I'm going home now.",
     "我想是的。", "我想是的,我现在要回家了。"),
    ("The NBA season", "NBA fans love it.",
     "NBA赛季", "NBA赛季的球迷们都很喜欢。"),
]


def run_case(prev, cur, prev_out, spliced):
    ls = last_sentence(prev)
    head, rest = first_sentence(cur)
    return dict(prev=prev, cur=cur, last=ls, head=head, rest=rest, joined=join(ls, head), prev_out=prev_out, spliced=spliced,
                trimmed=trim(prev_out, spliced, words(ls), words(head)))


def main(argv):
    rows = [run_case(*c) for c in CASES]
    if "--gen" in argv:
        root = Path(__file__).resolve().parents[2]
        p = root / "app/src/test/resources/seam_splice_expected.json"
        p.write_text(json.dumps({"cases": rows}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("写入", p.relative_to(root), len(rows), "条")
        return 0
    for r in rows:
        print(r["joined"], "→", r["trimmed"])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
