"""印地语朗读前把数字写成读法（D-001MC，12-30 模型调用核对）。Python 对照；App 里是 lang/hi/HiSpoken.kt，两边必须逐字一样
（python3 tests/lang/hi/hi_spoken.py --gen 生成期望值 app/src/test/resources/lang/hi/spoken_expected.json，App 单测 HiSpokenTest 逐句核对）。

起因：印地语交给 Supertonic 3 念，阿拉伯数字原样给它时 40 句带数字的句子只有 6 句数字念对、数字字符错 78%（念成听不懂的音）；
先写成印地语数词后 22/40 全对（其余多是回听模型把数词写成文字、打分只认数字，实际更好）。只影响念的声音，屏幕上的译文不变。
规则：0–99 每个数都是不规则词（查表）；百 सौ、千 हज़ार、十万 लाख、千万 करोड़（印度计数，1,00,000 和 100,000 两种分隔都认）；
钟点 10:30 → दस बजकर तीस मिनट（整点 → दस बजे，后面原有的 बजे 并掉）；₹/Rs 价格 → रुपये（小数 → पैसे）；小数 → दशमलव + 逐位；
% → प्रतिशत；0 开头或不带分隔 9 位以上、或几组数字共 10 位以上（电话）逐位念；紧跟拉丁字母的数字（航班号 AI101）逐位念；天城文数字先换成阿拉伯数字。
"""
import json
import re
import sys
from pathlib import Path

TABLE = ("शून्य एक दो तीन चार पाँच छह सात आठ नौ दस ग्यारह बारह तेरह चौदह पंद्रह सोलह सत्रह अठारह उन्नीस बीस "
         "इक्कीस बाईस तेईस चौबीस पच्चीस छब्बीस सत्ताईस अट्ठाईस उनतीस तीस इकतीस बत्तीस तैंतीस चौंतीस पैंतीस छत्तीस सैंतीस अड़तीस उनतालीस चालीस "
         "इकतालीस बयालीस तैंतालीस चवालीस पैंतालीस छियालीस सैंतालीस अड़तालीस उनचास पचास इक्यावन बावन तिरपन चौवन पचपन छप्पन सत्तावन अट्ठावन उनसठ साठ "
         "इकसठ बासठ तिरसठ चौंसठ पैंसठ छियासठ सड़सठ अड़सठ उनहत्तर सत्तर इकहत्तर बहत्तर तिहत्तर चौहत्तर पचहत्तर छिहत्तर सतहत्तर अठहत्तर उन्यासी अस्सी "
         "इक्यासी बयासी तिरासी चौरासी पचासी छियासी सत्तासी अट्ठासी नवासी नब्बे इक्यानवे बानवे तिरानवे चौरानवे पंचानवे छियानवे सत्तानवे अट्ठानवे निन्यानवे").split()
assert len(TABLE) == 100
MAX = 9_999_999_999   # 999 करोड़ 99 लाख …；再大逐位念


def _below1000(n):
    out = []
    h, r = divmod(n, 100)
    if h:
        out.append(TABLE[h] + " सौ")
    if r:
        out.append(TABLE[r])
    return " ".join(out)


def number(n):
    if n < 100:
        return TABLE[n]
    if n > MAX:
        return digits(str(n))
    parts = []
    cr = n // 10_000_000
    if cr:
        parts.append(_below1000(cr) + " करोड़")
    for div, name in ((100_000, "लाख"), (1000, "हज़ार")):
        q = n // div % 100
        if q:
            parts.append(TABLE[q] + " " + name)
    if n % 1000:
        parts.append(_below1000(n % 1000))
    return " ".join(parts)


def digits(s):
    return " ".join(TABLE[int(c)] for c in s if c in "0123456789")


_DEVA = str.maketrans("०१२३४५६७८९", "0123456789")
_HAS = re.compile(r"[0-9०-९]")
_CLOCK = re.compile(r"(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])( ?बजे)?")
_RUPEE = re.compile(r"(?:₹|\bRs\.?|\bINR)\s?([0-9]{1,3}(?:,[0-9]{2,3})+|[0-9]+)(?:\.([0-9]{1,2}))?(?![0-9])( ?(?:रुपये|रुपए|रुपया))?")
_PHONE = re.compile(r"(?<![0-9.,])[0-9]{2,5}(?:[- ][0-9]{2,8}){1,3}(?![0-9.,]?[0-9])")
_AFTER_LETTER = re.compile(r"(?<=[A-Za-z])([0-9]+)")
_NUM = re.compile(r"(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{2,3})+(?![0-9])|[0-9]+)(?:\.([0-9]+))?")
_PCT = re.compile(r"[ \t]*%")
_SPACES = re.compile(r" {2,}")


