"""重新生成 app/src/test/resources/zh_fix_expected.json（App 的 ChineseHomophoneFixer 要和 zh_correct.py 逐句一致）。
沿用文件里已有的句子，加上 EXTRA；每句给出 jieba 分词、同音纠错结果（out）和再做成人语境纠错后的结果（ctx_out）。
词表改了以后要重跑。用法：python3 tests/bench/gen_zh_fix_expected.py
"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import jieba  # noqa: E402
import zh_correct  # noqa: E402

DST = HERE.parents[1] / "app/src/test/resources/zh_fix_expected.json"
EXTRA = [
    # 真机截图里的识别错误
    "屁抬起腿抬高，腿把。", "嘴张开，用手把鼻扒开。",
    "30分钟的套餐包含什么服务，能不能操你的逼有口交吗？是螺口还是带套口能口爆吗？",
    "有没有SM服务啊，能不能玩低了？", "迪拉能不能用鞭子抽，能不能无套那射，能不能射到逼里能不能不带套射？",
    "告诉爸爸小母狗在干嘛呀？是不是在被爸爸的大鸡巴草？",
    # 成人语境纠错的正反例
    "我要高超了", "技术高超的师傅", "他们发生了口角", "有口角吗", "学会自卫很重要", "自己自卫给我看",
    "草地上有一棵草。", "草死你", "路边的草", "内设机构", "那射击场在哪", "草的你爽不爽", "我想草你",
    "价格能不能低了", "我们去迪拉姆", "设比例尺", "他抽我一巴掌", "把腿抬高一点，医生说的",
    # 真机第三张截图
    "小骚逼喜不信爸爸的鸡巴，喜不想爸爸用鸡巴操你的骚逼，屁股撅起来腰下去，坐上来自己动嗯，是不是爸爸的小不够？会常开爸爸在干嘛？是不是在操小母狗的小骚逼？哎，舔爸爸的乳头，吃进去啊，伸一点，龟头舔蛋蛋稀蛋蛋。",
    # 整链路测试（12-15）：普通话被同音纠错改成成人词的句子（cold 规则 / PROTECT 之后都不该改）
    "地铁四十分钟吧。你取票了吗？现在刷身份证就能进站。", "给大家介绍一个新伙伴", "他要出去玩呀", "那十块钱一斤都没人要",
    "找不到人，然后一进寝室", "进菜的时候要进一些新鲜的", "全球好物推荐官惊喜现身", "幺六幺八在走廊尽头，很安静。",
    "总结好经教学过程中的经验", "营业额儿比上个季度下降了百分之十", "前母阴氏，母郭氏。", "你是我的小木狗", "刚交完又想要",
    "你喜不喜欢", "喜不喜这样", "手伸一点", "把手伸一点过来", "再伸点", "会常开车的人", "他会常开会", "稀蛋蛋", "这钱小不够用",
    # 用户 12-22 真机截图（淫水→烟水）及反例
    "你真是个小骚货，看你的烟水都流出来。", "烟水茫茫的江面", "他抽的烟水分太大",
    # D-001O（12-24 热词误听复查）：真实识别结果里被改错的（我操 是对的写法；新玩具；识别乱写的两字声调对不上的不改）及反例（声调一样的照改）
    "那走吧，今晚不把我操爽了，你别想睡觉。", "我操你夹的太紧了", "老婆，我买了个新玩具，想不想试试？",
    "随便用那个今晚的事有啥不想做的，你直说。", "1990年，由于沙漠的危胁，他被列入了濒危事件遗产名录。", "以确定企业主体债的信营状况。",
    "但金令并没有阻止网上学生网上订餐。", "将图片分为三部分的线的交叉点见施例。", "2015年3月31日，行琴齐瑞星。",
    "我想跟你钢胶", "舔我的淡淡",
]


def main():
    old = json.loads(DST.read_text(encoding="utf-8"))
    ins = [c["in"] for c in old]
    ins += [t for t in EXTRA if t not in ins]
    out, changed = [], 0
    prev = {c["in"]: c["out"] for c in old}
    for t in ins:
        fixed, fixes = zh_correct.correct(t)
        if t in prev and prev[t] != fixed:
            changed += 1
            print("变了：", t, "|", prev[t], "→", fixed)
        out.append({"in": t, "tokens": jieba.lcut(t, HMM=False), "out": fixed, "fixes": [list(f) for f in fixes],
                    "ctx_out": zh_correct.correct_ctx(fixed),
                    "cold_out": zh_correct.correct(t, cold=True)[0],
                    "tone_out": zh_correct.correct(t, tone=True)[0]})
    DST.write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    print(f"{len(out)} 句，其中原有句子结果变化 {changed} 句，成人语境再改动 {sum(1 for c in out if c['ctx_out'] != c['out'])} 句")


main()
