#!/usr/bin/env python3
"""中文口语重复/口吃清理（R60，用户 12-21 电话录音截图：“钱交交交”“明明明明明天”“跟跟你”“明天上午明天上午”）。
App asr/ZhDisfluency.kt 的对照实现，规则逐字一致；只用在录音/视频文件翻译（识别之后、翻译之前）。
做法参考口语转写的“顺滑”（disfluency removal）：只删明显的重复，不改字、不删语气词；
正常叠词（谢谢、妈妈、看看、天天）和笑声、语气词连发（哈哈哈、对对对）保留。
生成 App 单测期望值：python3 tests/bench/zh_disfluency.py --gen（写 app/src/test/resources/zh_disfluency_expected.json）
"""
import json
import re
import sys
from pathlib import Path

# 连发三遍以上也照原样留着的字（笑声、语气、附和）
KEEP_RUN = "哈呵嘿嘻啊嗯哦噢呜啦喂嘛哇呀哎唉诶欸对是好行嗯"
# 会组成正常叠词的字：连发三遍以上时留两个（谢谢谢谢→谢谢）
REDUP = "谢妈爸哥姐弟妹爷奶宝星天刚常慢看想试等走聊说轻偷渐拜叔姨舅婆公快人家年爱拉"
# 口吃常见的虚词/代词：正好说了两遍时去掉一遍（跟跟你→跟你、到到了→到了）
STUTTER2 = "跟我你他她就在那这到要把被给也都还会能让和从再又"

HAN = "\u4e00-\u9fff"
PHRASE = re.compile(f"([{HAN}]{{3,8}})[，,、]?\\1")
RUN = re.compile(f"([{HAN}])\\1+")


def _run(m):
    ch, n = m.group(1), len(m.group(0))
    if n >= 3:
        if ch in KEEP_RUN:
            return m.group(0)
        return ch * 2 if ch in REDUP else ch
    return ch if ch in STUTTER2 else m.group(0)


def clean(text):
    t = text
    for _ in range(3):  # “明天上午明天上午明天上午”这种三连要多做几次
        n = PHRASE.sub(r"\1", t)
        if n == t:
            break
        t = n
    return RUN.sub(_run, t)


CASES = [
    "你是咋弄的？明天上午钱交交交就说是百九九十前就到了嘛，到到了，下午跟跟你一搞就完了，明天上午明天上午是吧？"
    "爱爱明明明明明天下你到了3点钟左右跟我打的电话，如果是钱到了，下午就提。",
    "谢谢谢谢", "谢谢", "哈哈哈哈太好笑了", "对对对，就是这样", "妈妈说天天都要看看书", "我我我不知道",
    "他他们都走了", "慢慢来", "你你你你干嘛", "好好好", "九九十", "宝宝宝宝你在哪", "明天上午，明天上午",
    "对不起对不起", "一点一点地", "爱爱", "我们去去就回", "再再说吧", "试试试试看",
]


def main(argv):
    if "--gen" in argv:
        root = Path(__file__).resolve().parents[2]
        rows = [{"text": t, "clean": clean(t)} for t in CASES]
        p = root / "app/src/test/resources/zh_disfluency_expected.json"
        p.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("写入", p, len(rows), "条")
        return 0
    for t in CASES:
        print(t, "→", clean(t))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
