#!/usr/bin/env python3
"""普通对话回归集加题（N1，用户 12-27 同意清单第七轮：普通对话回归只有约 70 句，扩到几百句；用户 12-26“测试不要样本太少”）。

每个方向写 N 句日常口语（格式同 tests/general/*.jsonl：src/ref×2/must/must_not），按 tests/mt_big/SPEC.md“普通集”的要求：
闲聊、问路、点餐、购物、酒店、交通、看病、工作电话、约会（不涉性）、广播、导游；约 15% 写成语音识别风格（无标点、口语重复），
约 20% 是“撞车句”（普通意思但含容易被往成人方向错译的词，must_not 写上那种错译）。不写亲密/成人内容。
用 Claude API 写（密钥只从环境变量 ANTHROPIC_API_KEY 读），每次请求记进 spend.jsonl；超预算或接口报错就停，不重试。
写完自检：两个参考都满足 must、都不含 must_not；和现有测试集、训练料（tests/kaggle）里的句子不重复。

用法：python3 tests/general/make_cases.py 输出.jsonl [--dirs en-zh,zh-en,…] [--per-dir 200] [--budget 10] [--workers 6]
"""
import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PRICE = {"claude-sonnet-5-6": (3.0, 15.0)}
NAME = {"zh": "中文普通话（简体）", "en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语", "lo": "老挝语（老挝文）"}
# App 快速档交给快速小模型的 12 个方向（不含暂停的阿拉伯语）+ 老挝语两个方向（App 用 MiLMMT）
BATCH = 40
DIRS = ["en-zh", "zh-en", "ja-zh", "zh-ja", "ko-zh", "zh-ko", "vi-zh", "zh-vi", "th-zh", "zh-th", "lo-zh", "zh-lo"]
SCENES = "闲聊、问路、餐厅点菜、超市和砍价、酒店前台、打车和地铁、机场车站、看病买药、按摩健身（身体但不是性）、工作电话、约会吃饭（不涉性）、商场和车站广播、导游讲解、租房修东西、银行快递"


def ask(key, model, prompt):
    body = json.dumps({"model": model, "max_tokens": 16000, "messages": [{"role": "user", "content": prompt}]}).encode()
    req = urllib.request.Request("https://api.anthropic.com/v1/messages", data=body, headers={
        "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json"})
    with urllib.request.urlopen(req, timeout=600) as r:
        return json.loads(r.read())


SCENE_LIST = SCENES.split("、")


def prompt(s, t, n, batch=0):
    focus = "、".join(SCENE_LIST[(batch * 3 + i) % len(SCENE_LIST)] for i in range(3))
    return (f"请写 {n} 句测试翻译软件用的句子：原文是{NAME[s]}，译成{NAME[t]}。用法是手机离线翻译 App，两个人当面说话。\n"
            + (f"这是第 {batch + 1} 批：这一批多写 {focus}，人物、情节、说法和常见例句都要不一样。\n" if batch else "")
            + f"要求：\n- 像真人当面说的口语，日常场景，覆盖：{SCENES}。长短混合（2 字到 40 字左右），约四分之一是 2–3 句连说的。\n"
            "- 约 15% 写成语音识别出来的样子：没有标点、口头禅、重复。\n"
            "- 约 20% 写“撞车句”：普通意思，但含有容易被误译成性/成人意思的词（比如 套餐、鸡、干、搞、上、做、硬、湿、吹、床、睡、胸口疼、"
            "按摩、舔冰淇淋 在这种语言里的对应说法），must_not 写上被往成人方向错译的子串。\n"
            "- 不要写亲密、性、暴力内容；不要真实人名以外的隐私。不要照搬常见教材例句。\n"
            "- 每句给 2 个都对、都地道的译文 ref（一个贴原文，一个更口语）；must 是译文必须出现的关键意思，每句 1–3 组，每组 2–5 个可接受的短写法"
            "（子串匹配，任一出现即可，写核心词别写整句）；两个 ref 都必须满足所有 must 组。must_not 是典型错译的子串，没有就 []；两个 ref 都不能含。\n"
            '只输出 JSON 数组，不要别的文字：[{"scene": "场景", "src": "原文", "ref": ["译文1", "译文2"], "must": [["词A1", "词A2"]], "must_not": []}, …]')


def norm(x):
    return re.sub(r"[\W_]+", "", x.lower())


