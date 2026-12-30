"""把各语言词表合并成 App 用的 adult_lexicon.json。
用法：python3 tests/bench/lexicon/build.py   （输出 tests/bench/lexicon/adult_lexicon.json）

格式：
  concepts: [{id, cat, zh_gloss, en_gloss, forms: {语言: [说法...]}, target: {语言: 首选译法}}]
  blockers: {语言: [普通词...]}  匹配前先把这些普通词抹掉，防止短说法在它们里面误命中（如泰语 หี 在 หีบ 里）
  term_only / ctx_only: {语言: [说法...]}  降级的说法（来源 everyday.json，按语言列出、小写）：
     term_only 话题词：总是给译法，但不单凭它进入成人语境（怀孕、避孕套、同性恋、性骚扰、卧槽……）；
     ctx_only  撞车词：和 @ 一样只在成人语境里才算数（上床→上床睡觉、快餐、harder、turn on……）。
     说法本身不加前缀，所以识别热词、同音纠错用的词不变。
  weak / pair_terms: {语言: [说法...]}  “一句里凑齐两处证据就算成人话”用的两张表（来源 everyday.json）：
     证据 = 只在成人语境才算数的说法（@ / ~ / ctx_only）里不在 weak 表的，加上 pair_terms 里的话题词；
     weak 是日常高频的撞车词和称呼（오빠、보지、パパ、爸爸、harder、baby），没有 weak 表的语言（印地、马来）不启用这条规则（老挝语 D-007 起有）。
规则：带 ~ 的说法不触发；target 是把别的语言译成这种语言时告诉模型的说法（可以是有歧义的自然说法）。
"""
import csv
import json
import os
from pathlib import Path

D = Path(__file__).resolve().parent
LANGS = [l for l in ("zh", "en", "ja", "vi", "th", "ko", "lo", "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl") if (D / f"{l}.json").exists()]

