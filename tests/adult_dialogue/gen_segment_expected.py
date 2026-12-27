"""生成 app/src/test/resources/segment_expected.json：App 的 SpeechSegmenter.kt 要和 segment.py 逐条一致。
样本：全部测试集原文 + 真机截图里的长句 + 边界情况；polish 用参考译文做各种收尾变形。
用法：python3 tests/adult_dialogue/gen_segment_expected.py
"""
import json
from pathlib import Path

import segment

HERE = Path(__file__).resolve().parent
EXTRA = [
    ("zh", "是不是爸爸的小母狗，你个小骚货啊，爽不爽，爸爸操了你这骚逼操的爽不爽嗯，想不想要想不想要爸爸的大鸡巴，爸爸的鸡巴爽不爽啊。"),
    ("zh", "屁股抬起来啊，自己动自己动用劲嗯压下去爽不爽，爸爸操的你爽不爽啊，告诉爸爸爸爸在干嘛。"),
    ("zh", "告诉爸爸小母狗在干嘛呀？是不是在被爸爸的大鸡巴操？"),
    ("zh", "30分钟的套餐包含什么服务，能不能操你的逼有口交吗？是裸口还是带套口能口爆吗？"),
    ("zh", "有没有SM服务啊，能不能玩滴蜡？"),
    ("zh", "滴蜡能不能用鞭子抽，能不能无套内射，能不能射到逼里能不能不带套射？"),
    ("zh", "嘴张开，用手把逼扒开。"), ("zh", "屁股抬起来腿抬高，腿掰开。"),
    ("zh", "小骚逼喜不喜欢爸爸的鸡巴，想不想爸爸用鸡巴操你的骚逼，屁股撅起来腰下去，坐上来自己动嗯，是不是爸爸的小母狗？嘴张开爸爸在干嘛？是不是在操小母狗的小骚逼？哎，舔爸爸的乳头，吃进去啊，深一点，龟头舔蛋蛋吸蛋蛋。"),
    ("zh", "把我的乳头含住"), ("zh", "舔龟头舔蛋蛋"), ("zh", "嘴张开点"), ("zh", "嘴张开舌头伸出来"), ("zh", "奶子揉奶头"),
    ("zh", "你们这里有没有口交吗"), ("zh", "我也想去可是不是今天这个时间"), ("zh", "这个套餐里面的技能可以用吗"),
    ("zh", "嗯嗯好舒服"), ("zh", "嗯啊不要停"), ("zh", "你吃吗啡吗"), ("zh", "好了吗我要进去了"), ("zh", "爸爸爸爸在干嘛"),
    ("zh", "13813813800打这个电话"), ("zh", "好舒服好舒服好舒服啊"), ("zh", "好爽啊"), ("zh", "啊啊啊"), ("zh", "好爽啊啊"),
    ("zh", "  "), ("zh", "，，。"), ("zh", "嗯"), ("zh", "来，宝贝，把腿张开，让爸爸好好看看你的小骚逼，湿成这样了还说不要。"),
    ("zh", "对不起对不起，我不是故意的"), ("zh", "快一点快一点，再快一点！我要到了我要到了"),
    ("zh", "今天晚上八点以后我能过来找你吗你方便吗"), ("zh", "屁股抬起来啊啊"), ("zh", "老公😘想你了，今晚早点回来，我穿了你最喜欢的那件黑色蕾丝等你。"),
    ("en", "Oh my god, yes, right there. Don't stop, I'm gonna cum! Fuck me harder, daddy, I want your big cock so deep inside me."),
    ("en", "It costs 3.5 dollars, e.g. in the U.S. market."), ("en", "yes"), ("en", "Get on your knees, open your mouth, and look at me while you suck it, you dirty little slut."),
    ("vi", "Em ơi, dạng chân ra đi, anh muốn liếm cho em sướng, rồi anh sẽ địt em thật mạnh nhé."),
    ("ko", "자기야, 다리 벌려 봐. 오늘은 내가 천천히 다 핥아줄게, 그러고 나서 세게 박아줄게."),
    ("ja", "ねえ、足を開いて。今日はゆっくり舐めてあげるから、そのあと激しく突いてあげるね。もっともっと！"),
    ("th", "ที่รัก อ้าขาหน่อย วันนี้พี่จะเลียให้ช้าๆ แล้วค่อยเย็ดแรงๆ นะ"),
    # D-001A 阿拉伯语：问号 ؟、分号 ؛ 当句末，逗号 ، 当句中停顿
    ("ar", "لو سمحت، وين كاونتر طيران الإمارات؟ رحلتي إي كي ثلاثمية وسبعة لدبي، والبوابة بي اثنعش؛ الصعود الساعة عشرة."),
    ("ar", "تعالي لعندي، اشتقتلك كتير ومش قادر استنى، بدي بوسك من راسك لرجليكي وشلحك كل تيابك، على مهلك."),
    ("ar", "شو؟ ما سمعتك منيح"),
]
POLISH = [
    ("ass up", "屁股抬起来", "zh", "en"), ("does it feel good", "爽不爽", "zh", "en"), ("Does it feel good.", "爽不爽", "zh", "en"),
    ("can I cum in your mouth,", "能口爆吗", "zh", "en"), ("  Tell daddy what daddy's up to. ", "告诉爸爸爸爸在干嘛。", "zh", "en"),
    ("so good...", "好爽", "zh", "en"), ("Wait…", "等一下", "zh", "en"), ("", "嗯", "zh", "en"), (",", "嗯", "zh", "en"),
    ("\"Harder\"", "用力", "zh", "en"), ("em muốn không", "do you want it?", "en", "vi"), ("気持ちいい", "does it feel good?", "en", "ja"),
    ("爽不爽", "does it feel good?", "en", "zh"), ("屁股抬起来，", "ass up,", "en", "zh"), ("좋아", "爽不爽", "zh", "ko"),
    ("ชอบไหม", "喜欢吗", "zh", "th"), ("I'm close!", "我快到了", "zh", "en"), ("is it?", "是不是", "zh", "en"),
    ("éo le thật", "真的吗", "zh", "vi"), ("đúng rồi", "对", "zh", "vi"), ("好舒服~", "feels so good", "en", "zh"),
    # D-007E 真机诊断 340c67d：句中逗号处切开的块不补句号；中文全角标点、金额万/亿
    ("而且你会遇到这一群年轻人.", "And you've got this line of young,", "en", "zh"), ("那位58岁的人——。", "a 58 year old,", "en", "zh"),
    ("他赚了28,000美元以上...", "He made over 28,000 dollars.", "en", "zh"), ("21亿美元,真的吗?", "2.1 billion, really?", "en", "zh"),
    ("索赔200,000元.", "They want 200000 yuan.", "en", "zh"), ("凌晨5:00, OK.", "At 5:00, OK.", "en", "zh"),
    ("涉及一名22岁的舞者", "involving a 22-year-old dancer", "en", "zh"), ("年薪123,456元", "123,456 yuan a year", "en", "zh"),
    ("and the young", "而且那些年轻人，", "zh", "en"),
]