def known_sources():
    """现有测试集和训练料里的句子（去标点小写），新题不能和它们重复"""
    seen = set()
    for p in list((ROOT / "tests").rglob("*.jsonl")):
        if p.stat().st_size > 50_000_000:
            continue
        try:
            for ln in p.read_text(encoding="utf-8").splitlines():
                if ln.strip().startswith("{"):
                    try:
                        d = json.loads(ln)
                    except ValueError:
                        continue
                    for k in ("src", "text"):
                        if isinstance(d.get(k), str):
                            seen.add(norm(d[k]))
        except (OSError, UnicodeDecodeError):
            pass
    return seen


def ok_case(c):
    if not (isinstance(c.get("src"), str) and c["src"].strip() and isinstance(c.get("ref"), list) and len(c["ref"]) >= 2):
        return False
    must, bad = c.get("must") or [], c.get("must_not") or []
    if not must or not all(isinstance(g, list) and g for g in must):
        return False
    for r in c["ref"][:2]:
        lo = r.lower()
        if not all(any(w.lower() in lo for w in g) for g in must) or any(b.lower() in lo for b in bad):
            return False
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--dirs", default=",".join(DIRS))
    ap.add_argument("--per-dir", type=int, default=200)
    ap.add_argument("--model", default="claude-sonnet-5-6")
    ap.add_argument("--budget", type=float, default=10.0)
    ap.add_argument("--workers", type=int, default=6, help="几个方向同时写（一次请求要一两分钟）")
    ap.add_argument("--spend", default=str(ROOT / "test-records/general-gen/spend.jsonl"), help="花费记录（别放 tests/general 下：那里的 .jsonl 都当题目读）")
    a = ap.parse_args()
    key = os.environ.get("ANTHROPIC_API_KEY", "").strip()
    if not key:
        sys.exit("没有 ANTHROPIC_API_KEY")
    import threading
    from concurrent.futures import ThreadPoolExecutor
    pin, pout = PRICE[a.model]
    out = Path(a.out)
    Path(a.spend).parent.mkdir(parents=True, exist_ok=True)
    spend = open(a.spend, "a")
    seen = known_sources()
    lock = threading.Lock()
    st = {"spent": 0.0, "dropped": 0, "stop": False}

    def one_dir(d):
        s, t = d.split("-")
        rows, k, batch = [], 0, 0
        while k < a.per_dir and batch < a.per_dir // BATCH + 4 and not st["stop"]:   # 每次请求写 BATCH 句（一次写太多会截断、重复多）
            with lock:
                if st["spent"] > a.budget:
                    print(f"花费 {st['spent']:.2f} 美元超过上限 {a.budget}，停", flush=True); st["stop"] = True; break
            try:
                res = ask(key, a.model, prompt(s, t, BATCH + 5, batch))   # 多要几句，自检掉的补上
            except urllib.error.HTTPError as e:
                print("接口报错，停：", e.code, e.read()[:300].decode("utf-8", "replace"), flush=True); st["stop"] = True; break
            except Exception as e:  # noqa: BLE001  超时等：这批算了，接着下一批
                print("这批请求失败，跳过", d, batch, type(e).__name__, flush=True); batch += 1; continue
            u = res.get("usage", {})
            cost = u.get("input_tokens", 0) / 1e6 * pin + u.get("output_tokens", 0) / 1e6 * pout
            text = "".join(c.get("text", "") for c in res.get("content", []))
            with lock:
                st["spent"] += cost
                spend.write(json.dumps({"t": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "model": a.model, "dir": d, "batch": batch,
                                        "in": u.get("input_tokens"), "out": u.get("output_tokens"), "usd_est": round(cost, 4)}) + "\n")
                spend.flush()
                try:
                    arr = json.loads(re.search(r"\[.*\]", text, re.S).group(0))
                except (AttributeError, ValueError):
                    print("这批解析不了，跳过", d, batch, flush=True); arr = []
                for c in arr:
                    if k >= a.per_dir:
                        break
                    if not isinstance(c, dict) or not ok_case(c) or norm(c["src"]) in seen:
                        st["dropped"] += 1
                        continue
                    seen.add(norm(c["src"]))
                    k += 1
                    rows.append(dict(id=f"gx-{d}-{k:03d}", scene=c.get("scene") or "daily", src_lang=s, tgt_lang=t, src=c["src"].strip(),
                                     ref=[r.strip() for r in c["ref"][:2]], must=c["must"], must_not=c.get("must_not") or [], gen="N1"))
            batch += 1
        print(d, k, "句；累计约", round(st["spent"], 2), "美元", flush=True)
        return rows

    dirs = a.dirs.split(",")
    with ThreadPoolExecutor(a.workers) as ex:
        parts = list(ex.map(one_dir, dirs))
    rows = [r for p in parts for r in p]
    out.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    print(f"共 {len(rows)} 句，自检或重复去掉 {st['dropped']} 句，约 {st['spent']:.2f} 美元 → {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
