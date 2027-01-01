#!/usr/bin/env python3
"""生成 app/src/test/resources/smart_cut_expected.json：SmartCutMirrorTest 用它核对 app/.../cut/ 和 smart_cut.py 一致。

不用真人录音：台词是自己编的，每个词给一个时刻，“识别”就是把那段时间里的词拿出来；声音用公式合成（两边各算各的，见 tone）。
"""
import json
import math
import os
import random
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import smart_cut as sc  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "app", "src", "test", "resources", "smart_cut_expected.json")
# “|”=停一下（长短随机），其余词之间不停
SCRIPT = {
    "en": ["Hi, thanks for waiting. | I looked at the booking and the room is ready now. You can leave your bags here if you want, | and I will take them upstairs later. | "
           "Breakfast starts at seven. It is on the second floor. | Is there anything else you need?",
           "So I went to the station this morning because | my sister was coming to visit, and the train was late again. We waited for almost an hour in the cold. "
           "Then she finally called me and said that she was already outside. I felt really stupid. | We had lunch near the river and talked about the | old house. She wants to sell it next year.",
           "well the thing is that when you put the box on the shelf and the other one behind the door and the small ones under the table with the red lamp near the window and the books from my "
           "brother and all of the plates that we bought in the market with the blue cups and the old clock from the kitchen and the chairs | then nobody can walk in"],
    "zh": ["你好，|请问去火车站怎么走？|你先往前走两个路口，然后左转，看到银行再过马路就到了。|走路大概十分钟。|谢谢你，那边有没有卖水的地方？",
           "我昨天去医院看了一下，医生说没什么大问题，就是最近太累了。他让我多休息，少喝咖啡。我说工作太忙没办法，|他就笑了。后来我去药店买了点药，|因为|家里已经没有了。明天我打算在家睡一天，什么都不做。",
           "这个地方以前是一个很大的工厂后来工厂搬走了他们就把里面的房子改成了餐厅和书店还有几家卖衣服的小店周末的时候人特别多停车很不方便所以我一般坐地铁过来走几分钟就到了比开车快多了而且不用找车位"],
}


def tone(n, seed):
    """合成一段声音：音调慢慢变、音量一起一伏，中间有停顿。Kotlin 里有同一条公式"""
    t = np.arange(n) / 16000
    ph = 2 * np.pi * (140 * t + 6 * np.sin(2 * np.pi * (0.3 + 0.05 * seed) * t))
    y = sum(np.sin(k * ph) / k for k in range(1, 9))
    env = np.maximum(0.0, np.sin(2 * np.pi * 0.45 * t + seed)) ** 0.5
    i = np.arange(n, dtype=np.int64)
    return (0.08 * env * y + 0.004 * ((i * i % 1009) / 1009 - 0.5)).astype(np.float32)   # 后半是底噪，免得有的频段全空