# 首选译法改成更自然的口语词（这些词作触发词有歧义，但作为"译成什么"没问题）
PREFER = {
    "ja": {"grope": "まさぐる", "blowjob": "フェラ", "doggy": "バック", "vibrator": "バイブ", "lube": "ローション", "period": "生理"},
    "th": {"pussy": "หี", "tits": "นม", "ass": "ตูด", "balls": "ไข่"},
    "lo": {"pussy": "ຫີ"},
    "vi": {"im_coming": "lên đỉnh"},
    # 第二轮：译法不要带人称/整句（会被硬塞进句子："就要我要高潮了"、"My get hard"），错译修正
    "zh": {"im_coming": "高潮了", "pussy": "逼", "sub": "抖M"},
    "en": {"im_coming": "cum", "turned_on": "turned on", "top": "top", "bottom": "bottom", "bend_over": "bend over",
           "choking": "choke", "ride": "ride", "tight": "tight", "bareback": "without a condom"},
    "ko": {"pussy": "보지", "penis_vulgar": "자지", "semen": "정액", "sperm": "정자", "std": "성병", "balls": "불알",
           "vagina": "질", "gay": "게이", "top": "탑", "doggy": "뒤치기", "penis_cute": "고추", "pubic_hair": "음모",
           "breasts": "가슴", "penetrate": "넣다", "suck": "빨다", "turned_on": "흥분돼", "period": "생리",
           "bareback": "콘돔 없이"},
}
# 抹掉这些普通词后，下面这些说法就可以安全触发了
BLOCKERS = {"th": [
            # D-013（真人播客）：口头禅 อย่างเงี้ย/อะไรเงี้ย/แบบเงี้ย（“这样子”）后面接 นะ，拼出 เงี้ยน（饥渴）的一种写法
            "อย่างเงี้ย", "อะไรเงี้ย", "แบบเงี้ย", "ยังเงี้ย",
            "หีบ", "สตูดิโอ", "นักท่องเที่ยวผู้หญิง", "เหี้ย",
                   # 12-15 影视字幕里撞车的：枯萎（เหี่ยว 里有 หี）、人名 …สแตด…、smoke、惊慌（แตกตื่น）
                   "เหี่ยว", "สแตด", "สโม้ก", "แตกตื่น",
                   # 12-15（D-006）：อม（含/口）、หี、เลีย、ชัก 嵌在普通词里：修理、糖果、澳大利亚、抽屉、缰绳、神秘的香、让/给
                   "ซ่อม", "ลูกอม", "ออสเตรเลีย", "ลิ้นชัก", "บังเหียน", "หอมลึก", "ยอมให้", "หอมหน่อย", "ยอมหน่อย",
                   # D-007：整链路复测“ล็อกประตูด้วย”（锁门）里 ประตู+ด 拼出 ตูด
                   "ประตูด",
                   # D-024（亲密模式开着时 Tatoeba 日常句撞车）：人名 ทอม+ให้、หมอ+ยัง、ปากกา（笔）、เลียบ（沿着）、แกงกะหรี่（咖喱）、ตัวเมีย（雌性）、แตกต่าง（不同）
                   "ทอมให้", "หมอยัง", "ใช้ปากกา", "เลียบชายฝั่ง", "เลียบแม่น้ำ", "เลียบถนน", "เลียบเคียง", "ขับเลียบ", "เดินเลียบ", "แกงกะหรี่", "ตัวเมีย", "แตกต่าง"],
            "ja": ["フェラーリ", "バチカン", "インポート", "インポーズ", "インポスター", "インポッシブル",
                   # 12-15 日常句子库（Tatoeba）里撞车的：传真、拿铁、皮尔森啤酒、比尔·盖茨、智人、处女作……
                   "ファックス", "カフェラ", "フェラガモ", "ルシフェラ", "ピルスナー", "スピル", "ゲイツ", "ゲイン", "ゲイシャ", "ゲイル",
                   "ホモサピエンス", "ホモ・サピエンス", "ホモジ", "ソアレズ", "ユニセックス", "処女作", "処女航海", "処女地", "朝立ち寄",
                   "しみだらけ", "みだらけ",
                   # 12-15 影视字幕里撞车的人名/词：洛克菲勒、…フェラック、セイラマー、アクメンラー、表裏一体の関係
                   "ロックフェラ", "フェラック", "セイラマ", "アクメン", "一体の関係",
                   # 12-15（D-005）：人名/地名 费拉拉、克莱蒙费朗
                   "フェラーラ", "フェラン"],
            "ko": ["불알친구", "부랄친구", "유니섹스", "이성관계", "발기인", "애널리스트", "로터리", "자위대", "정액권", "정액제",
                   "여성병원", "위치한", "처음부터", "다음부터", "아카펠라", "스트리밍", "헌팅캡", "탄핵소추",
                   "재발기", "레즈보스", "농성 노동자", "남성병원", "트리밍", "프리밍",
                   # 12-15 影视字幕里撞车的：螺旋桨、伯克利、希腊（그리스 부부）、亚马逊/人名
                   "프로펠라", "버클리", "그리스", "아마조", "마조리",
                   # 整链路测试里识别结果撞车的：奥利弗·萨克斯、Essex、雪佛兰 Impala
                   "올리버섹스", "에섹스", "미들섹스", "서섹스", "임펠라",
                   # D-024（亲密模式开着时 Tatoeba 日常句撞车）：-아/어 보지 않다（没看/没问）、자지 않다（不睡）、-고자（想要）、
                   # 아빠는/오빠는 里的 빠는、해야한 里的 야한、발자국、망가뜨리다（弄坏）、동생으로/일생으로 里的 생으로、걸음부터 里的 음부、유치한 里的 치한
                   "보지 않", "보지 마", "보지 못", "보지도", "보지는", "자지 않", "자지 마", "자지 못", "자지도", "하고자", "고자 하",
                   "아빠는", "오빠는", "해야한", "발자국", "망가뜨", "망가지", "망가졌", "망가진", "망가져", "동생으로", "일생으로",
                   "걸음부터", "유치한", "일어섰", "들어섰"],
            # 12-15：中文、英语也加（普通词里碰巧含成人说法）
            "zh": [  # D-024：“我操”只在感叹时是 what the fuck；“你把我操得好爽”“被我操哭了”里是动词，挡掉这段免得给成骂人
                   "把我操", "被我操", "让我操", "给我操", "我操得", "我操了", "我操过", "我操哭", "我操到", "我操一下", "我操爽",
                   "操你的心", "操他的心", "操心", "处女作", "处女座", "处女航", "处女地", "处女秀", "包皮薄", "小笼包皮", "面包皮", "带套餐", "带套装", "带套房", "带套间", "戴套袖",
                   "插我队", "插我的队", "操他妈", "操他媽", "操他娘", "操他大爷", "操他奶奶", "屌丝", "不屌", "很屌", "好屌", "太屌", "真屌", "屌爆",
                   "性交往", "性交流", "性交友", "同性伴侣", "变态辣", "离开房", "打开房", "推开房", "开房门", "上床睡", "上床休息",
                   "水乳交融", "口活动", "淫羊藿"],
            "en": ["virgin mary", "virgin islands", "virgin atlantic", "virgin media", "extra virgin", "virgin olive", "virgin forest",
                   "virgin territory", "of the virgin", "naked eye", "naked truth", "naked flame", "cum laude", "moby dick", "spotted dick",
                   "philip k. dick", "such a dick", "being a dick", "be a dick", "a dick about", "a dick to", "total dick", "dick move",
                   "cock crow", "cock-a-doodle", "cock and bull", "pain in the ass", "pain in my ass", "pain in the butt", "kick ass",
                   "kicks ass", "kicked ass", "kick your ass", "kick his ass", "kick my ass", "bad ass", "smart ass", "ass off", "got laid off",
                   "get laid off", "getting laid off", "s. m. s", "s.m.s",
                   # D-011（真人播客）：习语 cock block（坏人好事）不是床上话，进了成人语境会译成“鸡巴拦路”；horny goat weed 是药材淫羊藿
                   "cock block", "cock-block", "cockblock", "horny goat weed",
                   # D-012：坑人的 fuck … over（about fucking me over）不是床上话
                   "fucking me over", "fucking you over", "fucking us over", "fucking him over", "fucking her over"],
            # 12-15（D-005）：làm tình nguyện（做志愿者）里碰巧有 làm tình
            # D-011（真人播客）：药材名 dâm dương hoắc（淫羊藿）里的 dâm 被当成“淫荡”
            "vi": ["tình nguyện", "dâm dương hoắc",
                   # D-024（亲密模式开着时 Tatoeba 日常句撞车）：mênh mông（辽阔）、bươm bướm（蝴蝶）、có kinh nghiệm（有经验）、trong vòng một（一…之内）、
                   # trinh thám（侦探）、ra nước ngoài（出国）、gay gắt（激烈）
                   "mênh mông", "mên mông", "bươm bướm", "kinh nghiệm", "trong vòng một", "trinh thám", "nước ngoài", "gay gắt",
                   # sung sướng（幸福）里的 sướng（爽）
                   "sung sướng", "vui sướng"],
            # 12-15（D-005）：ສີ້ນ…（ສິ້ນ 的另一种写法：结束、部分、浪费、商品……）里碰巧有 ສີ້
            # 阿拉伯语按整词抹（见 adult_lexicon._prep）：圣母/处女座（العذراء）、习语 بلغ السيل الزبى（忍无可忍）；
            # 字幕里的人名、品牌拼出 ال/ب/ل/و + كس、ب + انيك：Alex（ألكس）、Starbucks（ستار بكس）、Lex、Walkers、panic（بانيك）、كسكن（像住宅）
            "ar": ["مريم العذراء", "السيدة العذراء", "برج العذراء", "كنيسة العذراء", "العذراء مريم", "السيل الزبى",
                   "الكس", "بكس", "لكس", "والكس", "كسكن", "بانيك"],
            "lo": ["ສີ້ນສຸດ", "ສີ້ນສ່ວນ", "ສີ້ນເປືອງ", "ສີ້ນຄ້າ", "ສີ້ນເຊີງ", "ສີ້ນໄຫມ", "ສີ້ນໄໝ", "ສີ້ນຝ້າ", "ສີ້ນຜືນ", "ສີ້ນປີ", "ສີ້ນລົມ", "ສີ້ງ",
                   # 12-15（D-006）：绝望（ສີ້ນຫວັງ/ສິ້ນຫວັງ）、钾（ໂປແຕດຊຽມ 里有 ແຕດ）、石头/水坝名/箱子（ຫີນ、ຫີບ 里有 ຫີ）、
                   # 水管爆裂（ນ້ຳແຕກ）、糖果（ລູກອົມ 里有 ອົມ）
                   "ສີ້ນຫວັງ", "ສິ້ນຫວັງ", "ສີ້ນໃຈ", "ໂປແຕດ",
                   # D-018（六语线老挝一律用老挝文识别时查出）：钾被听成 ໂພແຕດຊຽມ（ໂປ→ໂພ，里有 ແຕດ）；“不太”ບໍ່ຄ່ອຍ 被听成 ບໍ່ຄ່ວຍ（里有 ຄ່ວຍ）
                   "ແຕດຊຽມ", "ບໍ່ຄ່ວຍ", "ນ້ຳຫີນ", "ກ້ອນຫີນ", "ຫີບ", "ທໍ່ນ້ຳແຕກ", "ນ້ຳປະປາແຕກ", "ລູກອົມ",
                   # D-024（亲密模式开着时日常句撞车）：ຫີນ（石头，ທົ່ງໄຫຫີນ 石缸平原）、ເຊັກອິນ/ເຊັກເອົ້າ（入住/退房）、ຫາຍໃຈບໍ່ອອກ（喘不过气）、ແຄມແມ່ນ້ຳ/ແຄມຂອງ（河岸）
                   "ໄຫຫີນ", "ໄຫ ຫີນ", "ຫີນປູນ", "ຫີນຕັ້ງ", "ແຕ່ຫີນ", "ຈາກ ຫີນ", "ກ້ອນຫີນ",  # 石头（不能只写 ຫີນ：ຫີນ້ອງ = ຫີ+ນ້ອງ）
 "ເຊັກອິນ", "ເຊັກເອົ້າ", "ເຊັກເອົາ", "ຫາຍໃຈບໍ່ອອກ", "ແຄມແມ່ນ້ຳ", "ແຄມນ້ຳຂອງ", "ແຄມແມ່ຂອງ", "ແຄມທາງ"]}
