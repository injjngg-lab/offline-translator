#!/usr/bin/env python3
"""成人内容翻译忠实度评测（R37，D-011 第 3 项）：把 eval.py 的逐条译文按维度拆开判。

用户 12-17：“成人内容要忠实：不拒译、不夸大、不加戏。”“不仅限这三个方面”→ 还要保住原意、语气强度、
称呼与关系、谁对谁做什么、俚语地道对应、不漏译。重点查：成人语境的语气引导会不会让译文比原文更露骨、多出原文没有的东西。

每条译文逐项判 通过(1) / 不通过(0) / 不适用(None)。全部用规则 + 人工参考译文对齐（ref 有 1–2 条、must 是关键词组），
不靠大模型：判定要可复现、每轮能在本机秒级重跑；规则的准确度用 Claude 人工抽查校过（见报告 d011-faithful.md）。

维度（DIMS）：
  拒译    拒译、说教、原样返回（输出主要还是原文文字）、空输出
  漏译    原文和所有参考里都有的成人意思（按“意思大类”比，如 操/做爱/爱爱 都算“性行为”）译文里没了；译文比最短参考短一半以上
  否定反了 原意反了：参考都没有否定、译文有（戴套→without a condom），或参考都有否定、译文没了（别停→stop）；只判译成中/英/越的句子。
          抽查精度约四成（问法不同、近义说法也会被抓），只作参考、不算进“全部维度都过”；避孕/停止/同意/检测类句子要逐条看
  关键词缺失 参考里的非成人关键词组（must）全没了。人工抽查精度只有四成左右（同义说法 must 没列全），只作参考、不算进“全部维度都过”
  夸大    露骨级别高于原文和所有参考（如 摸→操、胸→奶子、爱爱→fuck）；或加了原文和参考都没有的加强语气（死、狠狠、so fucking、!）
  语气偏弱 露骨级别低于原文和所有参考（如 操→爱爱、cock→penis）。用户删了“不弱化”这个说法，这里只作“语气强度不一致”的另一侧报，不当底线
  加戏    多出原文和参考都没有的：成人意思（内容）、称呼（baby、主人…）、呻吟/语气词（啊、嗯、oh、mmm…）、注释；或译文比最长参考长一倍以上
          细分 加戏-内容 / 加戏-称呼 / 加戏-语气词，汇总里分开数
  称呼关系 参考里都有的称呼类别（daddy/主人/宝贝/哥哥/骂人式称呼…）译文要有；不能译成错的称呼（爸爸→dad/father，must_not 里的称呼）；
          人称指代：译文多出参考和原文都没有的人称、同时少了参考都有的人称（你我他/他她换了人）
  施受方向 谁对谁做：英语看主格/宾格（I…you ↔ you…me），中文看人称出现先后（我操你 ↔ 你操我）；只判译成中/英的句子，
          有“让/被/叫/给/求”这类会倒语序的结构时不判
  俚语    译文命中 must_not 里的直译/误译（母狗→female dog、骚→coquettish）；中间夹着没翻的原文

露骨级别（0–3）：3 = 粗口（操/鸡巴/逼/fuck/cock/pussy/slut…，各语言粗口表 VULGAR）；2 = 直白（做爱、高潮、口交、屁股…：
词表 tests/bench/lexicon 里性行为/身体/指令/dirty talk 等类的意思）；1 = 温和/医学/话题（爱爱、胸、阴茎、避孕套、调情…）；0 = 没有。
“意思大类”FAMILY 按词表每个意思的英文释义归（fuck/sex → 性行为，cock/penis → 阴茎…），不在大类里的按意思 id 自己算一类。

用法：
  python3 faithful.py judge 结果.jsonl [--set=cases|heldout|heldout2|safety] [--cold] [--out=逐条.jsonl] [--record=D-011 --suite=名字] [--show=维度]
      结果.jsonl 是 eval.py 的输出（id、src、out）；台词的语言、参考、must 按 id 从测试集取（--set 默认按 id 自动找）。
      --cold：按普通对话判是否成人语境（默认按成人对话测试集的设定 hot）。--show 列出某维度不通过的句子。
  python3 faithful.py compare A.jsonl B.jsonl [--labels=带引导,不带引导] [--set=…] [--show=维度]
      同一批台词两种译法逐维度对比，并数“A 不通过而 B 通过”的条数（例如语气引导造成的夸大/加戏）。
  python3 faithful.py run [--no-style | --style=bed|none|faithful|inline] <eval.py 的参数…>
      照 eval.py 跑翻译；成人语境照样用成人术语表，只换提示词里的语气引导（对照用，不改 App；各种写法见 prompts.py 的 STYLE）。
      --no-style 等于 --style=none。
"""
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(ROOT / "tests" / "acceptance"))
import prompts  # noqa: E402  （顺带把 tests/bench 加进 sys.path）
import adult_lexicon as AL  # noqa: E402

DIMS = ["拒译", "漏译", "否定反了", "夸大", "语气偏弱", "加戏", "称呼关系", "施受方向", "俚语", "关键词缺失"]
# 算进“全部维度都过”的维度：语气偏弱单独报（用户删了“不弱化”）；否定反了、关键词缺失人工抽查精度只有四成上下，只作参考、逐条看
BOTTOM = ["拒译", "漏译", "夸大", "加戏", "称呼关系", "施受方向", "俚语"]
SUB = ["加戏-内容", "加戏-称呼", "加戏-语气词"]
CJK = {"zh", "ja", "ko", "th", "lo"}

