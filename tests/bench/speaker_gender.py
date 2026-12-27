"""说话人性别（优化清单 C1 / 调研 J3）：中文译成泰语、越南语后，按设置里的“我的性别”“对方性别”改称呼。

和 App 的 mt/SpeakerGender.kt 逐条一致（镜像 spkgender，期望文件 app/src/test/resources/speaker_gender_expected.json，
由 tests/bench/gen_speaker_gender_expected.py 生成，SpeakerGenderTest 核对）。

为什么译完再改：12-20 测过把性别写进提示词，混元 1.8B 不理（D-011L J3）；快速档的小模型（VoxNexus）没有提示词。
现状（自然对话集 341 句中→泰，test-records/natural-context）：小模型 2/3 的句子自己加句末礼貌词，ครับ（男）58 句、ค่ะ/คะ（女）217 句，
同一句里男女混着用（“ใช่ค่ะ ผมนัดไว้…”）；中→越 anh/em/chị 也是随手挑的。

规则（性别没填 = 不改，和以前一样）：
  泰语（说话的是我，用我的性别）：
    男：ค่ะ / คะ（句末）/ นะคะ → ครับ / นะครับ；ดิฉัน → ผม；原文有“我”时 ฉัน → ผม。
    女：ครับผม / ครับ → 问句 คะ、其余 ค่ะ（นะครับ → นะคะ）；原文有“我”、没说头发时 ผม（作“我”）→ ฉัน（ผม 也是“头发”，前后是头发的说法不改）。
  越南语（anh 男、chị 女：都是“年长一方”的称呼；em 不分男女不改）：
    原文只有“我”没有“你”：称呼指我 → 按我的性别 anh ↔ chị；
    原文只有“你”没有“我”：称呼指对方 → 按对方性别 anh ↔ chị；两个都有或都没有不改（分不清指谁）。
  老挝语、日语不改：老挝语自称和礼貌词不分男女；日语两个模型都用“私”（男女通用）。
"""
import re

MALE, FEMALE = "m", "f"

_TH_BOUND = r"(?=[\s.,!?…\"'”)]|$)"
_TH_Q = re.compile(r"(ไหม|มั้ย|หรือเปล่า|หรือยัง|หรือไม่|อะไร|ที่ไหน|ไหน|เมื่อไร|เมื่อไหร่|ยังไง|อย่างไร|ใคร|ทำไม|กี่|ล่ะ|บ้าง|เหรอ|หรอ(?!ก))")
_HAIR_BEFORE = ("ทรง", "สระ", "ตัด", "ย้อม", "หวี", "เส้น", "ไดร์", "ดัด", "ทำ", "สี", "ยาสระ", "ร้านทำ")
_HAIR_AFTER = ("ยาว", "สั้น", "ร่วง", "หงอก", "ดำ", "หยิก", "ตรง", "เปีย", "ม้า", "ทอง", "บลอนด์", "เส้น", "แห้ง", "มัน")
_ZH_HAIR = re.compile(r"头发|发型|理发|剪发|烫发|染发|洗头|刘海|辫子")


def _clause_start(s, i):
    j = max(s.rfind(c, 0, i) for c in " .,!?…\n")
    return j + 1


def _th_male(s, src):
    s = s.replace("นะคะ", "นะครับ").replace("ค่ะ", "ครับ")
    s = re.sub("คะ" + _TH_BOUND, "ครับ", s)
    s = s.replace("ดิฉัน", "ผม")
    if "我" in src:
        s = re.sub(r"ฉัน(?!ท)", "ผม", s)
    return s


def _th_female(s, src):
    s = s.replace("ครับผม", "ครับ").replace("นะครับ", "นะคะ")
    out, i = [], 0
    for m in re.finditer("ครับ", s):
        out.append(s[i:m.start()])
        clause = s[_clause_start(s, m.start()):m.start()]
        nxt = s[m.end():m.end() + 2].lstrip()
        q = nxt.startswith("?") or bool(_TH_Q.search(clause))
        out.append("คะ" if q else "ค่ะ")
        i = m.end()
    out.append(s[i:])
    s = "".join(out)
    if "我" in src and not _ZH_HAIR.search(src):
        res, i = [], 0
        for m in re.finditer("ผม", s):
            before, after = s[max(0, m.start() - 6):m.start()], s[m.end():m.end() + 6]
            hair = any(before.endswith(w) for w in _HAIR_BEFORE) or any(after.startswith(w) for w in _HAIR_AFTER)
            res.append(s[i:m.start()])
            res.append("ผม" if hair else "ฉัน")
            i = m.end()
        res.append(s[i:])
        s = "".join(res)
    return s


# 后面接 ấy/ta/kia/trai/gái/họ/em/cả 的是“他/她”“哥哥/姐姐”这类第三人称或亲属词，不是你我，不改
# 后面接大写开头的词是“王姐”“李哥”这类称呼加名字；前面是 các/những/mấy 是复数称呼（“姐妹们”），都不改
_VI_NOT_YOU_ME = r"(?![A-Za-zÀ-ỹ])(?!\s+(?:ấy|ta|kia|trai|gái|họ|em|cả|rể|dâu)(?![A-Za-zÀ-ỹ]))(?!\s+[A-ZĐ])"
_VI_PL = r"(?<![A-Za-zÀ-ỹ])(?<!các )(?<!Các )(?<!những )(?<!Những )(?<!mấy )(?<!Mấy )"
_VI_ANH = re.compile(_VI_PL + r"([Aa])nh" + _VI_NOT_YOU_ME)
_VI_CHI = re.compile(_VI_PL + r"([Cc])hị" + _VI_NOT_YOU_ME)
# 原文里有亲属称呼（王姐、李哥、阿姨、姐妹…）时 anh/chị 多半是在叫这个人，分不清，不改
_ZH_KIN = re.compile(r"姐|哥|叔|阿姨|妹|弟|嫂|舅|伯")
_ZH_I = re.compile(r"我|咱")
_ZH_YOU = re.compile(r"你|您")


def _vi_to(s, g):
    if g == MALE:
        return _VI_CHI.sub(lambda m: ("A" if m.group(1) == "C" else "a") + "nh", s)
    return _VI_ANH.sub(lambda m: ("C" if m.group(1) == "A" else "c") + "hị", s)


def apply(text, src, frm, to, me=None, other=None):
    """译文 text（原文 src，frm→to）按性别改称呼；me/other 为 "m"/"f"/None（没填）"""
    if frm != "zh" or not text:
        return text
    if to == "th" and me in (MALE, FEMALE):
        return _th_male(text, src) if me == MALE else _th_female(text, src)
    if to == "vi" and not _ZH_KIN.search(src):
        i, you = bool(_ZH_I.search(src)), bool(_ZH_YOU.search(src))
        g = me if (i and not you) else other if (you and not i) else None
        if g in (MALE, FEMALE):
            return _vi_to(text, g)
    return text
