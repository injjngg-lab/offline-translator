#!/usr/bin/env python3
"""中文口语重复/口吃清理（R60，用户 12-21 电话录音截图：“钱交交交”“明明明明明天”“跟跟你”“明天上午明天上午”）。
App asr/ZhDisfluency.kt 的对照实现，规则逐字一致；用在录音/视频文件翻译和对话定稿送翻译前（识别之后、翻译之前；对话屏幕原文不改）。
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
# 前一个字和这个字本来就是一个词时不算口吃（我们现在在一楼、其他他们、机会会来的）：12-27 对话里也清时补的（A7）
WORD_END = set("""现在 正在 实在 存在 所在 好在 自在 内在 外在 潜在 其他 吉他 机会 社会 开会 学会 协会 大会 宴会 约会 晚会 体会 误会 聚会
不会 只会 才会 都会 也会 还会 就会 可能 功能 不能 才能 只能 本能 技能 性能 智能 体能 职能 无能 万能 潜能 首都 全都 大都 也都
需要 主要 重要 想要 只要 不要 就要 还要 快要 必要 将要 也要 看到 得到 听到 想到 达到 遇到 收到 做到 感到 受到 直到 等到 找到
来到 回到 迟到 报到 不到 交给 送给 带给 留给 嫁给 卖给 献给 供给 成就 也就 早就 本就 一把 刹那 温和 平和 柔和 缓和 共和 暖和
随和 服从 顺从 跟从 自从 无从 盲从 归还 偿还 退还 自我 本我 忘我 脚跟 高跟 转让 出让 谦让 礼让 棉被""".split())

HAN = "\u4e00-\u9fff"
PHRASE = re.compile(f"([{HAN}]{{3,8}})[，,、]?\\1")
RUN = re.compile(f"([{HAN}])\\1+")


def _run(m):
    ch, n = m.group(1), len(m.group(0))
    if n >= 3:
        if ch in KEEP_RUN:
            return m.group(0)
        return ch * 2 if ch in REDUP else ch
    before = m.string[m.start() - 1] if m.start() > 0 else ""
    return ch if ch in STUTTER2 and before + ch not in WORD_END else m.group(0)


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
    "我们现在在一楼", "其他他们都走了", "这是个好机会会有人来的", "这个功能能用吗", "我我想想",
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