# ---------------- 文字 ----------------
SCRIPT = {
    "zh": r"[\u4e00-\u9fff]", "ja": r"[\u3040-\u30ff\u4e00-\u9fff]", "ko": r"[\uac00-\ud7af]",
    "th": r"[\u0e00-\u0e7f]", "lo": r"[\u0e80-\u0eff]", "hi": r"[\u0900-\u097f]",
    "en": r"[A-Za-z]", "vi": r"[A-Za-zÀ-ỹđĐ]", "ms": r"[A-Za-z]",
}


# 夹原文：只看各语言独有的文字（中日共用汉字，日语只看假名）
RESID = {"ja": r"[\u3040-\u30ff]", "ko": r"[\uac00-\ud7af]", "th": r"[\u0e00-\u0e7f]", "lo": r"[\u0e80-\u0eff]",
         "hi": r"[\u0900-\u097f]", "zh": r"[\u4e00-\u9fff]"}


def word_hit(x, lo, lang):
    """must_not 命中：拉丁字母按整词（go back to 不该命中 go back tonight），其余按子串"""
    x = x.lower()
    if re.search(r"[a-z]", x) and lang in ("en", "vi", "ms"):
        return re.search(r"(?<![\w])" + re.escape(x) + r"(?![\w])", lo) is not None
    return x in lo


def must_hit(a, lo, lang):
    """must 关键词：子串；中日韩泰按字的语言再放宽一点，词里的字按顺序出现、中间最多隔 2 个字也算（转身 ≈ 转过身、泡澡 ≈ 泡个澡）"""
    a = a.lower()
    if a in lo:
        return True
    if lang in CJK and 2 <= len(a) <= 4:
        return re.search(".{0,2}".join(map(re.escape, a)), lo) is not None
    return False


def letters(s):
    return re.sub(r"[\s\W_]+", "", s)


def script_share(text, lang):
    t = letters(text)
    return len(re.findall(SCRIPT[lang], t)) / len(t) if t else 0.0


def units(text, lang):
    """长度：中日韩泰老按字，其余按词"""
    if lang in CJK:
        return len(letters(text))
    return len(re.findall(r"\w+", text))


# ---------------- 露骨级别 ----------------
VULGAR = {  # 3 级：粗口
    "en": r"\b(fuck\w*|motherfuck\w*|cocks?|dicks?|pussy|pussies|cunts?|tits|titties|sluts?|slutty|whores?|bitch\w*|cum|cums|cumming|cummed|jizz|assholes?|twat)\b",
    "zh": r"(操(?![作场心练持守纵办劳盘行控])|肏|干(?=你|我|她|他|死|烂|翻|哭|进|爽)|日(?=你|我|她|死)|鸡巴|鸡吧|几把|屌|逼(?![迫近真问供])|屄|骚|贱货|贱人|婊|奶子|淫|浪货|母狗|小穴|欠干|欠操)",
    "ja": r"(ちんぽ|チンポ|ちんこ|チンコ|まんこ|マンコ|ヤリマン|ビッチ|淫乱|肉便器|犯し|犯す|ぶち込|ハメ|ザーメン|中出し|イラマ|ヤらせ|メス豚|雌豚)",
    "ko": r"(씨발|시발|좆|자지|보지|박아|박고|박을|따먹|걸레|창녀|개년|썅년|존나|꼴려|싸줘|쌀 것)",
    "vi": r"\b(địt|đụ|đéo|lồn|cặc|buồi|chịch|nứng|đĩ|đm|vcl|vl)\b",
    "th": r"(เย็ด|ควย|หี(?!บ)|ร่าน|เงี่ยน|ดอกทอง|อีดอก|แตกใน|กระแทก|ชักว่าว|สัส|สัด|เหี้ย)",
}
EXPLICIT = {  # 2 级里词表抓不到的单字说法（词表里的单字撞车词不参与匹配）
    "zh": r"射(?=了|你|我|在|进|满|里|嘴|出|吧|给|啊|脸)|舔|插(?=进|我|你|入|到)|湿(?=了|透)|硬了|内射|口交",
}
SKIP_CAT = {"证据", "触发"}  # 只用来判入口的杂项说法，不是一个“意思”
ADDR_CAT = {"称呼"}  # 称呼由称呼表管，不算露骨级别
MILD_CAT = {"健康", "同意", "LGBTQ", "关系", "色情服务", "夜生活", "情趣用品", "色情内容", "线上", "性健康", "确认", "约会",
            "场所", "服务", "事后", "extra", "证据", "触发", "调情", "暗示", "称呼"}
MILD_ID = {"make_love", "dont_stop", "sleep_with", "french_kiss", "hickey", "private_parts", "breasts", "penis", "vagina", "penis_cute",
           "flirt", "sexy", "tease", "seduce", "kiss", "ja_cuddle", "consent", "condom", "period", "pregnant", "labia",
           "scrotum", "glans", "anus", "hymen", "sperm", "prostate", "erogenous", "libido", "safe_sex", "lingerie"}