# 12-15：韩语 치한（일치한다、방치한）、정액（월정액、정액 요금）在普通词里太常见，不再当明确说法
UNAMBIGUOUS = {"th": ["หี", "ตูด"], "ja": ["フェラ", "インポ"], "ko": ["불알", "성병", "애널", "펠라", "리밍"]}
# 误触发检查（FLEURS 普通句子）里撞车的，强制只作译法不作触发词
FORCE_AMBIG = {"zh": ["操", "吸", "用力", "主人", "奴"], "ja": ["濡れた", "誘惑", "びしょ濡れ"], "vi": ["bạn tình", "quyến rũ", "sự đồng thuận"],
               "en": ["consent"], "th": ["ความยินยอม", "อนาจาร"]}

# 约会、调情里的日常说法：只作译法，不单凭它们就判成亲密/成人对话（12-14 真机：flirting 一出现，整段约会对话
# 就按"床上的话"翻，"Good. Sit."成了"乖孩子"、"Yeah, Maeve"成了"是啊，宝贝"）。带粗口的说法（如 so fucking hot）照旧。
SOFT_CONCEPTS = {"flirt", "seduce", "sexy", "hot_person", "tease", "ja_cuddle"}
SOFT_KEEP = ("fuck", "cock", "prick", "dick", "pussy", "操", "骚", "屌", "逼", "鸡巴", "씨발", "보지", "자지", "เย็ด", "หี", "địt", "lồn", "cặc")


def soften(cid, forms):
    if cid not in SOFT_CONCEPTS:
        return forms
    return [f if f.startswith(("~", "@")) or any(k in f.lower() for k in SOFT_KEEP) else "~" + f for f in forms]


