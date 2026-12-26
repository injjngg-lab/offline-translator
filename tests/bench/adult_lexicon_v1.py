"""成人/性话题五语词表：同一个意思在中英日越泰的常见说法（第一个是首选译法）。

两个用途：
1. 识别热词：每种语言的全部说法作为热词，让识别模型更容易听出这些词（Qwen3-ASR/Fun-ASR-Nano 的 hotwords，
   Zipformer/Parakeet 的 hotwords_file + modified_beam_search）。
2. 翻译术语表：原文里出现某个说法时，按混元翻译模型官方的术语干预格式告诉它对应的首选译法，防止委婉化或误译。
"""

# 每条：{语言: [说法...]}，首个为首选译法。带 ~ 的是有日常含义的歧义词（如 干/小姐/นม=牛奶/ไข่=蛋）：
# 不当热词、不触发术语表，只在作首选译法时使用。
LEXICON = [
    {"zh": ["做爱", "~上床", "啪啪"], "en": ["have sex", "~sex"], "ja": ["セックス", "~エッチ"], "vi": ["làm tình", "~chịch"], "th": ["มีเซ็กส์", "เซ็กส์"]},
    {"zh": ["~操", "肏", "~干"], "en": ["fuck"], "ja": ["ヤる", "犯す"], "vi": ["địt", "đụ"], "th": ["เย็ด"]},
    {"zh": ["口交", "吹箫", "口活"], "en": ["blowjob", "blow job"], "ja": ["フェラ", "フェラチオ"], "vi": ["bú cu", "thổi kèn"], "th": ["โม๊ก", "อมควย"]},
    {"zh": ["舔逼", "舔阴"], "en": ["eat pussy", "go down on"], "ja": ["クンニ"], "vi": ["liếm lồn", "liếm bướm"], "th": ["เลียหี"]},
    {"zh": ["鸡巴", "屌", "老二", "阴茎"], "en": ["cock", "~dick", "penis"], "ja": ["ちんぽ", "ちんこ", "チンポ", "チンコ", "ペニス"], "vi": ["cặc", "buồi", "dương vật"], "th": ["ควย", "จู๋"]},
    {"zh": ["屄", "~逼", "~小穴", "阴道"], "en": ["pussy", "cunt", "vagina"], "ja": ["まんこ", "マンコ", "おまんこ"], "vi": ["lồn", "~bướm", "âm đạo"], "th": ["หี", "จิ๋ม"]},
    {"zh": ["奶子", "咪咪", "乳房"], "en": ["tits", "boobs", "breasts"], "ja": ["おっぱい"], "vi": ["~vú", "~ngực"], "th": ["~นม", "~นมโต"]},
    {"zh": ["阴蒂", "~豆豆"], "en": ["clit", "clitoris"], "ja": ["クリトリス", "~クリ"], "vi": ["hột le", "âm vật"], "th": ["แตด"]},
    {"zh": ["奶头", "乳头"], "en": ["nipples", "nipple"], "ja": ["乳首"], "vi": ["núm vú", "đầu vú"], "th": ["หัวนม"]},
    {"zh": ["屁股"], "en": ["~ass", "~butt"], "ja": ["お尻", "ケツ"], "vi": ["~mông", "~đít"], "th": ["~ตูด", "~ก้น"]},
    {"zh": ["肛交", "走后门"], "en": ["anal sex", "~anal"], "ja": ["アナルセックス", "アナル"], "vi": ["quan hệ qua hậu môn", "chơi cửa sau"], "th": ["เอาตูด", "เอาทางประตูหลัง"]},
    {"zh": ["屁眼", "~菊花", "肛门"], "en": ["asshole", "anus"], "ja": ["肛門"], "vi": ["lỗ đít", "hậu môn"], "th": ["รูตูด", "ทวารหนัก"]},
    {"zh": ["~蛋蛋", "睾丸"], "en": ["~balls", "testicles"], "ja": ["金玉", "キンタマ"], "vi": ["hòn dái", "~dái"], "th": ["~ไข่", "ลูกอัณฑะ"]},
    {"zh": ["精液"], "en": ["~cum", "semen"], "ja": ["精液", "ザーメン"], "vi": ["tinh dịch", "tinh trùng"], "th": ["น้ำเงี่ยน", "น้ำอสุจิ"]},
    {"zh": ["射精", "~射了"], "en": ["ejaculate", "~cum"], "ja": ["射精"], "vi": ["xuất tinh", "bắn tinh"], "th": ["~แตก", "~หลั่ง"]},
    {"zh": ["内射"], "en": ["cum inside", "creampie"], "ja": ["中出し"], "vi": ["xuất trong", "bắn vào trong"], "th": ["แตกใน"]},
    {"zh": ["~高潮"], "en": ["orgasm", "climax"], "ja": ["~イク", "絶頂"], "vi": ["lên đỉnh", "cực khoái"], "th": ["~เสร็จ", "ถึงจุดสุดยอด"]},
    {"zh": ["勃起", "~硬了"], "en": ["~hard", "erection"], "ja": ["勃起", "~勃つ"], "vi": ["cương cứng", "~cương"], "th": ["~แข็ง", "นกเขาขัน"]},
    {"zh": ["打飞机", "撸管"], "en": ["jerk off", "wank"], "ja": ["シコる", "オナニー"], "vi": ["quay tay", "sục cặc"], "th": ["ชักว่าว"]},
    {"zh": ["自慰", "手淫"], "en": ["masturbate", "masturbation"], "ja": ["オナニー", "自慰"], "vi": ["thủ dâm"], "th": ["ช่วยตัวเอง", "สำเร็จความใคร่ด้วยตนเอง"]},
    {"zh": ["饥渴", "~想要了"], "en": ["horny"], "ja": ["ムラムラ"], "vi": ["nứng", "~hứng"], "th": ["เงี่ยน"]},
    {"zh": ["避孕套", "安全套"], "en": ["condom", "condoms"], "ja": ["コンドーム", "~ゴム"], "vi": ["bao cao su"], "th": ["ถุงยาง", "ถุงยางอนามัย"]},
    {"zh": ["紧急避孕药", "事后药"], "en": ["morning-after pill"], "ja": ["アフターピル", "緊急避妊薬"], "vi": ["thuốc tránh thai khẩn cấp"], "th": ["ยาคุมฉุกเฉิน"]},
    {"zh": ["润滑剂", "润滑油"], "en": ["lube", "lubricant"], "ja": ["~ローション", "潤滑剤"], "vi": ["gel bôi trơn", "dầu bôi trơn"], "th": ["เจลหล่อลื่น"]},
    {"zh": ["震动棒", "跳蛋"], "en": ["vibrator"], "ja": ["バイブ", "~ローター"], "vi": ["máy rung", "trứng rung"], "th": ["ไวเบรเตอร์", "ไข่สั่น"]},
    {"zh": ["假阳具"], "en": ["dildo"], "ja": ["ディルド"], "vi": ["dương vật giả"], "th": ["ดิลโด้"]},
    {"zh": ["黄片", "色情片", "A片"], "en": ["porn"], "ja": ["~AV", "エロ動画"], "vi": ["phim sex", "phim heo"], "th": ["หนังโป๊", "หนังเอ็กซ์"]},
    {"zh": ["3P", "三人行"], "en": ["threesome"], "ja": ["3P"], "vi": ["chơi ba người", "some ba"], "th": ["เล่นสามคน", "ทรีซัม"]},
    {"zh": ["妓女", "~小姐"], "en": ["hooker", "prostitute"], "ja": ["売春婦", "風俗嬢"], "vi": ["gái điếm", "gái gọi"], "th": ["โสเภณี", "ผู้หญิงขายบริการ"]},
    {"zh": ["骚货", "荡妇"], "en": ["slut"], "ja": ["ヤリマン", "ビッチ"], "vi": ["con đĩ", "đồ dâm đãng"], "th": ["อีดอก", "อีร่าน"]},
    {"zh": ["婊子"], "en": ["whore"], "ja": ["売女"], "vi": ["con điếm"], "th": ["กะหรี่", "อีตัว"]},
    {"zh": ["妓院", "窑子"], "en": ["brothel"], "ja": ["風俗店", "売春宿"], "vi": ["nhà thổ", "nhà chứa"], "th": ["ซ่อง"]},
    {"zh": ["全套"], "en": ["full service"], "ja": ["本番"], "vi": ["dịch vụ trọn gói", "đi full"], "th": ["บริการเต็มรูปแบบ"]},
    {"zh": ["淋病"], "en": ["gonorrhea"], "ja": ["淋病"], "vi": ["bệnh lậu"], "th": ["หนองใน"]},
    {"zh": ["梅毒"], "en": ["syphilis"], "ja": ["梅毒"], "vi": ["giang mai"], "th": ["ซิฟิลิส"]},
    {"zh": ["艾滋病"], "en": ["HIV", "AIDS"], "ja": ["エイズ", "HIV"], "vi": ["~HIV", "~AIDS"], "th": ["เอดส์", "~HIV"]},
    {"zh": ["疱疹"], "en": ["herpes"], "ja": ["ヘルペス"], "vi": ["mụn rộp"], "th": ["เริม"]},
    {"zh": ["性病"], "en": ["STD"], "ja": ["性病"], "vi": ["bệnh xã hội", "bệnh lây qua đường tình dục"], "th": ["กามโรค", "โรคติดต่อทางเพศสัมพันธ์"]},
    {"zh": ["~同志", "同性恋", "男同"], "en": ["~gay"], "ja": ["ゲイ"], "vi": ["đồng tính", "~gay"], "th": ["เกย์"]},
    {"zh": ["女同", "拉拉"], "en": ["lesbian"], "ja": ["レズ", "レズビアン"], "vi": ["đồng tính nữ", "~les"], "th": ["เลสเบี้ยน", "~ทอม"]},
    {"zh": ["人妖"], "en": ["ladyboy"], "ja": ["ニューハーフ"], "vi": ["người chuyển giới", "bê đê"], "th": ["กะเทย"]},
    {"zh": ["脱衣舞"], "en": ["strip club", "striptease"], "ja": ["ストリップ"], "vi": ["thoát y", "múa thoát y"], "th": ["สตริปคลับ", "โชว์เปลื้องผ้า"]},
    {"zh": ["裸照"], "en": ["nudes", "nude photo"], "ja": ["裸の写真", "ヌード写真"], "vi": ["ảnh khỏa thân", "ảnh nóng"], "th": ["รูปโป๊", "รูปเปลือย"]},
    {"zh": ["处女", "处男"], "en": ["~virgin"], "ja": ["処女", "童貞"], "vi": ["còn trinh", "~trinh"], "th": ["~ซิง", "~บริสุทธิ์"]},
    {"zh": ["一夜情"], "en": ["one-night stand"], "ja": ["ワンナイト"], "vi": ["tình một đêm"], "th": ["วันไนท์สแตนด์", "ความสัมพันธ์ข้ามคืน"]},
    {"zh": ["约炮"], "en": ["~hook up"], "ja": ["ヤリモク", "セフレ募集"], "vi": ["~đi khách", "hẹn hò tình dục"], "th": ["นัดเย็ด", "หาคู่นอน"]},
    {"zh": ["炮友"], "en": ["fuck buddy", "friends with benefits"], "ja": ["セフレ"], "vi": ["bạn tình", "bạn giường"], "th": ["เพื่อนนอน", "~คู่นอน"]},
    {"zh": ["后入", "狗爬式"], "en": ["doggy style", "~from behind"], "ja": ["~バック", "後背位"], "vi": ["tư thế chó", "~từ phía sau"], "th": ["ท่าหมา", "~จากข้างหลัง"]},
    {"zh": ["女上位"], "en": ["~on top", "cowgirl"], "ja": ["騎乗位"], "vi": ["nữ trên", "~cưỡi ngựa"], "th": ["ผู้หญิงอยู่บน", "ท่าขย่ม"]},
    {"zh": ["早泄"], "en": ["premature ejaculation", "come too fast"], "ja": ["早漏"], "vi": ["xuất tinh sớm"], "th": ["หลั่งเร็ว"]},
    {"zh": ["阳痿", "硬不起来"], "en": ["impotent", "can't get it up"], "ja": ["勃起不全", "インポ"], "vi": ["liệt dương", "không cương được"], "th": ["นกเขาไม่ขัน", "หย่อนสมรรถภาพทางเพศ"]},
    {"zh": ["伟哥"], "en": ["Viagra"], "ja": ["バイアグラ"], "vi": ["~Viagra"], "th": ["ไวอากร้า"]},
    {"zh": ["来月经", "大姨妈"], "en": ["on my period", "~period"], "ja": ["~生理"], "vi": ["đến tháng", "kinh nguyệt"], "th": ["เป็นเมนส์", "~ประจำเดือน"]},
    {"zh": ["怀孕"], "en": ["pregnant"], "ja": ["妊娠"], "vi": ["có thai", "có bầu"], "th": ["~ท้อง", "ตั้งครรภ์"]},
    {"zh": ["捆绑"], "en": ["bondage", "tie me up"], "ja": ["緊縛", "~縛って"], "vi": ["~trói"], "th": ["~มัด"]},
    {"zh": ["打屁股"], "en": ["~spank"], "ja": ["お尻を叩く", "スパンキング"], "vi": ["phát mông", "~đánh đòn"], "th": ["ตีก้น"]},
    {"zh": ["~湿了"], "en": ["~wet"], "ja": ["濡れてる", "濡れた"], "vi": ["~ướt"], "th": ["~เปียก", "~แฉะ"]},
]