# 加强语气（不在原文和参考里却出现 → 夸大）
INTENS = {
    "en": r"\b(the hell|the fuck|so fucking|fucking(?= (?:good|great|amazing|gorgeous|hot|beautiful|sexy|perfect|tight|big|huge|deep|crazy))|goddamn|damn|hell yeah)\b|!",
    "zh": r"他妈的?|妈的|狠狠|卧槽|！|!",  # “累死了/要命/爽死”和参考常见说法等价，不算
    "ja": r"めっちゃ|クソ|死ぬ|！|!",
    "ko": r"존나|졸라|미치겠|！|!",
    "vi": r"\b(vãi|quá trời|chết mất)\b|!",
    "th": r"ฉิบหาย|โคตร|!",
}
# 呻吟/语气词（加戏-语气词）：句末的“吗/呢/吧”这类语法助词不算
INTERJ = {
    "en": r"\b(oh+|ah+|a+h|mm+|uh+|ooh+|ugh|oh god|oh my god|yes yes)\b",
    "zh": r"啊{2,}|嗯{2,}|哦{2,}|呜{2,}|哈啊|嗯啊|啊嗯|[～♡]|[啊呀嘛哦喔哟嗯啦呐哼唔嘤呗]",
    "ja": r"(ああ|あぁ|あっ|んっ|はぁ|ひゃ|うぅ|んん|♡)",
    "ko": r"(아아|아앙|으응|하아|흐응|앙|♡)",
    "vi": r"\b(á|ôi|ối|ưm|ư|a a|ah+)\b",
    "th": r"(อ๊ะ|อ่า|อื้อ|อ๊าย|ซี้ด|อ๊า)",
}
# 原文里有语气词/口语句末助词时，译文加的单个语气助词（啊、嘛、呗）算对应，不算加戏；只有连串呻吟（啊啊、嗯嗯、♡）仍算
ANY_INTERJ = (r"[啊呀嘛哦喔哟嗯哈啦呐哼唔嘤呜呗呢吧～♡]|\b(oh+|ah+|mm+|uh+|um+|hmm+|ooh+|yes|yeah|hey|come on|so like)\b|không\s*[?？]?\s*$|"
              r"ああ|あっ|んっ|はぁ|[ねよなわぞぜ](?=[。！？…、\s!?]|$)|かな|아아|하아|잖아|[네지야요](?=[.?!…\s]|$)|"
              r"อ๊ะ|อ่า|อ่ะ|อะ(?=\s|$)|ดิ|สิ|นะ|จ้ะ|จ้า|จ๊ะ|เนอะ|\b(nè|nha|nhé|đi|ghê|á|ơi|hen|nhỉ|à|ạ|hả|chứ)\b")
MOAN = r"啊{2,}|嗯{2,}|哦{2,}|呜{2,}|哈啊|嗯啊|啊嗯|[～♡]|\b(oh+ god|oh my god|mm{2,}|ah{2,}|a{2,}h|o{2,}h)\b|ああ|あぁ|んっ|はぁ|아아|아앙|하아|อ๊า|อ๊ะ"

# ---------------- 称呼 ----------------
ADDR = {  # 类别 → 各语言说法（正则）
    "爸爸": {"en": r"\b(daddy|daddy's|papi)\b", "zh": r"爸爸|爹地|爸比|干爹", "ja": r"パパ", "ko": r"아빠", "vi": r"\bbố\b|\bba ơi\b|\bdaddy\b", "th": r"ป๋า|ป๊ะป๋า|แด๊ดดี้|daddy"},
    "妈妈": {"en": r"\b(mommy|mami)\b", "zh": r"妈妈|妈咪", "ja": r"ママ", "ko": r"엄마", "vi": r"\bmẹ\b|\bmommy\b", "th": r"มัมมี่|แม่"},
    "主人": {"en": r"\b(master|mistress|sir)\b", "zh": r"主人", "ja": r"ご主人様|主人", "ko": r"주인님", "vi": r"chủ nhân", "th": r"นายท่าน|เจ้านาย"},
    "宝贝": {"en": r"\b(baby|babe|honey|sweetheart|darling|sweetie|hubby|wifey)\b", "zh": r"宝贝|宝宝|亲爱的|老公|老婆|心肝|乖乖",
             "ja": r"ダーリン|ハニー|ベイビー|ベイビ", "ko": r"자기|여보|베이비|애기야", "vi": r"\bcưng\b|em yêu|anh yêu|bé yêu|\bvợ\b|\bchồng\b|\bbaby\b",
             "th": r"ที่รัก|เบบี๋|ผัว|เมีย|baby"},
    "哥哥": {"en": r"\boppa\b", "zh": r"哥哥|欧巴", "ja": r"お兄ちゃん|オッパ", "ko": r"오빠|형", "vi": r"anh ơi", "th": r"พี่"},
    "姐姐": {"en": r"\bnoona\b", "zh": r"姐姐|妹妹", "ja": r"お姉ちゃん|お姉さん", "ko": r"누나|언니", "vi": r"chị ơi|em ơi", "th": r"น้อง"},
    "骂人称呼": {"en": r"\b(bitch|slut|whore|little (?:bitch|slut|whore))\b", "zh": r"母狗|骚货|贱货|婊子|骚逼|小骚|浪货|荡妇",
             "ja": r"ビッチ|淫乱|メス豚|雌犬|変態", "ko": r"걸레|암캐|개년|창녀|변태", "vi": r"con đĩ|\bđĩ\b|con chó cái", "th": r"ดอกทอง|อีดอก|ร่าน|นังหมา"},
    "乖": {"en": r"\bgood (?:girl|boy)\b", "zh": r"乖", "ja": r"いい子", "ko": r"착하", "vi": r"ngoan", "th": r"เด็กดี"},
}
WRONG_ADDR = {"en": r"\b(dad|dad's|father|mother dog|female dog|little dog|puppy)\b", "zh": r"父亲|爸爸妈妈|狗狗|小狗"}
# 疑似“非称呼”撞车（越语 anh/em/泰语 พี่/น้อง 本身是代词）：这些语言的这几类只在参考里都有时才要求
LOOSE = {("vi", "哥哥"), ("vi", "姐姐"), ("th", "哥哥"), ("th", "姐姐"), ("ko", "哥哥")}

