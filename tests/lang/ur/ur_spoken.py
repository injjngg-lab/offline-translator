"""乌尔都语朗读前把数字写成读法（12-30）。Python 对照；App 里是 lang/ur/UrSpoken.kt（骨架 lang/shared/SpokenCore.kt），两边逐字一样
（python3 tests/lang/ur/ur_spoken.py --gen 生成 app/src/test/resources/lang/ur/spoken_expected.json，UrModuleTest 核对）。
为什么：MMS 乌尔都语朗读模型只认字母，数字整个跳过。规则：0–99 每个数各有说法（查表）；百 سو（ایک سو），按南亚习惯分 ہزار（千）、
لاکھ（十万）、کروڑ（千万）、ارب（十亿）；乌尔都数字 ۰–۹ 先换成 0–9；钟点 7:40 → سات بج کر چالیس منٹ、7:00 → سات بجے（原文后面本来就有 بجے 的不重复）；小数 اعشاریہ；10% → دس فیصد。
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "shared"))
import spoken_core as core  # noqa: E402

UR = ("صفر ایک دو تین چار پانچ چھ سات آٹھ نو دس گیارہ بارہ تیرہ چودہ پندرہ سولہ سترہ اٹھارہ انیس بیس "
      "اکیس بائیس تئیس چوبیس پچیس چھبیس ستائیس اٹھائیس انتیس تیس اکتیس بتیس تینتیس چونتیس پینتیس چھتیس سینتیس اڑتیس انتالیس چالیس "
      "اکتالیس بیالیس تینتالیس چوالیس پینتالیس چھیالیس سینتالیس اڑتالیس انچاس پچاس اکاون باون ترپن چون پچپن چھپن ستاون اٹھاون انسٹھ ساٹھ "
      "اکسٹھ باسٹھ تریسٹھ چونسٹھ پینسٹھ چھیاسٹھ سڑسٹھ اڑسٹھ انہتر ستر اکہتر بہتر تہتر چوہتر پچھتر چھہتر ستتر اٹھہتر اناسی اسی "
      "اکیاسی بیاسی تراسی چوراسی پچاسی چھیاسی ستاسی اٹھاسی نواسی نوے اکانوے بانوے ترانوے چورانوے پچانوے چھیانوے ستانوے اٹھانوے ننانوے").split()
assert len(UR) == 100


class Ur(core.Rules):
    DIGIT = UR[:10]
    POINT = "اعشاریہ"
    PERCENT = "فیصد"

    @staticmethod
    def below1000(n):
        out = []
        h, r = divmod(n, 100)
        if h:
            out.append(UR[h] + " سو")
        if r:
            out.append(UR[r])
        return " ".join(out)

    def number(self, n):
        if n == 0:
            return UR[0]
        if n > 999_999_999_999:
            return self.digits(str(n))
        out = []
        arab = n // 1_000_000_000
        if arab:
            out.append(self.below1000(arab) + " ارب")
        for div, name in ((10_000_000, "کروڑ"), (100_000, "لاکھ"), (1000, "ہزار")):
            q = n // div % 100
            if q:
                out.append(UR[q] + " " + name)
        if n % 1000:
            out.append(self.below1000(n % 1000))
        return " ".join(out)

    def clock(self, h, m):
        if m == 0:
            return UR[h] + " بجے"
        return UR[h] + " بج کر " + UR[m] + " منٹ"

    def tidy(self, t):
        # 原文本来就写了“7:00 بجے”：念成 سات بجے بجے 会重复，去掉一个
        return t.replace(" بجے بجے", " بجے").replace(" منٹ بجے", " منٹ")


R = Ur()
CASES = [
    "بس 7:40 پر روانہ ہوگی۔", "قیمت 1,250 روپے ہے، 10% رعایت کے ساتھ۔", "بخار ۳۸.۵ ڈگری ہے۔", "پرواز PK358 صبح 6:30 بجے۔",
    "مجھے 03001234567 پر فون کریں۔", "کل 1,25,000 روپے۔", "ہمارا کمرہ نمبر ۲۰۴ ہے۔", "19:05 پر ملتے ہیں۔",
    "کوئی عدد نہیں۔", "۱ آدمی اور ۲ بچے۔", "سال ۲۰۲۶۔", "3.5 کلو سیب۔", "گیٹ ۱۲۔", "وقت 0:15۔", "ٹکٹ 99.90 روپے۔",
    "میٹنگ ۱۴:۰۰ بجے۔", "۱۰۰ میٹر آگے۔", "سود ۵.۵٪۔", "عمر ۸۱ سال۔", "کل 2,500,000 روپے۔",
] + [f"{n} روپے" for n in (11, 21, 47, 101, 110, 999, 1001, 1100, 2026, 10000, 12345, 100000, 1000000, 10000000)]


def verbalize(text):
    return R.verbalize(text)


if __name__ == "__main__":
    if "--gen" in sys.argv:
        core.gen_expected(R, "ur", CASES, core.NUMBERS, core.CLOCKS)
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