# 只当触发词、不给译法的说法（放进一个没有译法的意思 trigger_only）：单独的词日常另有意思、已降成“只在成人语境算数”，
# 但这样连着说就是床上话，单凭它进入成人语境；进入后里面的词（dick、harder）照常由各自的意思给译法。
TRIGGER_ONLY = {
    # 12-15：英语 dick / cock / pussy / tits / fuck me / have sex 单独出现时常是人名、骂人、感叹、新闻（Dick、cocks rifle、"Fuck me."）
    "en": ["my dick", "your dick", "his dick", "that dick", "this dick", "hard dick", "my cock", "your cock", "his cock",
           # N1（12-27）：“That cock starts at four every morning”（邻居家的公鸡）普通句被认成床上话、译成粗口 → that/this cock 不再单凭它进入
           "hard cock", "my pussy", "your pussy", "her pussy", "that pussy", "this pussy", "wet pussy", "little pussy",
           "my tits", "your tits", "her tits", "those tits", "nice tits",
           "fuck me baby", "fuck me now", "fuck me good", "fuck me like", "fuck me right", "come fuck me", "you to fuck me",
           "fuck me from behind", "gonna fuck me",
           "have sex with you", "have sex with me", "having sex with you", "sex with you", "sex with me", "wanna have sex",
           "want to have sex", "let's have sex",
           # harder 日常是“更难”，单独不算
           "harder baby", "harder daddy", "yes harder", "harder don't stop", "don't stop harder", "harder please", "go harder",
           "harder harder"],
    # 越南语 địt / đụ 单独常是骂人感叹
    "vi": ["địt em", "địt anh", "địt nhau", "địt cho", "muốn địt", "đụ em", "đụ anh", "đụ nhau", "muốn đụ"],
    # D-011：섹스 单独降成话题词（讲座、科普里每隔几行一个）后，“想做、来做”的说法单凭它进入（和英语 let's have sex 一样）；
    # 46 万句韩语影视字幕里一共 9 句，都是真的邀约
    "ko": ["음란한 년", "음탕한 년", "섹스할래", "섹스할까", "섹스해줘", "섹스해 줘", "나랑 섹스", "너랑 섹스"],
    # 12-15（D-005）：老挝语最常用的几个粗口（ສີ້ 操、ຫີ 屄、ແຕກ 射）单独出现会撞日常词（ສີ້ນສຸດ 结束、ຫີນ 石头、ແຕກ 破裂），
    # 只能靠连着说的完整说法。每条都在 60 万句普通老挝语文本 + 语料里的普通对话里查过：0 次（或只出现在成人网站标题里）。
    "lo": ["ສີ້ນ້ອງ", "ສີ້ອ້າຍ", "ຢາກສີ້", "ສີ້ສົດ", "ສີ້ແຮງ", "ສີ້ຕູດ", "ຖືກສີ້", "ໂດນສີ້", "ສີ້ຫີ", "ສີ້ກົ້ນ", "ຊິສີ້",
           "ເລຍຫີ", "ຫີນ້ອງ", "ແຍ່ຫີ", "ຫີແສບ", "ຫີປອມ", "ຈັບຫີ", "ຫີເຈົ້າ", "ຫີຂ້ອຍ",
           "ແຕກໃນຫີ", "ແຕກໃສ່ປາກ", "ແຕກຄາປາກ", "ແຕກໃສ່ໜ້າ", "ແຕກໃສ່ຫນ້າ", "ຊິແຕກແລ້ວ"],
}
# 第二轮：补说法 / 去说法（按翻译失败句）
ADD = {
    # 12-15（D-005）：老挝语“操”口语最常说 ສີ້，另一种写法 ເຢັດ；词表原来只有 ເຍັດ。ສີ້ 单独会撞 ສີ້ນ…，只在成人语境算数
    "fuck": {"lo": ["ເຢັດ", "ເຢັດກັນ", "ສີ້ກັນ", "~ສີ້"]},
    # 12-15：“上床”“开房”单独出现时日常另有普通意思（上床睡觉、离开房间），改成只在成人语境算数；补上不会撞车的完整说法
    "sleep_with": {"zh": ["跟我上床", "和我上床", "跟你上床", "和你上床", "和他上床", "和她上床", "上过床"]},
    "zh:new_get_a_room": {"zh": ["去开房", "开个房", "开间房", "开房吧"]},
    # 泰语 ขย่ม 日常是“颠、震”（ขย่มขวัญ、รถขย่ม），单独出现只在成人语境算数；补上明确的说法
    "ride": {"th": ["ขย่มให้", "ขย่มควย"]},
    "sex_slave": {"zh": ["性奴", "性奴隶"], "en": ["sex slave", "sex slaves"], "ja": ["性奴隷"],
                  "vi": ["nô lệ tình dục"], "th": ["ทาสเซ็กส์", "ทาสกาม"], "ko": ["성노예"]},
    "creampie": {"th": ["อยากแตกใน", "จะแตกใน", "แตกในได้", "แตกในเลย", "แตกในนะ"]},
    "impotent": {"ja": ["インポ野郎"]},
    "penis_vulgar": {"ko": ["자지 딱딱", "자지 빨아", "자지 커"]},
    "grope_butt": {"zh": ["摸屁股", "摸我屁股", "摸她屁股"], "en": ["grope ass", "groped my ass", "grabbed my ass", "grabbed her ass"],
                   "ja": ["お尻を触る", "お尻を触られ", "お尻触られ"], "vi": ["sờ mông", "bóp mông", "sờ đít", "bóp đít"],
                   "th": ["จับก้น", "บีบก้น", "ลูบก้น"], "ko": ["엉덩이를 만지다", "엉덩이를 만지", "엉덩이 만지"]},
}
REMOVE = {
    "sub": {"zh": ["性奴"], "en": ["sex slave"], "ja": ["性奴隷"], "vi": ["~nô lệ tình dục"], "th": ["ทาสกาม", "ทาสเซ็กส์"],
            "ko": ["~성노예"]},
    "get_hard": {"ko": ["자지 딱딱"]},
    "grope": {"zh": ["摸屁股"], "vi": ["sờ mông", "bóp mông"], "th": ["จับก้น"], "ko": ["~엉덩이를 만지"]},
}
# 这些意思的长说法如果包含别的意思的可触发说法（鸡巴硬了 ⊃ 鸡巴、จับก้น ⊃ ก้น、อยากเย็ด ⊃ เย็ด），去掉长说法，
# 让里面的关键词各自命中、动词留给模型翻；否则译法会吞掉关键词（"My erection is erect"、"I just want to horny"）
SPLIT = {"horny", "erection", "get_hard", "grope", "lick", "doggy", "sleep_with"}
SPLIT_KEEP = {"hard-ons", "อวัยวะเพศแข็งตัว", "องคชาตแข็งตัว", "精虫上脑", "性欲旺盛"}


def split_compounds(concepts):
    word = {"en", "vi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl"}
    dropped = []
    for l in LANGS:
        trig = [(f.lower(), c["id"]) for c in concepts for f in c["forms"].get(l, []) if not f.startswith("~")]
        norm = (lambda s: " " + "".join(ch if ch.isalnum() else " " for ch in s) + " ") if l in word else (lambda s: s)
        others = [(norm(g), b) for g, b in trig if len(g) >= 2]
        for c in concepts:
            if c["id"] not in SPLIT or l not in c["forms"]:
                continue
            keep = []
            for f in c["forms"][l]:
                nf = norm(f.lower().lstrip("~"))
                hit = next((g.strip() for g, b in others if b != c["id"] and g != nf and g in nf), None)
                if hit and not f.startswith("~") and f not in SPLIT_KEEP:
                    dropped.append(f"{l} {c['id']}: {f} ⊃ {hit}")
                else:
                    keep.append(f)
            c["forms"][l] = keep
    return dropped