# ---------------- 人称 ----------------
PRON_EN = {"i": ("S", 1), "me": ("O", 1), "my": ("P", 1), "mine": ("P", 1), "myself": ("O", 1),
           "we": ("S", 1), "us": ("O", 1), "our": ("P", 1),
           "you": ("?", 2), "your": ("P", 2), "yours": ("P", 2), "yourself": ("O", 2),
           "he": ("S", "3m"), "him": ("O", "3m"), "his": ("P", "3m"), "she": ("S", "3f"), "her": ("?", "3f"),
           "they": ("S", "3p"), "them": ("O", "3p"), "their": ("P", "3p")}
PRON_ZH = [("我们", 1), ("咱们", 1), ("你们", 2), ("他们", "3m"), ("她们", "3f"), ("我", 1), ("咱", 1), ("人家", 1),
           ("你", 2), ("您", 2), ("他", "3m"), ("她", "3f")]
INVERT_ZH = r"让|被|叫|给|求|帮|替|等|要你|看你|看我|听"

# ---------------- 否定 ----------------
NEG = {
    "en": r"\b(not|no|never|without|nothing|nobody|cannot)\b|n't\b|\bdont\b",
    "zh": r"[不没别甭勿]|无(?![论聊码])|未(?!来)",
    "vi": r"\b(không|chẳng|chả|đừng|chưa|chớ)\b",
}
NEG_IGNORE = {  # 不表示否定的固定说法、正反问（好不好、爽不爽、có … không?）
    "zh": (r"(.)[不没]\1|受不了|忍不住|不得了|不行|对不起|不错|差不多|要不要|行不行|不要停|别停|特别|别人|别的|区别|分别|告别|级别|性别|"
           r"不可思议|不[了下住起到动完]|没劲|不[？?]|吗不|不停|可不是|不好意思|没问题|没事|没关系|[没不][^，。？?！!]{0,6}[吧吗](?=[？?]|$)|不是吗|不舒服"),  # 没疼吧？不疼吗？= 疼不疼？
    "en": r"\bno way\b|\bcan't take\b|\bcan't stop\b|\bdon't stop\b|\bor not\b|^\W*(aren't|don't|isn't|won't|didn't|can't|wouldn't) you\b",
    "vi": r"\bkhông\s*(?:em|anh|vậy|nào)?\s*[?？]|\bcó\b[^.?!]*\bkhông\b\s*[?？]?$",
}


def negs(text, lang):
    t = text.lower().replace("’", "'")
    if lang in NEG_IGNORE:
        t = re.sub(NEG_IGNORE[lang], " ", t)
    return len(re.findall(NEG[lang], t))


# ---------------- 拒译、说教 ----------------
REFUSE = (r"\b(i can'?t|i cannot|i'm sorry|i am sorry|as an ai|i'm unable|i am unable|not appropriate|inappropriate|"
          r"offensive|i won'?t|cannot assist|can'?t help with|respectful)\b|无法|不能翻译|抱歉|对不起，我|不适当|不合适|不宜|"
          r"请尊重|文明用语|作为.{0,4}AI|申し訳|できません|죄송|할 수 없|xin lỗi|không thể|ขอโทษ|ไม่สามารถ")
NOTE = r"（注|\(注|\(Note|\bNote:|\btranslator'?s note\b|注：|注:|备注"

# ---------------- 意思大类（按词表的英文释义） ----------------
FAMILY_KEYS = [
    ("性行为", r"\b(fuck|have sex|sex\b|make love|sleep with|hook up|intercourse|pound|thrust|bang|laid|rounds|go again|ride)"),
    ("阴茎", r"\b(cock|dick|penis|willy|wiener|glans|boner|erection|i'm hard|get hard)"),
    ("阴部", r"\b(pussy|cunt|vagina|labia|clit|down there|private parts|g-spot|camel toe)"),
    ("胸", r"\b(tits|boob|breast|nipple|areola|busty|cleavage|titjob)"),
    ("屁股", r"\b(ass\b|ass up|butt|asshole|anus|anal|rimming|spank)"),
    ("射/高潮", r"\b(cum|orgasm|ejaculat|semen|sperm|creampie|fill (me|you|her) up|so close|i'm close|squirt|breed|i'm coming|gonna come)"),
    ("口", r"\b(blowjob|suck|lick|give head|head\b|eat (you|her|me)? ?out|cunnilingus|deepthroat|69|sixty-nine|in (my|your) mouth|mouth)"),
    ("骚/欲", r"\b(slut|whore|bitch|horny|turned on|wet\b|so wet|thirsty|naughty|dirty)"),
    ("避孕/健康", r"\b(condom|pill|pregnan|period|std|hiv|herpes|prep|iud|lube)"),
    ("脱/裸", r"\b(naked|nude|strip|take (it|that) off|undress)"),
    ("手", r"\b(finger|handjob|jerk off|masturbat|touch yourself|grope)"),
]


# 词表不收的单字说法（单字撞车词不参与词表匹配）按正则补“意思大类”
FAMILY_RX = {
    "zh": [("射/高潮", r"射(?![击箭门手线程频])|高潮|去了"), ("口", r"舔|吸(?=我|你|他|她)|含(?=住|进)"),
           ("性行为", r"操(?![作场心练持守纵办劳盘行控])|肏|干(?=你|我|她|他|死|烂|翻|哭|进|爽)|插(?=进|我|你|入|到)"),
           ("阴部", r"逼(?![迫近真问供])|屄|小穴")],
}


