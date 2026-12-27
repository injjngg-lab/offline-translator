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
小鹏S九T开起来怎么样
蔚来ET五T和ET五不是一款车
我要iPhone十五Pro
坐K九次列车
理想L九。
航班号MU五七三五
航班号三U八八八五
登机口在C零九
A三登机口
五G网络
去四S店保养
三D打印
HSK三级
买一件T恤
DIY一批纪念品
领先FBI一步
AI一键生成
OK一下
DuitNow二维码
iPad三个
GPT四写的
X一代
S九T和ET五T都是新车
ET五T和ET五不是一个车
还有一T五的发动机
小米SU七交付了
打印要A四纸
用App一下就行
领先FBI一步
整天说自己是X一代
不，我和Vic一起
唯一ID是这个
四S店保养
三D打印
扫PromptPay二维码付款
HSK三级以上
登机口在C零九
航班号三U八八八五
三K党
平均价百分之五十一般就这样
降了百分之五十一
百分之三点五
百分之百
百分之八九十
百分之几
零点一到我就走
零点五毫米
三二一开始
三四五个人
一点五倍
地震六点五级
三点五分
两点一线
八月十五中秋节
十月二号办酒
二月二龙抬头
三月份
二零一七年三月
等三个月
几十公里
罚款十元
等我十分钟
数十元
幺六幺八在走廊尽头
C幺八三幺
尾号是六零三九
打幺幺零
二十三点五公斤
有零点五的
六号会议室
七号登机口
从零零三航母
八零二点一一N标准
营业额下降了百分之十
幺
一月三十一号
小号四号都行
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
三百块
五十岚优今年二十八岁
我们去明十三陵，门票四十五块
双十一打五折
这是十八禁的
真是五十步笑百步
八千代市离这里十五公里
三心二意
一个人去
二十一世纪
他三十而立
两点半到三点
一共一千二百三十四元
明天早上一点出发
三点见
这三点很重要
我有三点建议
第三点
十点左右到
从九点到十二点
两点钟
晚上十一点
""".strip().split("\n")

STREAM = """
票价是三百
票价是三百块
票价是三百块钱
票价是三百块钱，
票价是三百块钱，明天
我们八点
我们八点四十
我们八点四十出发吧
有二十
有二十来
有二十来个人
他是五十
他是五十岚先生
等我一
等我一分钟好吗
下午三
下午三点
下午三点开
下午三点开会
没有数字
""".strip().split("\n")


def main():
    out = [{"text": t, "out": zh_numbers.normalize(t)} for t in CASES]
    p = os.path.join(ROOT, "app/src/test/resources/zh_numbers_expected.json")
    with open(p, "w", encoding="utf-8") as f:
        json.dump({"normalize": out, "stream_safe": [{"text": t, "out": zh_numbers.stream_safe(t)} for t in STREAM]},
                  f, ensure_ascii=False, indent=1)
    print(len(out), "条 →", os.path.relpath(p, ROOT))


if __name__ == "__main__":
    main()
