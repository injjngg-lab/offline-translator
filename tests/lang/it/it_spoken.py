"""意大利语朗读前把数字写成读法（12-30）。Python 对照；App 里是 lang/it/ItSpoken.kt（骨架 lang/shared/SpokenCore.kt），两边逐字一样
（python3 tests/lang/it/it_spoken.py --gen 生成 app/src/test/resources/lang/it/spoken_expected.json，ItModuleTest 核对）。
规则：数词连写（1250 → milleduecentocinquanta），venti/trenta… 碰到 uno、otto 去掉尾元音（ventuno、ventotto），尾巴是 tre 写 tré（ventitré），
尾巴是 tre 的合成数写 tré（centotré、milletré），cento 碰到 otto/ottanta 去掉 o（centotto）；百万以上分开写（un milione duecentomila）；钟点 7:40 → sette e quaranta、7:30 → sette e mezza、
7:15 → sette e un quarto；小数 virgola；10% → dieci per cento。
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "shared"))
import spoken_core as core  # noqa: E402

UNITS = ["zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci", "undici", "dodici",
         "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove"]
TENS = ["", "", "venti", "trenta", "quaranta", "cinquanta", "sessanta", "settanta", "ottanta", "novanta"]


class It(core.Rules):
    DIGIT = UNITS[:10]
    POINT = "virgola"
    PERCENT = "per cento"

    @staticmethod
    def below100(n):
        if n < 20:
            return UNITS[n]
        t, u = divmod(n, 10)
        w = TENS[t]
        if u in (1, 8):
            w = w[:-1]
        if u == 3:
            return w + "tré"
        return w + (UNITS[u] if u else "")

    def below1000(self, n):
        h, r = divmod(n, 100)
        s = ("cento" if h == 1 else UNITS[h] + "cento") if h else ""
        if not r:
            return s
        if h and (r // 10 == 8 or r == 8):
            s = s[:-1]
        return s + self.below100(r)

    def number(self, n):
        if n == 0:
            return "zero"
        if n > 999_999_999_999:
            return self.digits(str(n))
        out = []
        for div, one, many in ((1_000_000_000, "un miliardo", "miliardi"), (1_000_000, "un milione", "milioni")):
            q = n // div % 1000
            if q:
                out.append(one if q == 1 else self.below1000(q) + " " + many)
        q = n // 1000 % 1000
        rest = n % 1000
        tail = ("mille" if q == 1 else self.below1000(q) + "mila") if q else ""
        if rest:
            tail += self.below1000(rest)
        if tail:
            out.append(tail)
        s = " ".join(out)
        # 尾巴是 tre 的合成数写 tré（ventitré、centotré、milletré），单独成词的 tre（3、un milione tre）不加
        return s[:-3] + "tré" if s.endswith("tre") and s.split(" ")[-1] != "tre" else s

    def clock(self, h, m):
        head = self.number(h)
        if m == 0:
            return head
        if m == 30:
            return head + " e mezza"
        if m == 15:
            return head + " e un quarto"
        return head + " e " + self.below100(m)


R = It()
CASES = [
    "Il treno parte alle 7:40.", "Costa 1.250 euro, con lo sconto del 10%.", "Ha la febbre a 38,5.", "Volo AZ358 alle 6:30.",
    "Chiamami al 3471234567.", "In totale 2.500.000 euro.", "La camera è la 204.", "Ci vediamo alle 19:15.",
    "Niente numeri.", "1 persona e 2 bambini.", "Nel 2026.", "3.5 chili di mele.", "Uscita 12.", "Alle 0:05.",
    "Il biglietto costa 99,90 euro.", "Riunione alle 14:00.", "Tra 100 metri.", "Sconto del 5,5 %.", "Siamo in 23.",
    "Ho 81 anni.",
] + [f"{n} euro" for n in (11, 21, 28, 33, 101, 108, 180, 188, 999, 1001, 1100, 2026, 10000, 12345, 100000, 1000000, 1200000)]


def verbalize(text):
    return R.verbalize(text)


if __name__ == "__main__":
    if "--gen" in sys.argv:
        core.gen_expected(R, "it", CASES, core.NUMBERS, core.CLOCKS)
    else:
        for s in CASES:
            print(s, "→", verbalize(s))