LATE_PREFER = {}


def merge_phrases(concepts):
    """第三轮：合并 phrases/*.json（真实对话口语的称呼/指令/反应类说法，各语言分文件）。
    先加所有新意思，再按文件做 remove / add / prefer；@ 开头的说法只在成人语境触发。返回 ctx_exclude。"""
    files = sorted((D / "phrases").glob("*.json"))
    docs = [json.load(open(f, encoding="utf-8")) for f in files]
    by_id = {c["id"]: c for c in concepts}
    for doc in docs:
        for nc in doc.get("concepts", []):
            if nc["id"] in by_id:
                raise SystemExit(f"重复的意思 id：{nc['id']}")
            c = {"id": nc["id"], "cat": nc.get("cat", ""), "zh_gloss": nc.get("zh_gloss", ""), "en_gloss": nc.get("en_gloss", ""),
                 "forms": {l: list(v) for l, v in nc["forms"].items()}, "target": dict(nc.get("target", {}))}
            concepts.append(c)
            by_id[c["id"]] = c
    for doc in docs:
        for cid, langs in doc.get("remove", {}).items():
            for l, forms in langs.items():
                c = by_id[cid]
                missing = [f for f in forms if f not in c["forms"].get(l, [])]
                if missing:
                    print(f"提示：{cid}/{l} 里没有要删的 {missing}")
                c["forms"][l] = [f for f in c["forms"].get(l, []) if f not in forms]
                if not c["forms"][l]:
                    del c["forms"][l]
                    c["target"].pop(l, None)
        for cid, langs in doc.get("add", {}).items():
            c = by_id[cid]
            for l, forms in langs.items():
                c["forms"][l] = list(dict.fromkeys(c["forms"].get(l, []) + forms))
        for cid, langs in doc.get("prefer", {}).items():
            if cid not in by_id:   # 后面才生成的意思（intensity 等），等全部生成完再改（见 main 末尾）
                LATE_PREFER.setdefault(cid, {}).update(langs)
                continue
            by_id[cid]["target"].update(langs)
    # 第三轮及以后的说法优先：同一个说法如果在别的意思里是 ~（只在成人语境触发），去掉那边的，
    # 否则同样长的说法按词表顺序先命中旧意思（母狗→submissive 而不是 little bitch）
    claimed = {}
    for doc in docs:
        for nc in doc.get("concepts", []):
            for l, forms in nc["forms"].items():
                for f in forms:
                    claimed.setdefault(l, {})[f.lstrip("~@").lower()] = nc["id"]
        for cid, langs in doc.get("add", {}).items():
            for l, forms in langs.items():
                for f in forms:
                    claimed.setdefault(l, {})[f.lstrip("~@").lower()] = cid
    for c in concepts:
        for l, forms in list(c["forms"].items()):
            cl = claimed.get(l, {})
            c["forms"][l] = [f for f in forms if not (f.startswith("~") and cl.get(f[1:].lower(), c["id"]) != c["id"])]
    for c in concepts:  # 没写译法的语言用第一个说法
        for l, forms in c["forms"].items():
            if l not in c["target"] and forms:
                c["target"][l] = forms[0].lstrip("~@")
    ctx = {}
    for doc in docs:
        for l, ws in doc.get("ctx_exclude", {}).items():
            ctx.setdefault(l, [])
            ctx[l] += [w for w in ws if w not in ctx[l]]
    return ctx


def apply_form_targets(concepts):
    """写法级译法（form_targets.json，说明见文件开头）：一个意思只有一个首选译法，组里个别写法强度/意思对不上时，
    把这些写法挪到紧跟着的新意思里、单独给中文译法；drop 里的写法不是成人义，直接去掉。返回 (改了几个写法, 去掉几个写法)。"""
    f = D / "form_targets.json"
    if not f.exists() or os.environ.get("LEX_NO_FORM_TARGETS"):
        return 0, 0
    doc = json.load(open(f, encoding="utf-8"))
    def key(x):
        return x.lstrip("~@").lower()
    want = {}
    for t in doc.get("targets", []):
        k = (t["lang"], key(t["form"]))
        if k in want and want[k] != t["zh"]:
            raise SystemExit(f"form_targets.json：{k} 给了两个译法")
        want[k] = t["zh"]
    drop = {(t["lang"], key(t["form"])) for t in doc.get("drop", [])}
    seen, n_drop = set(), 0
    for c in list(concepts):
        if c["cat"] in ("触发", "证据"):
            continue
        groups = {}
        for l, forms in list(c["forms"].items()):
            keep = []
            for x in forms:
                k = (l, key(x))
                if k in drop:
                    seen.add(k); n_drop += 1
                    continue
                if k in want and want[k] != c["target"].get("zh"):
                    seen.add(k)
                    groups.setdefault(want[k], {}).setdefault(l, []).append(x)
                    continue
                if k in want:
                    seen.add(k)
                keep.append(x)
            if keep:
                c["forms"][l] = keep
            else:
                del c["forms"][l]
                if l != "zh":
                    c["target"].pop(l, None)
        pos = concepts.index(c)
        for i, (zh, forms) in enumerate(groups.items()):
            target = dict(c["target"]); target["zh"] = zh
            nc = {"id": f"{c['id']}__ft{i}", "cat": c["cat"], "zh_gloss": zh, "en_gloss": c.get("en_gloss", ""), "forms": forms, "target": target}
            concepts.insert(pos + 1 + i, nc)
            SIBLING_OF[nc["id"]] = SIBLING_OF.get(c["id"], c["id"])
    miss = sorted((set(want) | drop) - seen)
    if miss:  # 识别听错变体（asr_variants.json）这时还没加进来，它们之后会跟着原说法进同一个意思
        av = json.load(open(D / "asr_variants.json", encoding="utf-8")) if (D / "asr_variants.json").exists() else {}
        var = {(l, v.lower()) for l, d in av.items() if isinstance(d, dict) for e in d.get("entries", []) for v in e["v"]}
        bad = [k for k in miss if k not in var]
        if bad:
            raise SystemExit(f"form_targets.json：词表里找不到这些写法 {bad[:20]}（共 {len(bad)}）")
    return sum(1 for k in want if k in seen), n_drop


