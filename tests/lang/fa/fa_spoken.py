"""波斯语朗读前把数字写成读法（12-30）。Python 对照；App 里是 lang/fa/FaSpoken.kt（骨架 lang/shared/SpokenCore.kt），两边逐字一样
（python3 tests/lang/fa/fa_spoken.py --gen 生成 app/src/test/resources/lang/fa/spoken_expected.json，FaModuleTest 核对）。
为什么：MMS 波斯语朗读模型只认字母，数字整个跳过。规则：各位之间用 « و »（هزار و دویست و پنجاه）；1000 → هزار，100000 → صد هزار，1000000 → یک میلیون；
波斯数字 ۰–۹ 和 ٫（小数点）、٬（千位）先换成 0–9；钟点 7:40 → هفت و چهل دقیقه、7:30 → هفت و نیم；小数 ممیز；10% → ده درصد。
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "shared"))
import spoken_core as core  # noqa: E402

ONES = ["", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه"]
TEENS = ["ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده"]
TENS = ["", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"]
HUNDREDS = ["", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد"]
AND = " و "


class Fa(core.Rules):
    DIGIT = ["صفر"] + ONES[1:]
    POINT = "ممیز"
    PERCENT = "درصد"

    @staticmethod
    def below1000(n):
        out = []
        h, r = divmod(n, 100)
        if h:
            out.append(HUNDREDS[h])
        if r >= 20:
            out.append(TENS[r // 10] + (AND + ONES[r % 10] if r % 10 else ""))
        elif r >= 10:
            out.append(TEENS[r - 10])
        elif r:
            out.append(ONES[r])
        return AND.join(out)

    def number(self, n):
        if n == 0:
            return "صفر"
        if n > 999_999_999_999:
            return self.digits(str(n))
        out = []
        for div, name in ((1_000_000_000, "میلیارد"), (1_000_000, "میلیون"), (1000, "هزار")):
            q = n // div % 1000
            if q:
                out.append(name if (div == 1000 and q == 1) else self.below1000(q) + " " + name)
        if n % 1000:
            out.append(self.below1000(n % 1000))
        return AND.join(out)

    def clock(self, h, m):
        head = self.number(h)
        if m == 0:
            return head
        if m == 30:
            return head + " و نیم"
        return head + AND + self.number(m) + " دقیقه"


R = Fa()
CASES = [
    "اتوبوس ساعت 7:40 حرکت می‌کند.", "قیمتش 1,250 تومان است، با 10% تخفیف.", "تبش ۳۸٫۵ درجه است.", "پرواز IR358 ساعت ۶:۳۰.",
    "به شماره 09121234567 زنگ بزنید.", "جمعاً ۲٬۵۰۰٬۰۰۰ تومان.", "اتاق ما شماره ۲۰۴ است.", "ساعت 19:05 همدیگر را ببینیم.",
    "عددی ندارد.", "۱ نفر و ۲ بچه.", "سال ۱۴۰۵.", "3.5 کیلو سیب.", "دروازه ۱۲.", "ساعت 0:15.", "بلیت 99.90 دلار.",
    "جلسه ساعت ۱۴:۰۰.", "۱۰۰ متر جلوتر.", "سود ۵٫۵٪.", "۸۱ سال دارد.", "٢٣ نفر.",
] + [f"{n} تومان" for n in (11, 21, 47, 101, 110, 999, 1001, 1100, 2026, 10000, 12345, 100000, 1000000)]


def verbalize(text):
    return R.verbalize(text)


if __name__ == "__main__":
    if "--gen" in sys.argv:
        core.gen_expected(R, "fa", CASES, core.NUMBERS, core.CLOCKS)
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
