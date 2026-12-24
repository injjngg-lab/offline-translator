"""生成 app/src/test/resources/zh_numbers_expected.json：zh_numbers.normalize 的输入/输出，
App 的 ZhNumbersTest 用它逐条核对 asr/ZhNumbers.kt 和 Python 一致。改了规则或加了句子就重跑：
    python3 tests/bench/gen_zh_numbers_expected.py
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import zh_numbers  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CASES = """
大概要十五分钟
一共二百六十八块
这个八百零八一晚
他是一八八九年出生的
二零二六年十二月二十四号
我们八点四十出发
九点半见
十点十分的车
十一点二十到
八点零五开
坐两号线到人民广场
三公斤多少钱
她今年六岁
二十八寸的箱子
打八折
一下子就到了
十分感谢
千万别忘了
万一下雨呢
百分之二十的折扣
有二十来个人
三千五
一万二一个月
十万三千块
两个人一间
一点都不贵
有一点辣
三点一四
房间号是幺二零三
电话一三八零零一三八零零零
等我一分钟
一块儿去吧
走了一路
第十五排
五百毫升的水
两千零一十
一百零五公里
三十多岁
十几个人
二百五
我要两张票
车票六十元一张
在三楼
第二十八届
一千零一夜
七八个人
三四十块
没有数字的一句话
十
两万
一百万人口
下午三点开会
他十八岁那年
""".strip().split("\n")


def main():
    out = [{"text": t, "out": zh_numbers.normalize(t)} for t in CASES]
    p = os.path.join(ROOT, "app/src/test/resources/zh_numbers_expected.json")
    with open(p, "w", encoding="utf-8") as f:
        json.dump({"normalize": out}, f, ensure_ascii=False, indent=1)
    print(len(out), "条 →", os.path.relpath(p, ROOT))


if __name__ == "__main__":
    main()
