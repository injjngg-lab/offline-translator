"""孟加拉语朗读前把数字写成读法（12-30）。Python 对照；App 里是 lang/bn/BnSpoken.kt（骨架 lang/shared/SpokenCore.kt），两边逐字一样
（python3 tests/lang/bn/bn_spoken.py --gen 生成 app/src/test/resources/lang/bn/spoken_expected.json，BnModuleTest 核对）。
为什么：MMS 孟加拉语朗读模型只认字母，数字整个跳过。规则：0–99 每个数各有说法（查表）；百 শত（একশত、দুইশত），
按南亚习惯分 হাজার（千）、লাখ（十万）、কোটি（千万）；孟加拉数字 ০–৯ 先换成 0–9；钟点 7:40 → সাতটা চল্লিশ মিনিট；小数 দশমিক；10% → দশ শতাংশ。
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "shared"))
import spoken_core as core  # noqa: E402

BN = ("শূন্য এক দুই তিন চার পাঁচ ছয় সাত আট নয় দশ এগারো বারো তেরো চৌদ্দ পনেরো ষোলো সতেরো আঠারো উনিশ বিশ "
      "একুশ বাইশ তেইশ চব্বিশ পঁচিশ ছাব্বিশ সাতাশ আটাশ ঊনত্রিশ ত্রিশ একত্রিশ বত্রিশ তেত্রিশ চৌত্রিশ পঁয়ত্রিশ ছত্রিশ সাঁইত্রিশ "
      "আটত্রিশ ঊনচল্লিশ চল্লিশ একচল্লিশ বিয়াল্লিশ তেতাল্লিশ চুয়াল্লিশ পঁয়তাল্লিশ ছেচল্লিশ সাতচল্লিশ আটচল্লিশ ঊনপঞ্চাশ পঞ্চাশ "
      "একান্ন বাহান্ন তিপ্পান্ন চুয়ান্ন পঞ্চান্ন ছাপ্পান্ন সাতান্ন আটান্ন ঊনষাট ষাট একষট্টি বাষট্টি তেষট্টি চৌষট্টি পঁয়ষট্টি ছেষট্টি "
      "সাতষট্টি আটষট্টি ঊনসত্তর সত্তর একাত্তর বাহাত্তর তিয়াত্তর চুয়াত্তর পঁচাত্তর ছিয়াত্তর সাতাত্তর আটাত্তর ঊনআশি আশি একাশি "
      "বিরাশি তিরাশি চুরাশি পঁচাশি ছিয়াশি সাতাশি আটাশি ঊননব্বই নব্বই একানব্বই বিরানব্বই তিরানব্বই চুরানব্বই পঁচানব্বই "
      "ছিয়ানব্বই সাতানব্বই আটানব্বই নিরানব্বই").split()
assert len(BN) == 100


class Bn(core.Rules):
    DIGIT = BN[:10]
    POINT = "দশমিক"
    PERCENT = "শতাংশ"

    @staticmethod
    def below1000(n):
        out = []
        h, r = divmod(n, 100)
        if h:
            out.append(BN[h] + "শত")
        if r:
            out.append(BN[r])
        return " ".join(out)

    def number(self, n):
        if n == 0:
            return BN[0]
        if n > 999_999_999_999:
            return self.digits(str(n))
        out = []
        crore = n // 10_000_000
        if crore:
            out.append(self.number(crore) + " কোটি")
        for div, name in ((100_000, "লাখ"), (1000, "হাজার")):
            q = n // div % 100
            if q:
                out.append(BN[q] + " " + name)
        if n % 1000:
            out.append(self.below1000(n % 1000))
        return " ".join(out)

    def clock(self, h, m):
        head = BN[h] + "টা"
        if m == 0:
            return head
        return head + " " + BN[m] + " মিনিট"


R = Bn()
CASES = [
    "বাস 7:40-এ ছাড়বে।", "দাম 1,250 টাকা, 10% ছাড় আছে।", "জ্বর ৩৮.৫ ডিগ্রি।", "ফ্লাইট BG358 সাড়ে 6:30-এ।",
    "আমাকে 01712345678 নম্বরে ফোন করুন।", "মোট 1,25,000 টাকা।", "আমাদের ঘর নম্বর ২০৪।", "19:05-এ দেখা হবে।",
    "কোনো সংখ্যা নেই।", "১ জন আর ২টি বাচ্চা।", "সাল ২০২৬।", "3.5 কেজি আপেল।", "গেট ১২।", "সময় 0:15।",
    "টিকিট 99.90 টাকা।", "মিটিং ১৪:০০-এ।", "১০০ মিটার সামনে।", "সুদ ৫.৫%।", "বয়স ৮১ বছর।", "মোট 2,500,000 টাকা।",
] + [f"{n} টাকা" for n in (11, 21, 47, 101, 110, 999, 1001, 1100, 2026, 10000, 12345, 100000, 1000000, 10000000, 123456789)]


def verbalize(text):
    return R.verbalize(text)


if __name__ == "__main__":
    if "--gen" in sys.argv:
        core.gen_expected(R, "bn", CASES, core.NUMBERS, core.CLOCKS)
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