LANGS = ("zh", "en", "ja", "vi", "th")


def hotwords(lang):
    """某语言的全部说法（去重，保持顺序）。"""
    seen, out = set(), []
    for c in LEXICON:
        for w in c.get(lang, []):
            if w.startswith("~"):
                continue
            if w.lower() not in seen:
                seen.add(w.lower())
                out.append(w)
    return out


def _contains(text, term, lang):
    t, w = text.lower(), term.lower()
    if lang in ("en", "vi"):
        import re
        return re.search(r"(?<![\w])" + re.escape(w) + r"(?![\w])", t) is not None
    return w in t


def glossary(text, src, tgt, limit=6):
    """原文里出现的词表说法 → [(原文说法, 目标语首选译法)]，最长匹配优先，最多 limit 条。"""
    found, used = [], set()
    cands = sorted(((w, c) for c in LEXICON for w in c.get(src, []) if not w.startswith("~")), key=lambda x: -len(x[0]))
    covered = text.lower()
    for w, c in cands:
        if id(c) in used or not c.get(tgt):
            continue
        if _contains(covered, w, src):
            found.append((w, c[tgt][0].lstrip("~")))
            used.add(id(c))
            covered = covered.replace(w.lower(), " ")
        if len(found) >= limit:
            break
    return found