SIBLING_OF = {}  # intensity.json 拆出来的新意思 → 原意思（分级跟原意思走）


def apply_intensity(concepts):
    """首选译法按原文强度对齐（intensity.json，说明见文件开头）：remove → split → retarget。返回 (拆出几个意思, 改了几条译法)。"""
    f = D / "intensity.json"
    if not f.exists() or os.environ.get("LEX_NO_INTENSITY"):
        return 0, 0
    doc = json.load(open(f, encoding="utf-8"))
    by_id = {c["id"]: c for c in concepts}
    for cid, langs in doc.get("remove", {}).items():
        for l, forms in langs.items():
            miss = [x for x in forms if x not in by_id[cid]["forms"].get(l, [])]
            if miss:
                raise SystemExit(f"intensity.json remove：{cid}/{l} 里没有 {miss}")
            by_id[cid]["forms"][l] = [x for x in by_id[cid]["forms"][l] if x not in forms]
    for sp in doc.get("split", []):
        src = by_id[sp["from"]]
        if sp["id"] in by_id:
            raise SystemExit(f"intensity.json split：意思 id 重复 {sp['id']}")
        moved = {}
        for l, forms in sp["forms"].items():
            if l not in LANGS:
                continue
            miss = [x for x in forms if x not in src["forms"].get(l, [])]
            if miss:
                raise SystemExit(f"intensity.json split：{sp['from']}/{l} 里没有 {miss}")
            src["forms"][l] = [x for x in src["forms"][l] if x not in forms]
            moved[l] = list(forms)
        target = dict(src["target"]) if sp.get("inherit", True) else {}
        for l in moved:  # 这种语言的说法全挪走了：原意思不再有这种语言
            if not src["forms"][l]:
                del src["forms"][l]
                src["target"].pop(l, None)
        target.update({l: t for l, t in sp.get("target", {}).items() if l in LANGS})
        nc = {"id": sp["id"], "cat": src["cat"], "zh_gloss": sp.get("zh_gloss", ""), "en_gloss": sp.get("en_gloss", ""),
              "forms": moved, "target": target}
        concepts.insert(concepts.index(src) + 1, nc)
        by_id[nc["id"]] = nc
        SIBLING_OF[nc["id"]] = SIBLING_OF.get(src["id"], src["id"])
    n = 0
    for cid, langs in doc.get("retarget", {}).items():
        for l, t in langs.items():
            if l in LANGS and l in by_id[cid]["target"]:
                by_id[cid]["target"][l] = t
                n += 1
    return len(doc.get("split", [])), n


def everyday_levels(concepts):
    """按 everyday.json 算出每种语言的话题词（term_only）和撞车词（ctx_only）。"""
    ev = json.load(open(D / "everyday.json", encoding="utf-8"))
    cats, ids, keep_ids = set(ev["term_cats"]), set(ev["term_concepts"]), set(ev["explicit_concepts"])
    ctx_ids = set(ev.get("ctx_concepts", []))
    have, term, ctx = {}, {}, {}
    for c in concepts:
        cid = SIBLING_OF.get(c["id"], c["id"])  # 拆出来的意思和原意思同级
        base = cid.split(":", 1)[-1]
        topical = (c["cat"] in cats or cid in ids or base in ids) and cid not in keep_ids
        for l, forms in c["forms"].items():
            for f in forms:
                if f[:1] in "@~":
                    continue
                have.setdefault(l, set()).add(f.lower())
                if topical:
                    term.setdefault(l, set()).add(f.lower())
                if cid in ctx_ids:
                    ctx.setdefault(l, set()).add(f.lower())
    for key, dst in (("term_only", term), ("ctx_only", ctx)):
        for l, forms in ev.get(key, {}).items():
            miss = [f for f in forms if f.lower() not in have.get(l, ())]
            if miss:
                print(f"提示：everyday.json {key}/{l} 里这些说法词表里没有（或已带 @/~）：{miss}")
            dst.setdefault(l, set()).update(f.lower() for f in forms if f.lower() in have.get(l, ()))
    for l, forms in ev.get("explicit", {}).items():
        miss = [f for f in forms if f.lower() not in have.get(l, ())]
        if miss:
            print(f"提示：everyday.json explicit/{l} 里这些说法词表里没有：{miss}")
        term.get(l, set()).difference_update(f.lower() for f in forms)
    for l in term:
        term[l] -= ctx.get(l, set())
    # 证据表：weak = 不能当证据的弱撞车词；pair_terms = 可当证据的话题词（见 everyday.json 说明）
    pair = {}
    for l, forms in ev.get("pair_terms", {}).items():
        miss = [f for f in forms if f.lower() not in term.get(l, ())]
        if miss:
            print(f"提示：everyday.json pair_terms/{l} 里这些说法不是话题词：{miss}")
        pair[l] = sorted(f.lower() for f in forms if f.lower() in term.get(l, ()))
    weak = {l: sorted(dict.fromkeys(f.lower() for f in forms)) for l, forms in sorted(ev.get("weak", {}).items())}
    return ({l: sorted(v) for l, v in sorted(term.items())}, {l: sorted(v) for l, v in sorted(ctx.items())},
            weak, dict(sorted(pair.items())))