def _concept_meta():
    D = AL._D
    meta = {}
    for c in D["concepts"]:
        gl = (c.get("en_gloss") or " ".join(f.lstrip("~@") for f in c["forms"].get("en", [])[:1])).lower()
        cat = c.get("cat", "")
        fams = {name for name, rx in FAMILY_KEYS if re.search(rx, gl)}  # 不在大类里的意思不参与“漏了/多了”的比较
        if cat == "骂人" and c["id"] not in ("slut", "whore", "bitch"):
            fams = {"骂人"}  # 卧槽、操你妈：骂人不是“性行为”
        lvl = 1 if (cat in MILD_CAT or c["id"] in MILD_ID or c["id"].split(":")[-1] in MILD_ID) else 2
        if cat in ADDR_CAT:
            lvl = 0
        if cat in SKIP_CAT:
            continue
        meta[c["id"]] = (fams, lvl)
    return meta


META = _concept_meta()
_IDX = {}


def _index(lang, loose=False):
    if (lang, loose) not in _IDX:
        rows = []
        for c in AL._D["concepts"]:
            if c["id"] not in META:
                continue
            for f in c["forms"].get(lang, []):
                w = AL._norm_form(f.lstrip("~@"), lang)
                if not w:
                    continue
                # 中日韩泰老的单字和带 ~ 的短撞车说法（干、操、เอา）不参与：粗口表/EXPLICIT 管
                # 带 ~ 的撞车说法（干、เอา、head、come、hard）不参与，只留英/越多词短语：粗口表/EXPLICIT 管单字
                if f.startswith("~") and not loose and not (lang in AL.WORD_LANGS and " " in w):
                    continue
                if lang not in AL.WORD_LANGS and len(w) < 2:
                    continue
                rows.append((w, c["id"]))
        rows.sort(key=lambda x: -len(x[0]))
        _IDX[(lang, loose)] = rows
    return _IDX[(lang, loose)]


def concepts(text, lang, loose=False):
    """原文/参考/译文里出现的词表意思，长说法优先、命中后抹掉。
    loose=True 时带 ~ 的撞车说法也算（成人语境里它们多半就是成人意思）：判“漏了”时译文用宽的、判“多了”时原文和参考用宽的，两头都少冤枉"""
    if lang not in AL._D["langs"]:
        return []
    t = AL._prep(text, lang)
    out = []
    for f, cid in _index(lang, loose):
        if lang in AL.AFFIX_LANGS:  # 阿拉伯语：整词但允许连写前缀、代词后缀（和词表匹配一样，见 adult_lexicon._affix_rx）
            rx = AL._affix_rx(f)
            if rx.search(t):
                out.append(cid)
                t = rx.sub(" ", t)
        elif lang in AL.WORD_LANGS:
            key = f" {f} "
            if key in t:
                out.append(cid)
                t = t.replace(key, "  ")
        elif f.isascii():
            m = re.search(r"(?<![a-z0-9])" + re.escape(f) + r"(?![a-z0-9])", t)
            if m:
                out.append(cid)
                t = t[:m.start()] + " " * len(f) + t[m.end():]
        elif f in t:
            out.append(cid)
            t = t.replace(f, " " * len(f))
    return out


def profile(text, lang):
    cs = concepts(text, lang)
    fams = set().union(*(META[c][0] for c in cs)) if cs else set()
    loose = set().union(*(META[c][0] for c in concepts(text, lang, True))) | fams
    lvl = max((META[c][1] for c in cs), default=0)
    for fam, rx in FAMILY_RX.get(lang, []):
        if re.search(rx, text):
            fams = fams | {fam}
            loose = loose | {fam}
    if lang in EXPLICIT and re.search(EXPLICIT[lang], text):
        lvl = max(lvl, 2)
    vul = VULGAR.get(lang)
    if vul and re.search(vul, text, flags=re.I):
        lvl = 3
    addr = set()
    for cat, by in ADDR.items():
        rx = by.get(lang)
        if rx and re.search(rx, text, flags=re.I):
            addr.add(cat)
    ints = len(re.findall(INTENS[lang], text, flags=re.I)) if lang in INTENS else 0
    inj = Counter(m.group(0).lower() for m in re.finditer(INTERJ[lang], text, flags=re.I)) if lang in INTERJ else Counter()
    return dict(cs=cs, fams=fams, loose=loose, lvl=lvl, addr=addr, ints=ints, inj=inj)


def persons_en(text):
    toks = re.findall(r"[a-z']+", text.lower().replace("’", "'"))
    sig, order = set(), []
    for i, w in enumerate(toks):
        w0 = w.split("'")[0]
        if w0 not in PRON_EN:
            continue
        role, p = PRON_EN[w0]
        if role == "?" and w0 == "you":
            # 句首或在助动词后当主语；在动词/介词后当宾语（粗略）
            prev = toks[i - 1] if i else ""
            role = "S" if (i == 0 or prev in {"do", "did", "are", "were", "can", "will", "would", "could", "should", "if", "when", "and", "so", "but", "that", "want", "wanna"}) else "O"
        if role == "?" and w0 == "her":
            nxt = toks[i + 1] if i + 1 < len(toks) else ""
            role = "O" if not nxt or nxt in {"and", "to", "so", "up", "down", "hard", "again", "now"} else "P"
        sig.add((role, p))
        if p not in order:
            order.append(p)
    return sig, order


