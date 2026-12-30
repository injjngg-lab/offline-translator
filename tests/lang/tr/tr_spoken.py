"""土耳其语朗读前把数字写成读法（12-30）。Python 对照；App 里是 lang/tr/TrSpoken.kt（骨架 lang/shared/SpokenCore.kt），两边逐字一样
（python3 tests/lang/tr/tr_spoken.py --gen 生成 app/src/test/resources/lang/tr/spoken_expected.json，TrModuleTest 核对）。
规则：数词按正字法分开写（1250 → bin iki yüz elli，100 → yüz，1000 → bin）；钟点 7:40 → yedi kırk、7:30 → yedi buçuk、7:05 → yedi sıfır beş；
小数 virgül；百分比写在前面（%10、10% → yüzde on）。
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "shared"))
import spoken_core as core  # noqa: E402

ONES = ["", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz"]
TENS = ["", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan"]


class Tr(core.Rules):
    DIGIT = ["sıfır"] + ONES[1:]
    POINT = "virgül"
    PERCENT = "yüzde"
    PERCENT_BEFORE = True

    @staticmethod
    def below1000(n):
        out = []
        h, r = divmod(n, 100)
        if h:
            out.append("yüz" if h == 1 else ONES[h] + " yüz")
        if r >= 10:
            out.append(TENS[r // 10])
        if r % 10:
            out.append(ONES[r % 10])
        return " ".join(out)

    def number(self, n):
        if n == 0:
            return "sıfır"
        if n > 999_999_999_999:
            return self.digits(str(n))
        out = []
        for div, name in ((1_000_000_000, "milyar"), (1_000_000, "milyon"), (1000, "bin")):
            q = n // div % 1000
            if q:
                out.append(name if (div == 1000 and q == 1) else self.below1000(q) + " " + name)
        if n % 1000:
            out.append(self.below1000(n % 1000))
        return " ".join(out)

    def clock(self, h, m):
        head = self.number(h)
        if m == 0:
            return head
        if m == 30:
            return head + " buçuk"
        return head + " " + ("sıfır " + ONES[m] if m < 10 else self.number(m))


R = Tr()
CASES = [
    "Otobüs 7:40'ta kalkıyor.", "Fiyatı 1.250 lira, %10 indirim var.", "Ateşi 38,5 derece.", "Uçuş TK358 saat 6:30'da.",
    "Beni 05321234567 numaradan arayın.", "Toplam 2.500.000 lira.", "Odamız 204 numara.", "Saat 19:05'te buluşalım.",
    "İndirim 15% oldu.", "Sayı yok.", "1 kişi, 2 çocuk.", "Yıl 2026.", "3.5 kilo elma.", "Kapı 12.", "Saat 0:15.",
    "Bilet 99,90 lira.", "Toplantı 14:00'te.", "100 metre ileride.", "1000 teşekkürler!", "%5,5 faiz.",
] + [f"{n} lira" for n in (11, 21, 47, 101, 110, 999, 1001, 1100, 2026, 10000, 12345, 100000, 1000000)]


def verbalize(text):
    return R.verbalize(text)


if __name__ == "__main__":
    if "--gen" in sys.argv:
        core.gen_expected(R, "tr", CASES, core.NUMBERS, core.CLOCKS)
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