def _whole(s):
    if len(s) >= 9 or (len(s) > 1 and s[0] == "0"):
        return digits(s)
    return number(int(s))


def _amount(s):
    s = s.replace(",", "")
    return digits(s) if len(s) > 10 or int(s) > MAX else number(int(s))


def _phone(s):
    n = sum(c.isdigit() for c in s)
    return digits(s) if n >= 10 or (s[0] == "0" and n >= 9) else s


def verbalize(text):
    if not _HAS.search(text):
        return text
    text = text.translate(_DEVA)

    def clock_sub(m):
        h, mi = int(m.group(1)), int(m.group(2))
        return number(h) + " बजे" if mi == 0 else number(h) + " बजकर " + number(mi) + " मिनट"
    text = _CLOCK.sub(clock_sub, text)

    def rupee_sub(m):
        whole, p = m.group(1), m.group(2)
        c = int(p if len(p) == 2 else p + "0") if p else 0
        if int(whole.replace(",", "")) == 0 and c:
            return number(c) + " पैसे"
        return _amount(whole) + " रुपये" + (" " + number(c) + " पैसे" if c else "")
    text = _RUPEE.sub(rupee_sub, text)
    text = _PHONE.sub(lambda m: _phone(m.group(0)), text)
    text = _AFTER_LETTER.sub(lambda m: " " + digits(m.group(1)), text)

    def num_sub(m):
        whole, frac = m.group(1), m.group(2)
        w = _amount(whole) if "," in whole else _whole(whole)
        return w + (" दशमलव " + digits(frac) if frac else "")
    text = _NUM.sub(num_sub, text)
    text = _PCT.sub(" प्रतिशत", text)
    return _SPACES.sub(" ", text).strip()


CASES = [
    "मैं कल सुबह 7:30 बजे होटल पहुँचूँगा।", "ट्रेन 18:00 बजे प्लेटफ़ॉर्म 3 से जाएगी।", "इसकी कीमत ₹250 है, 10% छूट के साथ।",
    "बुखार 101.5 डिग्री है।", "मेरा नंबर 98765 43210 है।", "उड़ान AI101 सुबह 6:05 पर है।", "कुल ₹1,25,000 लगेंगे।",
    "यहाँ कोई संख्या नहीं है।", "कमरा नंबर 1203, मंज़िल 12।", "शहर की आबादी 1,50,00,000 है।", "Rs. 99.50 दीजिए।",
    "मुझे 2 टिकट चाहिए, 3 बजे वाली बस के लिए।", "उम्र 100 साल, 101, 110, 111, 999।", "1000, 1001, 2000, 10000, 21500, 99999।",
    "₹0.50 का सिक्का।", "०९:१५ बजे मिलते हैं, कमरा ४०४।", "फ़ोन 022-2345 6789 पर कीजिए।", "2026 में 3.5 करोड़ लोग।",
    "99999999999999 और 12345678901।", "₹500 रुपये दे दो।", "100,000 या 1,000,000।", "रात 11:45 पर, 0 डिग्री।",
]


def gen():
    root = Path(__file__).resolve().parents[3]
    out = root / "app/src/test/resources/lang/hi/spoken_expected.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    rows = [{"text": t, "spoken": verbalize(t)} for t in CASES] + [{"n": n, "spoken": number(n)} for n in
            list(range(0, 131)) + [199, 200, 201, 999, 1000, 1001, 1100, 1999, 2000, 2026, 10000, 11000, 15500, 99999, 100000,
                                   111111, 1000000, 1000001, 2500000, 10000000, 12345678, 999999999, 1000000000, 9999999999, 10000000000]]
    out.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{len(rows)} 条 → {out.relative_to(root)}")


if __name__ == "__main__":
    if "--gen" in sys.argv:
        gen()
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