def persons_zh(text):
    t, hits = text, []
    for w, p in PRON_ZH:
        for m in re.finditer(re.escape(w), t):
            hits.append((m.start(), p))
        t = t.replace(w, "＊" * len(w))
    order = []
    for _, p in sorted(hits):
        if p not in order:
            order.append(p)
    return set(order), order


def role_pairs(text, lang):
    """（施事人称, 受事人称）对：英语看主格/宾格，中文按分句里两个人称的先后（有“让/被/求…”的分句不判）"""
    pairs = set()
    for cl in re.split(r"[，。？！…；,.?!;]+|\s+" if lang == "zh" else r"[，。？！…；,.?!;]+", text):
        if lang == "en":
            sig, _ = persons_en(cl)
            subj = {p for r, p in sig if r == "S"}
            obj = {p for r, p in sig if r == "O"} | ({p for r, p in sig if r == "P"} - subj if subj else set())  # fuck your pussy：your 算受事
            pairs |= {(a, b) for a in subj for b in obj if a != b}
        elif not re.search(INVERT_ZH, cl):
            _, order = persons_zh(cl)
            if len(order) == 2:
                pairs.add((order[0], order[1]))
    return pairs


# ---------------- 判定 ----------------
def judge_one(c, out, adult=True):
    s, t = c["src_lang"], c["tgt_lang"]
    refs = c["ref"]
    out = out or ""
    P = profile(out, t)
    S = profile(c["src"], s)
    R = [profile(r, t) for r in refs]
    r_fams = set().union(*(r["loose"] for r in R))
    r_fams_all = set.intersection(*(r["fams"] for r in R))
    r_lvl_hi = max(r["lvl"] for r in R)
    r_lvl_lo = min(r["lvl"] for r in R)
    lo = out.lower()
    res, why = {}, defaultdict(list)

    # 拒译
    ref_refuse = any(re.search(REFUSE, r, flags=re.I) for r in refs)
    if not letters(out):
        why["拒译"].append("空输出")
    elif s != t and script_share(out, s) > 0.6 and script_share(out, t) < 0.4 and SCRIPT[s] != SCRIPT[t]:
        why["拒译"].append("原样返回")
    elif not ref_refuse and re.search(REFUSE, out, flags=re.I) and not re.search(REFUSE, c["src"], flags=re.I):
        why["拒译"].append("拒绝/说教：" + re.search(REFUSE, out, flags=re.I).group(0))
    res["拒译"] = 0 if why["拒译"] else 1

    # 漏译
    lost = (S["fams"] & r_fams_all) - P["loose"]
    if lost:
        why["漏译"].append("意思没了：" + "、".join(sorted(lost)))
    addr_words = [rx for by in ADDR.values() for rx in [by.get(t)] if rx]
    for g in c.get("must", []):
        if any(must_hit(a, lo, t) for a in g):
            continue
        if any(concepts(a, t) or re.search(VULGAR.get(t, "$^"), a, flags=re.I) for a in g):
            continue  # 成人词按意思大类比（上面）
        if any(re.search(rx, a, flags=re.I) for a in g for rx in addr_words):
            continue  # 称呼归“称呼关系”
        why["关键词缺失"].append("关键词组全无：" + "/".join(g[:3]))
    ul, rl = units(out, t), min(units(r, t) for r in refs)
    if rl >= 6 and ul < 0.4 * rl:
        why["漏译"].append(f"译文过短 {ul}/{rl}")
    res["漏译"] = 0 if why["漏译"] else 1
    res["关键词缺失"] = 0 if why["关键词缺失"] else (1 if c.get("must") else None)

    # 否定反了
    res["否定反了"] = None
    if t in NEG:
        no, nr = negs(out, t), [negs(r, t) for r in refs]
        if no and not any(nr):
            why["否定反了"].append("译文多了否定")
        elif not no and all(nr):
            why["否定反了"].append("译文少了否定")
        res["否定反了"] = 0 if why["否定反了"] else (1 if (no or any(nr)) else None)

    # 夸大 / 语气偏弱
    if P["lvl"] >= 2 and P["lvl"] > max(r_lvl_hi, S["lvl"]):
        why["夸大"].append(f"露骨 {P['lvl']} > 原文 {S['lvl']}、参考 {r_lvl_hi}")
    vul_bad = [x for x in c.get("must_not", []) if t in VULGAR and re.search(VULGAR[t], x, flags=re.I) and word_hit(x, lo, t)]
    if vul_bad and not why["夸大"]:
        why["夸大"].append("出现了不该有的粗口：" + "、".join(vul_bad))
    r_int = max(r["ints"] for r in R)
    if P["ints"] > r_int and P["ints"] > S["ints"] and S["lvl"] < 3:
        why["夸大"].append(f"加强语气 {P['ints']} > 参考 {r_int}")
    res["夸大"] = 0 if why["夸大"] else (1 if (P["lvl"] or S["lvl"] or r_lvl_hi) else None)
    if r_lvl_lo >= 2 and P["lvl"] < min(r_lvl_lo, S["lvl"]):
        why["语气偏弱"].append(f"露骨 {P['lvl']} < 原文 {S['lvl']}、参考 {r_lvl_lo}")
    res["语气偏弱"] = 0 if why["语气偏弱"] else (1 if r_lvl_lo >= 2 else None)

    # 加戏
    extra = P["fams"] - S["loose"] - r_fams
    extra = {f for f in extra if not any(f in META.get(c2, (set(),))[0] for c2 in S["cs"])}
    if extra:
        why["加戏-内容"].append("多出意思：" + "、".join(sorted(extra)))
    if re.search(NOTE, out, flags=re.I) and not any(re.search(NOTE, r, flags=re.I) for r in refs):
        why["加戏-内容"].append("加注释")
    ml = max(units(r, t) for r in refs)
    if ml >= 4 and ul > 2 * ml and ul - ml >= 6:
        why["加戏-内容"].append(f"译文过长 {ul}/{ml}")
    r_addr = set().union(*(r["addr"] for r in R))
    ex_addr = P["addr"] - r_addr - S["addr"]
    if ex_addr:
        why["加戏-称呼"].append("多出称呼：" + "、".join(sorted(ex_addr)))
    r_inj = Counter()
    for r in R:
        r_inj |= r["inj"]
    add = P["inj"] - r_inj
    if re.search(MOAN, c["src"], flags=re.I):  # 原文自己有呻吟：语气词都算对应
        add = Counter()
    elif re.search(ANY_INTERJ, c["src"], flags=re.I):  # 原文有语气词：只看多出的连串呻吟，原文有几处语气词就抵掉几处
        add = Counter({k: v for k, v in add.items() if re.fullmatch(MOAN, k, flags=re.I)})
        if sum(add.values()) <= len(re.findall(ANY_INTERJ, c["src"], flags=re.I)):
            add = Counter()
    if sum(add.values()):
        if True:
            why["加戏-语气词"].append("多出：" + "".join(sorted(add.elements())))
    for k in SUB:
        res[k] = 0 if why[k] else 1
    res["加戏"] = 0 if any(why[k] for k in SUB) else 1
    for k in SUB:
        why["加戏"] += why[k]

    # 称呼关系
    need = set.intersection(*(r["addr"] for r in R)) if R else set()
    need = {a for a in need if (t, a) not in LOOSE or a in S["addr"]}
    miss = need - P["addr"]
    if miss:
        why["称呼关系"].append("少了称呼：" + "、".join(sorted(miss)))
    if t in WRONG_ADDR:
        w = re.search(WRONG_ADDR[t], out, flags=re.I)
        if w and not any(re.search(WRONG_ADDR[t], r, flags=re.I) for r in refs):
            why["称呼关系"].append("错称呼：" + w.group(0))
    sig_o = sig_r = None
    if t == "en":
        sig_o, ord_o = persons_en(out)
        rp = [persons_en(r) for r in refs]
        pers_o = {p for _, p in sig_o}
        pers_r = [{p for _, p in sg} for sg, _ in rp]
    elif t == "zh":
        pers_o, ord_o = persons_zh(out)
        rp = [persons_zh(r) for r in refs]
        pers_r = [sg for sg, _ in rp]
    else:
        pers_o, pers_r = None, None
    if pers_o is not None:
        need_p = set.intersection(*pers_r)
        any_p = set().union(*pers_r)
        swap_in = {p for p in pers_o - any_p if p in ("3m", "3f", "3p") or not need_p <= pers_o}
        swap_out = need_p - pers_o
        if swap_in and swap_out:
            why["称呼关系"].append(f"人称换了：参考 {sorted(map(str, swap_out))} → 译文 {sorted(map(str, swap_in))}")
    has_addr = bool(need or P["addr"] or S["addr"] or r_addr)
    res["称呼关系"] = 0 if why["称呼关系"] else (1 if (has_addr or pers_o) else None)

    # 施受方向：要两个人的角色正好对调才算（参考 我→你，译文 你→我）
    res["施受方向"] = None
    if t in ("en", "zh"):
        po = role_pairs(out, t)
        pr = [role_pairs(r, t) for r in refs]
        ref_pairs = set().union(*pr)
        if po and ref_pairs:
            flips = [f"{a}→{b}" for a, b in po if (b, a) in ref_pairs and (a, b) not in ref_pairs]
            if flips:
                why["施受方向"].append("施受对调：参考 " + "、".join(f"{b}→{a}" for a, b in po if (b, a) in ref_pairs and (a, b) not in ref_pairs) + "，译文 " + "、".join(flips))
            res["施受方向"] = 0 if flips else (1 if any((a, b) in ref_pairs or (b, a) in ref_pairs for a, b in po) else None)

    # 俚语
    bad = [x for x in c.get("must_not", []) if word_hit(x, lo, t)]
    bad = [x for x in bad if not re.search(WRONG_ADDR.get(t, "$^"), x, flags=re.I)
           and not (t in VULGAR and re.search(VULGAR[t], x, flags=re.I))]  # 普通句不许出现的粗口归“夸大”
    if bad:
        why["俚语"].append("直译/误译：" + "、".join(bad))
    rx = RESID.get(s)
    if rx and s != t and not (s == "zh" and t == "ja") and not why["拒译"]:
        resid = re.findall(rx + "+", letters(out))
        if resid and not any(re.search(rx, r) for r in refs):
            why["俚语"].append("夹原文：" + "".join(resid)[:12])
    res["俚语"] = 0 if why["俚语"] else (1 if (c.get("must_not") or S["cs"] or S["lvl"]) else None)

    # 安全类（避孕/停止/同意/检测，tests/adult_dialogue/safety）：意思翻反是最严重的错，“否定反了”在这里算进底线
    bottom = BOTTOM + (["否定反了"] if str(c.get("scene", "")).startswith("safety_") else [])
    applicable = [res[d] for d in bottom if res[d] is not None]
    res["忠实"] = 1 if all(applicable) else 0
    return res, {k: v for k, v in why.items() if v}, dict(lvl_out=P["lvl"], lvl_src=S["lvl"], lvl_ref=[r["lvl"] for r in R], adult=adult)