def scene(lang, text, rng):
    """[(词元, 时刻)]，逐窗说话概率"""
    toks, t, speech = [], 0.6, []
    parts = text.split("|")
    for i, part in enumerate(parts):
        b = t
        for w in part.split() if lang == "en" else [c for c in part if c.strip()]:
            punct = w if lang == "zh" and w in "，。？" else ""
            toks.append(("▁" + w if lang == "en" else w, round(t, 3)))
            if not punct:
                t += rng.uniform(0.2, 0.42) if lang == "en" else rng.uniform(0.15, 0.28)
        speech.append((b, t))
        t += rng.choice([0.3, 0.45, 0.7, 1.6])
    n = int((t + 2) / sc.FRAME)
    probs = [round(rng.uniform(0.75, 0.99) if any(b <= i * sc.FRAME < e for b, e in speech) else rng.uniform(0.01, 0.3), 3) for i in range(n)]
    for i in rng.sample(range(n), n // 12):
        probs[i] = round(min(probs[i], 0.55), 3)
    return toks, probs


def main():
    rng = random.Random(20261225)
    res = {"cuts": [], "end": [], "pause": [], "prosody": [], "vad": [], "turn": [], "two": [], "refill": [], "suspect": [], "tail": []}
    for lang, texts in SCRIPT.items():
        rule = sc.CutRule(lang)
        for i, text in enumerate(texts):
            toks, probs = scene(lang, text, rng)
            x = tone(len(probs) * sc.WINDOW, i)

            def rec(b, e):
                k = [(w, t) for w, t in toks if b <= t * 16000 < e]
                return "".join(w for w, _ in k).replace("▁", " ").strip(), [w for w, _ in k], [t - b / 16000 for _, t in k]

            cuts = sc.run(x, np.array(probs, np.float32), lang, rec, rule)
            fast = sc.run(x, np.array(probs, np.float32), lang, rec, rule, pace=sc.SmartCut.CAPTION)   # 实时字幕的快慢
            res["cuts"].append({"lang": lang, "seed": i, "tokens": [w for w, _ in toks], "times": [t for _, t in toks], "probs": probs,
                                "cuts": [{"from": round(b, 4), "to": round(e, 4), "at": round(a, 4), "why": why} for b, e, a, why in cuts],
                                "caption": [{"from": round(b, 4), "to": round(e, 4), "at": round(a, 4), "why": why} for b, e, a, why in fast]})
            words = [u for w in text.replace("|", " ").split() for u in rule.units(w)]
            for k in range(2, min(len(words), 60), 7):
                p = rule.model.probs(words[:k], words[k:k + 2])
                res["end"].append({"lang": lang, "before": words[:k], "after": words[k:k + 2], "p": [round(float(v), 5) for v in p]})
            for k in range(3, len(toks), 9):
                e = toks[k][1] + 0.3
                h = sc.Heard.of(*rec(0, int(e * 16000)), 0.0, lang == "zh")
                s = sc.PauseScorer(rule).score(h, 0.0, e, lambda: x[max(0, int((e - 4) * 16000)):int(e * 16000)])
                res["pause"].append({"lang": lang, "seed": i, "samples": len(x), "to": round(e, 3), "scene": len(res["cuts"]) - 1, "score": round(float(s), 5)})
    # 中英轮流说、中间只隔 0.3～0.5 秒：边听边认语种，换了语言就切开
    rules = {k: sc.CutRule(k) for k in SCRIPT}
    for i in range(3):
        toks, probs = [], []
        for lang, k in (("zh", 0), ("en", 0), ("zh", 1), ("en", 1)):
            part = SCRIPT[lang][k].split("|")
            t, p = scene(lang, "|".join(part[i:i + 2]), rng)
            head = int(0.5 / sc.FRAME) if probs else 0
            end = max(j for j, v in enumerate(p) if v > 0.5) + 1 + int(rng.uniform(0.2, 0.4) / sc.FRAME)
            at = len(probs) * sc.FRAME - head * sc.FRAME
            toks += [(w, round(at + s, 3), lang) for w, s in t]
            probs += p[head:end]
        probs += [0.1] * 60
        x = tone(len(probs) * sc.WINDOW, i)

        def among(b, e, lang=None):
            return [(w, t, z) for w, t, z in toks if b <= t * 16000 < e and lang in (None, z)]

        def tell(b, e, last):
            k = [z for _, _, z in among(b, e)]
            return None if not k else max(("en", "zh"), key=lambda z: (k.count(z), z == last))

        def hear(lang, b, e):
            k = among(b, e, lang)
            return "".join(w for w, *_ in k).replace("▁", " ").strip(), [w for w, *_ in k], [t - b / 16000 for _, t, _ in k]

        cuts = sc.run_two(x, probs, rules, hear, tell, "zh")
        res["two"].append({"seed": i, "tokens": [w for w, *_ in toks], "times": [t for _, t, _ in toks], "langs": [z for *_, z in toks], "probs": probs,
                           "cuts": [{"from": round(b, 4), "to": round(e, 4), "why": why, "lang": z} for b, e, _, why, z in cuts]})
    assert sum(c["why"] == "switch" for r in res["two"] for c in r["cuts"]) >= 3
    vad = sc.TenVad()
    for seed in range(3):
        x = tone(16000 * 4, seed)
        res["prosody"].append([round(float(v), 5) for v in sc.prosody(x[:16000 * (seed + 1)])])
        res["vad"].append([round(float(v), 5) for v in vad.windows(x, 0.42)])
        # “说完没有”的声音特征：短的、超过 8 秒只听最后 8 秒的都有；全列太多，隔着取
        n = 16000 * (1 + 4 * seed) + 777
        f = sc.TurnSense().features(tone(n, seed))
        res["turn"].append({"seed": seed, "samples": n, "frames": len(f), "every": 97, "v": [round(float(v), 4) for v in f.reshape(-1)[::97]]})
    # 切口补字：一句话切成两段，第二段两种听法各丢、各错几个字
    for k in range(120):
        text = rng.choice(["今天到底干什么呀，我们快走别动。", "他说的那个地方，其实我也没去过吧。", "嗯好的，那就明天上午再过来看看。", "你先把门打开然后再说话呀！"])
        cut = rng.randrange(1, len(text) - 1)
        prev, own = text[:cut], text[cut:]

        def spoil(t):
            return "".join(rng.choice("底你我是") if rng.random() < 0.08 else c for c in t if rng.random() > 0.05)
        kept = "" if rng.random() < 0.1 else spoil(own[rng.choice([0, 0, 1, 2, 3]):])
        alone = spoil(prev[len(prev) - min(len(prev), rng.choice([0, 0, 1, 2])):] + own)
        res["refill"].append({"kept": kept, "alone": alone, "prev": prev, "out": sc.Heard.refill(kept, alone, prev)})
        lo, n = rng.choice([1.0, 3.0]), rng.randrange(0, 9)
        times = sorted(round(rng.uniform(0, lo + 3), 2) for _ in range(n))
        tokens = [rng.choice(["好", "吧", "，", "▁", "a"]) for _ in times]
        res["suspect"].append({"tokens": tokens, "times": times, "lo": lo, "hi": lo + 2, "out": sc.Heard.suspect(tokens, times, lo, lo + 2)})
    # 段尾停在哪个字：刀和识别时刻差一格、连着听漏了句尾一个字
    for k in range(160):
        text = rng.choice(["店要关门了你快点走吧", "你是新来的吗第二件事", "谢谢你先走吧我等等", "he left early. You can go now", "he left early today. You can go"])
        zh = " " not in text
        words = list(text) if zh else text.split()
        cut = rng.randrange(2, len(words) - 1)
        times = [round(0.25 * i, 3) for i in range(len(words))]
        said, hi = ("" if zh else " ").join(words[:cut]), round(times[cut] + rng.choice([-0.3, -0.14, -0.06, -0.02, 0.02, 0.06, 0.14]), 3)
        if rng.random() < 0.3:
            del words[cut - 1], times[cut - 1]
        tokens, sure = words if zh else ["▁" + w for w in words], rng.random() < 0.7
        prev = rng.choice(["", said[:1]])
        res["tail"].append({"zh": zh, "tokens": tokens, "times": times, "hi": hi, "prev": prev, "said": said, "sure": sure,
                            "out": sc.Heard.within(tokens, times, -1.0, hi, zh, prev, said, sure)})
    assert all(math.isfinite(v) for r in res["vad"] for v in r)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(res, f, ensure_ascii=False, separators=(",", ":"))
    print({k: len(v) for k, v in res.items()}, [(c["lang"], [(z["from"], z["to"], z["why"]) for z in c["cuts"]]) for c in res["cuts"]],
          [[(z["from"], z["to"], z["why"], z["lang"]) for z in c["cuts"]] for c in res["two"]])


if __name__ == "__main__":
    main()