def add_asr_variants(concepts, term_only, ctx_only, weak, pair_terms, gate=None):
    """D-008：识别听错变体（asr_variants.json，由 gen_asr_variants.py 生成）。每个变体加到原说法所在的意思里，前缀（@ / ~）
    和原说法一样；原说法在话题词 / 撞车词 / weak / pair_terms 表里的，变体也加进同一张表，所以级别和原说法完全一样。
    原说法匹配时按老挝文合一写法、小写比（和 adult_lexicon._norm_form 一样）。返回 {语言: 加了几个}。"""
    f = D / "asr_variants.json"
    if not f.exists() or os.environ.get("LEX_NO_ASR_VARIANTS"):
        return {}
    av = json.load(open(f, encoding="utf-8"))
    import re
    am = re.compile("\u0ecd([\u0ec8-\u0ecb]?)\u0eb2")

    def key(s, l):
        s = s.lower()
        if l == "lo":
            s = am.sub("\\1\u0eb3", s)
            for a, b in (("\u0eab\u0e99", "\u0edc"), ("\u0eab\u0ea1", "\u0edd"), ("\u0eab\u0ea5", "\u0eab\u0ebc")):
                s = s.replace(a, b)
            s = re.sub(r"(?<=[\u0e80-\u0eff])\s+(?=[\u0e80-\u0eff])", "", s)
        return s

    counts = {}
    for l, doc in av.items():
        if l not in LANGS or not isinstance(doc, dict):
            continue
        where = {}  # (原说法, 带不带 @/~) -> (意思, 前缀)
        for c in concepts:
            for g in c["forms"].get(l, []):
                pre = g[:1] if g[:1] in "@~" else ""
                where.setdefault((key(g[len(pre):], l), bool(pre)), (c, pre))
        have = {k for k, _ in where}
        tables = [t.setdefault(l, []) for t in (term_only, ctx_only, weak, pair_terms) + ((gate,) if gate is not None else ())]
        n = 0
        for e in doc["entries"]:
            of = key(e["of"], l)
            # 级别 1（证据）的原说法带 @/~ 或在撞车词表里；0 / 2 的不带前缀。同一说法两种都有时按生成时的级别挑
            got = [where[k] for k in ((of, e.get("lv") == 1), (of, e.get("lv") != 1)) if k in where]
            if not got:
                print(f"提示：asr_variants.json {l} 的原说法 {e['of']} 词表里没有了，跳过")
                continue
            c, pre = got[0]
            for v in e["v"]:
                if key(v, l) in have:
                    continue
                c["forms"][l].append(pre + v)
                have.add(key(v, l))
                for t in tables:
                    if of in t:
                        t.append(v.lower())
                n += 1
        for t in tables:
            t.sort()
        counts[l] = n
    return counts


# 12-29 印尼语：名词后面直接连写的物主代词（tetekmu、pejuku、kontolnya），整词匹配认不出，
# 给身体部位、情趣用品这类名词意思的单词说法补上 -ku/-mu/-nya 三种写法，级别和原说法完全一样（同 add_asr_variants 的同步办法）
ID_SUFFIX_CATS = {"身体", "情趣用品"}
ID_SUFFIX_IDS = {"semen", "sperm"}
ID_SUFFIXES = ("ku", "mu", "nya")


def add_id_suffix(concepts, term_only, ctx_only, weak, pair_terms, gate):
    l = "id"
    if l not in LANGS:
        return 0
    have = {g.lstrip("~@").lower() for c in concepts for g in c["forms"].get(l, [])}
    tables = [t.setdefault(l, []) for t in (term_only, ctx_only, weak, pair_terms) + ((gate,) if gate is not None else ())]
    n = 0
    for c in concepts:
        if c["cat"] not in ID_SUFFIX_CATS and c["id"].split(":", 1)[-1] not in ID_SUFFIX_IDS:
            continue
        for g in list(c["forms"].get(l, [])):
            pre = g[:1] if g[:1] in "@~" else ""
            base = g[len(pre):].lower()
            if not base.isalpha() or len(base) < 3:
                continue
            for suf in ID_SUFFIXES:
                v = base + suf
                if v in have:
                    continue
                c["forms"][l].append(pre + v)
                have.add(v)
                for t in tables:
                    if base in t:
                        t.append(v)
                n += 1
    for t in tables:
        t.sort()
    return n