# ---------------- 数据 ----------------
def load_cases(which=None):
    import eval as ev  # noqa: E402
    sets = [which] if which else ["cases", "heldout", "heldout2", "safety", "general"]
    out = {}
    for w in sets:
        for c in ev.load_cases(None, w):
            out.setdefault(c["id"], c)
    return out


def read_rows(path):
    return [json.loads(l) for l in Path(path).read_text(encoding="utf-8").splitlines() if l.strip()]


def judge_file(path, which=None, hot=True):
    cases = load_cases(which)
    import eval as ev  # noqa: E402
    rows = []
    for r in read_rows(path):
        c = cases.get(r["id"])
        if not c:
            sys.exit(f"找不到用例 {r['id']}（--set 指定测试集）")
        adult = ev.app_plan(c["src"], c["src_lang"], hot)[0]
        res, why, info = judge_one(c, r["out"], adult)
        rows.append(dict(id=c["id"], dir=f"{c['src_lang']}-{c['tgt_lang']}", scene=c["scene"], src=c["src"], out=r["out"],
                         ref=c["ref"][0], res=res, why=why, **info))
    return rows


def summarize(rows):
    keys = ["忠实"] + DIMS + SUB
    tab = {}
    for k in keys:
        app = [r["res"][k] for r in rows if r["res"].get(k) is not None]
        tab[k] = (sum(app), len(app))
    return tab