def main():
    seen, texts = set(), []
    for p in sorted(HERE.glob("cases_*.jsonl")) + sorted(HERE.glob("heldout*/*.jsonl")):
        for line in p.read_text(encoding="utf-8").splitlines():
            if line.strip():
                c = json.loads(line)
                if (c["src_lang"], c["src"]) not in seen:
                    seen.add((c["src_lang"], c["src"]))
                    texts.append((c["src_lang"], c["src"]))
                POLISH.append((c["ref"][0].rstrip(".?!。？！").lower() if len(POLISH) % 3 else c["ref"][0], c["src"], c["src_lang"], c["tgt_lang"]))
    for lang, t in EXTRA:
        if (lang, t) not in seen:
            seen.add((lang, t))
            texts.append((lang, t))
    out = {
        "segments": [dict(lang=l, text=t, tidy=segment.tidy(t, l), segments=segment.segments(t, l), question=segment.is_question(t, l)) for l, t in texts],
        "polish": [dict(out=o, piece=p, src=s, tgt=t, polished=segment.polish(o, p, s, t), sole=segment.polish(o, p, s, t, sole=True),
                        more=segment.polish(o, p, s, t, more=True)) for o, p, s, t in POLISH],
        "join": [dict(pieces=["A.", "", "B?"], tgt=t, joined=segment.join(["A.", "", "B?"], t)) for t in ("en", "zh", "ja", "ko", "th", "vi")],
    }
    dst = HERE.parents[1] / "app/src/test/resources/segment_expected.json"
    dst.write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    n_multi = sum(1 for x in out["segments"] if len(x["segments"]) > 1)
    n_tidy = sum(1 for x in out["segments"] if x["tidy"] != x["text"])
    print(f"{len(out['segments'])} 句（{n_multi} 句被拆开，{n_tidy} 句被整理），polish {len(out['polish'])} 条 → {dst}")


main()
