"""生成 app/src/test/resources/live_caption_expected.json：live_caption.py 的结果，LiveCaptionTest 逐条核对（G-mirror）"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from live_caption import GrayAgreement, drop_fillers, is_fragment, is_noise, layout, min_show_ms  # noqa: E402

OUT = HERE.parent.parent / "app/src/test/resources/live_caption_expected.json"

# 每组：语言 + 连续几拍灰字（模拟滚动重识别：句尾常变、标点后补、偶尔整句改口）
AGREE = [
    ("zh", ["我们明天", "我们明天去", "我们明天去机场", "我们明天去机场吧", "我们明天去机场吧。"]),
    ("zh", ["今天天气", "今天天汽很好", "今天天气很好", "今天天气很好啊"]),
    ("zh", ["你好", "您好", "您好请问", "您好，请问几点", "你们好请问几点", "你们好请问几点钟"]),
    ("en", ["where is", "Where is the", "where is the gate", "Where is the gate for", "Where is the gate for flight 302?"]),
    ("en", ["I think we", "I thing we should", "I think we should go", "I think we should go now."]),
    ("ja", ["すみません", "すみません駅は", "すみません、駅はどこ", "すみません、駅はどこですか"]),
    ("vi", ["xin chào", "Xin chào bạn", "xin chào bạn khỏe", "Xin chào, bạn khỏe không?"]),
    ("th", ["สวัสดี", "สวัสดีครับ", "สวัสดีครับ วันนี้", "สวัสดีครับ วันนี้อากาศดี"]),
    ("en", ["", "okay", "okay", "Okay so"]),
]
LAYOUT = [
    ("zh", "我们明天早上八点在酒店门口集合，然后一起坐大巴去机场，记得带好护照和登机牌。", 24),
    ("zh", "短句", 24),
    ("en", "Please proceed to gate twelve, the flight to Bangkok is now boarding and the doors will close in ten minutes.", 32),
    ("en", "Supercalifragilisticexpialidocious is a very long word indeed", 12),
    ("ja", "次の駅は新宿です。お出口は左側です。お忘れ物のないようご注意ください。", 20),
    ("vi", "Chuyến bay đến Hà Nội sẽ cất cánh lúc mười giờ ba mươi phút sáng nay", 28),
    ("th", "ผู้โดยสารที่จะเดินทางไปกรุงเทพกรุณาไปที่ประตูหมายเลขสิบสอง", 20),
    ("en", "   ", 20),
    ("lo", "ຜູ້ໂດຍສານທີ່ຈະເດີນທາງໄປວຽງຈັນກະລຸນາໄປທີ່ປະຕູເລກສິບສອງ", 18),
    ("en", "Where is the gate?", 40),
]
FILLERS = [
    ("en", "Uh, I think, um, we should go."), ("en", "um um okay"), ("en", "The drum is loud, hmm."),
    ("en", "Ahh well"), ("en", "umbrella and uhh"), ("en", "Hmm?"), ("zh", "嗯，那个我们走吧"), ("en", "Summer humming"),
]
FRAGMENTS = [
    ("zh", "好的"), ("zh", "好的，我们走吧"), ("zh", "真的？"), ("zh", "四个字啊"), ("zh", "五个字的话"),
    ("en", "Okay."), ("en", "Yeah, sure."), ("en", "Really?"), ("en", "I see it now"), ("en", "  "),
    ("th", "ครับ"), ("th", "สวัสดีครับ"), ("vi", "Dạ vâng"), ("vi", "Dạ vâng ạ"), ("ko", "네 맞아요"), ("ja", "はい。"),
]

NOISE = [
    ("zh", "啊啊啊啊"), ("zh", "嗯……"), ("zh", "嗯，好"), ("zh", "不要"), ("zh", "啊，不要"), ("zh", "哈哈哈哈"), ("zh", "哎呀"), ("zh", ""), ("zh", "呜呜呜……啊！"), ("zh", "哦，是吗"),
    ("ja", "ああっ"), ("ja", "はぁ、はぁ"), ("ja", "んんっ……"), ("ja", "うん"), ("ja", "ええ"), ("ja", "あっ、だめ"), ("ja", "はい"), ("ja", "ううっ"), ("ja", "あぁ、気持ちいい"), ("ja", "アーッ！"),
    ("ko", "아아"), ("ko", "응"), ("ko", "으음"), ("ko", "아니"), ("ko", "하아 하아"),
    ("en", "Ahh!"), ("en", "Oh, oh, oh"), ("en", "Mmm"), ("en", "Oh no"), ("en", "Yeah"), ("en", "Hahaha"), ("en", "Ugh."), ("en", "Oh my god"), ("en", "A"), ("en", "No!"), ("en", "He"), ("en", "Hehehe"), ("en", "Heh"),
    ("vi", "Á á"), ("vi", "Ừ"), ("vi", "Ư ư"), ("vi", "Dạ"),
    ("th", "อ๊า"), ("th", "อื้อ"), ("th", "ครับ"), ("th", "อ๊าาา อ๊า"), ("lo", "ອາາ"), ("lo", "ເຈົ້າ"),
    # 12-24 OpenSLR 99 成人无内容声音实测补（nonverbal_bench.py）：要滤的
    ("zh", "."), ("zh", ". | ."), ("zh", "うあ。"), ("zh", "Oh. 唉。"), ("zh", "The."), ("zh", "H."), ("zh", "哎呀。"), ("en", "。"),
    ("ja", "すぅ、すぅ"), ("ja", "うわああああ！"), ("ja", "ゴホッ、ゴホッ"), ("ja", "すんすん"), ("ja", "台詞なし"), ("ja", "zzz"), ("ja", "キャッ!"),
    # 不能滤的正经话
    ("zh", "うん、いいよ"), ("zh", "ハウス"), ("zh", "ゴムは？"), ("zh", "네가 왔네"), ("zh", "OK"), ("zh", "唉，算了吧"), ("zh", "好呀"),
    ("ja", "すぐ"), ("ja", "ここ"), ("ja", "おっけー"), ("ja", "すきすきすき"), ("ja", "う、うん"), ("ja", "はあ"), ("en", "Mm-hmm."), ("en", "Yeah."),
]


def main():
    agree = []
    for lang, ticks in AGREE:
        g = GrayAgreement(lang)
        agree.append({"lang": lang, "ticks": ticks, "out": [list(g.feed(t)) for t in ticks]})
    lay = [{"lang": l, "text": t, "cols": c, "out": layout(t, l, c)} for l, t, c in LAYOUT]
    fil = [{"lang": l, "text": t, "out": drop_fillers(t, l)} for l, t in FILLERS]
    show = [{"text": t, "out": min_show_ms(t)} for _, t in FRAGMENTS + FILLERS] + [{"text": t, "out": min_show_ms(t)} for _, t, _ in LAYOUT]
    noise = [{"lang": l, "text": t, "out": is_noise(t, l)} for l, t in NOISE]
    frag = [{"lang": l, "text": t, "out": is_fragment(t, l)} for l, t in FRAGMENTS]
    OUT.write_text(json.dumps({"agree": agree, "layout": lay, "fillers": fil, "fragment": frag, "noise": noise, "min_show": show}, ensure_ascii=False, indent=1) + "\n")
    print(OUT)


if __name__ == "__main__":
    main()