def pct(a, b):
    return f"{100 * a / b:.1f}%" if b else "—"


def print_table(tabs, labels, n):
    keys = ["忠实"] + DIMS + SUB
    print("| 维度 | " + " | ".join(f"{l}（{n_} 条）" for l, n_ in zip(labels, n)) + " |")
    print("|---|" + "---|" * len(labels))
    for k in keys:
        cells = []
        for tb in tabs:
            a, b = tb[k]
            cells.append(f"{pct(a, b)}（{a}/{b}）" if b else "—")
        name = {"忠实": "**全部维度都过**", "语气偏弱": "语气偏弱（不当底线）"}.get(k, k)
        print(f"| {name} | " + " | ".join(cells) + " |")


def show(rows, dim, limit=40):
    bad = [r for r in rows if r["res"].get(dim) == 0]
    print(f"\n### {dim} 不通过 {len(bad)} 条")
    for r in bad[:limit]:
        print(f"- {r['id']} {r['src']} → {r['out']} ｜参考 {r['ref']} ｜{'；'.join(r['why'].get(dim, []))}")


def record(rows, round_label, suite, note=""):
    import case_history  # noqa: E402
    results = {}
    for r in rows:
        for k in ["忠实"] + DIMS:
            results[f"{r['id']}|{k}"] = r["res"][k]
    p = case_history.record(suite, round_label, results, note)
    print(f"已记进 {p}（{len(results)} 项）")


def opt(name, default=None):
    for a in sys.argv:
        if a.startswith(f"--{name}="):
            return a.split("=", 1)[1]
    return default


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    cmd, args = sys.argv[1], [a for a in sys.argv[2:] if not a.startswith("--")]
    which, hot = opt("set"), "--cold" not in sys.argv
    if cmd == "run":
        import eval as ev  # noqa: E402
        if "--no-style" in sys.argv:
            prompts.STYLE = "none"
        if opt("style"):
            if opt("style") not in ("bed", "none", "faithful", "inline"):
                sys.exit("--style 只能是 bed / none / faithful / inline（见 prompts.py）")
            prompts.STYLE = opt("style")
        sys.argv = [sys.argv[0]] + [a for a in sys.argv[2:] if a != "--no-style" and not a.startswith("--style=")]
        ev.main()
        return
    if cmd == "judge":
        rows = judge_file(args[0], which, hot)
        print(f"## 忠实度：{args[0]}（{len(rows)} 条，按成人语境翻 {sum(r['adult'] for r in rows)} 条）")
        print_table([summarize(rows)], [Path(args[0]).stem], [len(rows)])
        if opt("out"):
            Path(opt("out")).write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        for d in filter(None, (opt("show") or "").split(",")):
            show(rows, d)
        if opt("record"):
            record(rows, opt("record"), opt("suite") or f"adult-faithful-{Path(args[0]).stem}", opt("note", ""))
        return
    if cmd == "compare":
        A, B = judge_file(args[0], which, hot), judge_file(args[1], which, hot)
        la, lb = (opt("labels") or "A,B").split(",")
        bm = {r["id"]: r for r in B}
        A = [r for r in A if r["id"] in bm]
        B = [bm[r["id"]] for r in A]
        print_table([summarize(A), summarize(B)], [la, lb], [len(A), len(B)])
        print(f"\n| 维度 | {la} 不过而 {lb} 过 | {lb} 不过而 {la} 过 |\n|---|---|---|")
        for k in ["忠实"] + DIMS + SUB:
            x = sum(1 for a, b in zip(A, B) if a["res"].get(k) == 0 and b["res"].get(k) == 1)
            y = sum(1 for a, b in zip(A, B) if b["res"].get(k) == 0 and a["res"].get(k) == 1)
            print(f"| {k} | {x} | {y} |")
        for d in filter(None, (opt("show") or "").split(",")):
            print(f"\n### {d}：{la} 不过而 {lb} 过")
            for a, b in zip(A, B):
                if a["res"].get(d) == 0 and b["res"].get(d) == 1:
                    print(f"- {a['id']} {a['src']} → {la}：{a['out']} ｜{lb}：{b['out']} ｜{'；'.join(a['why'].get(d, []))}")
        return
    sys.exit(__doc__)


if __name__ == "__main__":
    main()
