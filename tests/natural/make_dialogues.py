#!/usr/bin/env python3
"""给“翻译时带前文几句”的测试写两人日常对话（D-021E，用户 12-26“测试不要样本太少”）。

每段 6 句，一方说外语（英/日/韩/越/泰）、一方说中文，轮流说，日常场景；专门多放离开前文就容易翻错的句子
（省略主语、代词、“那个”“也是”这类接话），也有一部分单独看也懂的。不写亲密/成人内容。
用 Claude API 写（密钥只从环境变量 ANTHROPIC_API_KEY 读），每次请求记进 spend.jsonl；超预算或接口报错就停，不重试。

用法：python3 tests/natural/make_dialogues.py 输出目录 [--per-lang 100] [--langs en,ja,ko,vi,th] [--budget 4] [--start 0]
  --start N：从第 N 批编号起写（段号 g<语言>-<批><序>，不和已有的撞），N>0 时提示换情节（地道尺子加题用，G1）
输出：<输出目录>/<语言>.jsonl（每行一句：dlg scene n s t src）、spend.jsonl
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

PRICE = {"claude-sonnet-5-6": (3.0, 15.0)}
NAME = {"en": "英语", "ja": "日语", "ko": "韩语", "vi": "越南语", "th": "泰语"}
SCENES = ["餐厅点菜", "超市结账", "打车", "问路", "酒店入住", "酒店前台报修", "药店买药", "看病挂号", "银行办卡", "手机店",
          "租房看房", "房东修水管", "同事午饭", "办公室借东西", "开会改时间", "朋友约周末", "朋友聊电影", "邻居打招呼", "健身房",
          "理发店", "快递取件", "机场值机", "火车站买票", "地铁换乘", "景点买票", "拍照请人帮忙", "咖啡店", "服装店试衣服",
          "电话订餐", "学校接孩子", "家长会", "生日聚会", "天气聊天", "找钥匙", "修电脑", "宠物店", "婚礼上聊天", "道歉和好",
          "借钱还钱", "找工作面试"]


def ask(key, model, prompt):
    body = json.dumps({"model": model, "max_tokens": 8000, "messages": [{"role": "user", "content": prompt}]}).encode()
    req = urllib.request.Request("https://api.anthropic.com/v1/messages", data=body, headers={
        "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.loads(r.read())


def prompt(lang, scenes, fresh=False):
    return (("这是第二批：同样的场景请换成和常见写法不同的情节、人物关系和说法。\n" if fresh else "") +f"请写 {len(scenes)} 段两人当面对话，用来测试翻译软件。A 说{NAME[lang]}（母语者的自然口语），B 说中文普通话（自然口语），"
            "A 先说，两人轮流，每段正好 6 句。场景依次是：" + "、".join(scenes) + "。\n"
            "要求：\n- 像真人说话：短句、接话、省略主语、用代词和“那个”“也是”“行啊”这类回应，大约一半的句子离开前面几句就容易翻错，"
            "另一些单独看也懂；有的地方前面三四句前提到的东西后面才用到。\n- 每句不超过 25 个字（英语不超过 18 个词）。\n"
            "- 普通日常内容，不要亲密、成人、暴力内容，不要人名以外的隐私信息。\n- 不要每段都用同一种开头。\n"
            '只输出 JSON 数组，不要别的文字：[{"scene": "场景", "lines": ["A 的第一句", "B 的第一句", …6 句]}, …]')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--per-lang", type=int, default=100)
    ap.add_argument("--langs", default="en,ja,ko,vi,th")
    ap.add_argument("--model", default="claude-sonnet-5-6")
    ap.add_argument("--budget", type=float, default=4.0)
    ap.add_argument("--start", type=int, default=0)
    a = ap.parse_args()
    key = os.environ.get("ANTHROPIC_API_KEY", "").strip()
    if not key:
        sys.exit("没有 ANTHROPIC_API_KEY")
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    pin, pout = PRICE[a.model]
    spent = 0.0
    spend = open(out / "spend.jsonl", "a")
    for lang in a.langs.split(","):
        rows, k = [], a.start
        while (k - a.start) * 10 < a.per_lang:
            sc = [SCENES[(k * 10 + i) % len(SCENES)] for i in range(10)]
            if spent > a.budget:
                print(f"花费 {spent:.2f} 美元超过上限 {a.budget}，停"); break
            try:
                res = ask(key, a.model, prompt(lang, sc, a.start > 0))
            except urllib.error.HTTPError as e:
                print("接口报错，停：", e.code, e.read()[:300].decode("utf-8", "replace")); return 1
            u = res.get("usage", {})
            cost = u.get("input_tokens", 0) / 1e6 * pin + u.get("output_tokens", 0) / 1e6 * pout
            spent += cost
            spend.write(json.dumps({"t": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "model": a.model, "lang": lang, "batch": k,
                                    "in": u.get("input_tokens"), "out": u.get("output_tokens"), "usd_est": round(cost, 4)}) + "\n")
            text = "".join(c.get("text", "") for c in res.get("content", []))
            try:
                arr = json.loads(re.search(r"\[.*\]", text, re.S).group(0))
            except (AttributeError, ValueError):
                print("这批解析不了，跳过", lang, k); k += 1; continue
            for j, d in enumerate(arr):
                ls = [x.strip() for x in d.get("lines", []) if isinstance(x, str) and x.strip()]
                if len(ls) != 6:
                    continue
                dlg = f"g{lang}-{k:02d}{j}"
                for n, x in enumerate(ls):
                    s, t = (lang, "zh") if n % 2 == 0 else ("zh", lang)
                    rows.append(dict(id=f"{dlg}-{n + 1}", dlg=dlg, scene=d.get("scene", ""), n=n + 1, s=s, t=t, src=x))
            k += 1
        (out / f"{lang}.jsonl").write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        print(lang, "对话", len({r["dlg"] for r in rows}), "段，", len(rows), "句；累计约", round(spent, 2), "美元", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