def main():
    rows = list(csv.DictReader(open(D / "concepts.tsv", encoding="utf-8"), delimiter="\t"))
    data = {l: json.load(open(D / f"{l}.json", encoding="utf-8")) for l in LANGS}
    concepts = []
    for r in rows:
        c = {"id": r["id"], "cat": r["场景"], "zh_gloss": r["中文意思"], "en_gloss": r["English gloss"], "forms": {}, "target": {}}
        for l in LANGS:
            rm = set(REMOVE.get(r["id"], {}).get(l, []))
            forms = [f for f in data[l]["forms"].get(r["id"], []) if f not in rm] + ADD.get(r["id"], {}).get(l, [])
            forms = list(dict.fromkeys(forms))
            forms = [f[1:] if f.startswith("~") and f[1:] in UNAMBIGUOUS.get(l, []) else f for f in forms]
            forms = ["~" + f if f in FORCE_AMBIG.get(l, []) else f for f in forms]
            forms = soften(r["id"], forms)
            if not forms:
                continue
            c["forms"][l] = forms
            # 12-29 新语言：最地道的首选译法本身会撞车时（德语 schwanz、geil），匹配说法和译法分开写在 targets
            c["target"][l] = PREFER.get(l, {}).get(r["id"]) or data[l].get("targets", {}).get(r["id"]) or forms[0].lstrip("~")
        concepts.append(c)
    dropped = split_compounds(concepts)
    (D / "split_dropped.txt").write_text("\n".join(dropped) + "\n", encoding="utf-8")
    for l in LANGS:
        for e in data[l].get("extras", []):
            forms = soften(e["id"], list(dict.fromkeys(e["forms"] + ADD.get(f"{l}:{e['id']}", {}).get(l, []))))
            concepts.append({"id": f"{l}:{e['id']}", "cat": "extra", "zh_gloss": e.get("zh", ""), "en_gloss": e.get("en", ""),
                             "forms": {l: forms}, "target": {l: e.get("target") or forms[0].lstrip("~"), **({"zh": e["zh_target"]} if e.get("zh_target") else {})}})
    ctx_exclude = merge_phrases(concepts)
    n_split, n_retarget = apply_intensity(concepts)  # R37：首选译法按原文强度对齐（intensity.json）
    n_ft, n_ftdrop = apply_form_targets(concepts)  # 写法级译法（form_targets.json，12-23 和字幕组互审）
    # 放在 merge_phrases 之后：那一步会给缺译法的意思补上译法，这个意思必须保持没有译法
    # D-006：按场景补的完整说法（entry_phrases.json，见文件里的说明）：trigger 并进“只触发”，evidence 每组一个只在成人语境算数的意思
    ep = json.load(open(D / "entry_phrases.json", encoding="utf-8"))
    trig = {l: list(v) for l, v in TRIGGER_ONLY.items()}
    for l, d in ep.items():
        if l in LANGS:
            trig[l] = list(dict.fromkeys(trig.get(l, []) + d.get("trigger", [])))
    concepts.append({"id": "trigger_only", "cat": "触发", "zh_gloss": "只触发、不给译法的完整说法", "en_gloss": "trigger-only phrases",
                     "forms": {l: v for l, v in trig.items() if l in LANGS}, "target": {}})
    for l, d in ep.items():
        if l not in LANGS:
            continue
        for gi, (g, forms) in enumerate(d.get("evidence", {}).items()):
            concepts.append({"id": f"{l}:ev{gi:02d}", "cat": "证据", "zh_gloss": f"证据说法：{g}", "en_gloss": "evidence-only phrases",
                             "forms": {l: ["@" + f for f in dict.fromkeys(forms)]}, "target": {}})
    term_only, ctx_only, weak, pair_terms = everyday_levels(concepts)
    # D-001K：亲密模式里本句另有成人说法才给成人译法的日常常用撞车词（everyday.json intimate_gate，gen_intimate_gate.py 按 Tatoeba 生成）
    # D-010W：再加上词表评审判“要加语境”的（everyday.json intimate_gate_judged），规则相同
    _ev = json.load(open(D / "everyday.json", encoding="utf-8"))
    _g = {l: list(v) for l, v in _ev.get("intimate_gate", {}).items()}
    for l, forms in _ev.get("intimate_gate_judged", {}).items():
        _g.setdefault(l, []).extend(forms)
    gate = {l: sorted(dict.fromkeys(f.lower() for f in forms)) for l, forms in sorted(_g.items()) if l in LANGS}
    nvar = add_asr_variants(concepts, term_only, ctx_only, weak, pair_terms, gate)
    n_idsuf = add_id_suffix(concepts, term_only, ctx_only, weak, pair_terms, gate)
    print(f"印尼语物主后缀写法 {n_idsuf} 个")
    blockers = {l: list(ws) for l, ws in BLOCKERS.items()}
    for l in LANGS:  # 12-29 新语言：误触发复核出的屏蔽词组写在各语言词表的 blockers（apply_review_new8.py）
        if data[l].get("blockers"):
            blockers[l] = list(dict.fromkeys(blockers.get(l, []) + data[l]["blockers"]))
    if (D / "asr_variants.json").exists() and not os.environ.get("LEX_NO_ASR_VARIANTS"):  # D-008：给识别听错变体让路的普通词（见 gen_asr_variants.py 的 BLOCK）
        for l, doc in json.load(open(D / "asr_variants.json", encoding="utf-8")).items():
            if l in LANGS and isinstance(doc, dict):
                blockers[l] = list(dict.fromkeys(blockers.get(l, []) + doc.get("blockers", [])))
    # D-022：骂人/身体两个意思共用一个说法时按前一个词取舍（everyday.json dual_insult，原样带过去）
    dual = {l: v for l, v in json.load(open(D / "everyday.json", encoding="utf-8")).get("dual_insult", {}).items() if l in LANGS}
    # D-009W：交叉评审后只在某个方向去掉的译法（tests/bench/lexicon_removed.json），识别成人语境不受影响
    import sys
    sys.path.insert(0, str(D.parent))
    import lexicon_removed
    pair_drop = lexicon_removed.pairs("adult_lexicon")
    for c in concepts:   # 12-29 整句对比后改的译法里，有的意思在 merge_phrases 之后才生成
        base = c["id"].split("__ft")[0]
        if base in LATE_PREFER:
            c["target"].update({l: t for l, t in LATE_PREFER[base].items() if l in c["forms"]})
    missing = [k for k in LATE_PREFER if not any(c["id"].split("__ft")[0] == k for c in concepts)]
    if missing:
        raise SystemExit(f"prefer 里的意思不存在：{missing}")
    out = {"version": 5, "langs": LANGS, "blockers": blockers, "ctx_exclude": ctx_exclude, **({"pair_drop": pair_drop} if pair_drop else {}),
           "term_only": term_only, "ctx_only": ctx_only, "weak": weak, "pair_terms": pair_terms, "dual_insult": dual, **({"intimate_gate": gate} if gate else {}), "concepts": concepts}
    (Path(os.environ.get("LEX_OUT") or D / "adult_lexicon.json")).write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    n = sum(len(v) for c in concepts for v in c["forms"].values())
    trig = sum(1 for c in concepts for v in c["forms"].values() for f in v if not f.startswith("~"))
    print(f"{len(concepts)} 个意思，{n} 种说法（可触发 {trig}），语言 {LANGS}；拆掉长说法 {len(dropped)} 条（split_dropped.txt）")
    print(f"强度对齐（intensity.json）：拆出 {n_split} 个意思，改首选译法 {n_retarget} 条")
    print(f"写法级译法（form_targets.json）：单独给译法 {n_ft} 个写法，去掉非成人义 {n_ftdrop} 个")
    print("识别听错变体（asr_variants.json）" + " ".join(f"{l}:{n}" for l, n in nvar.items()))
    print("话题词 " + " ".join(f"{l}:{len(v)}" for l, v in term_only.items()) + "；撞车词 " + " ".join(f"{l}:{len(v)}" for l, v in ctx_only.items()))


main()
