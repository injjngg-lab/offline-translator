"""西班牙语、葡萄牙语朗读前把数字写成词（App: lang/es/EsSpoken.kt、lang/pt/PtSpoken.kt 的对照实现，D-001SP）。

规则：钟点 7:40 → 西 «siete cuarenta» / 葡 «sete e quarenta»（整点只念小时）；千位分隔 1.250 / 1,250 → 1250；字母后紧跟的数字（航班号 AM583）一个一个念；
小数 38,5 → «treinta y ocho coma cinco» / «trinta e oito vírgula cinco»；% → «por ciento» / «por cento»；其余整数按基数词。
自检：python3 tests/lang/shared/es_pt_spoken.py（和 num2words 逐个比 0–10 万 + 抽样到 10 亿）
"""
import re

ES_ONES = ["cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece",
           "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidós",
           "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve"]
ES_TENS = ["", "", "", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa"]
ES_HUND = ["", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos", "setecientos", "ochocientos", "novecientos"]


def es_below1000(n, apoc=False):
    """apoc=True：后面跟 mil / millones 时 uno → un、veintiuno → veintiún"""
    if n == 100:
        return "cien"
    out = []
    h, r = divmod(n, 100)
    if h:
        out.append(ES_HUND[h])
    if 0 < r < 30:
        w = ES_ONES[r]
        if apoc and r == 1:
            w = "un"
        elif apoc and r == 21:
            w = "veintiún"
        out.append(w)
    elif r >= 30:
        t, u = divmod(r, 10)
        out.append(ES_TENS[t] + ((" y " + ("un" if apoc and u == 1 else ES_ONES[u])) if u else ""))
    return " ".join(out)


def es_number(n):
    if n == 0:
        return ES_ONES[0]
    if n > 999_999_999_999:
        return str(n)
    mm, rest = divmod(n, 1_000_000)
    th, u = divmod(rest, 1000)
    out = []
    if mm:
        if mm == 1:
            out.append("un millón")
        else:   # 百万段自己可以上千（mil millones）
            mth, mu = divmod(mm, 1000)
            seg = []
            if mth:
                seg.append("mil" if mth == 1 else es_below1000(mth, True) + " mil")
            if mu:
                seg.append(es_below1000(mu, True))
            out.append(" ".join(seg) + " millones")
    if th:
        out.append("mil" if th == 1 else es_below1000(th, True) + " mil")
    if u:
        out.append(es_below1000(u))
    return " ".join(out)


PT_ONES = ["zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze", "treze",
           "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove"]
PT_TENS = ["", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa"]
PT_HUND = ["", "cento", "duzentos", "trezentos", "quatrocentos", "quinhentos", "seiscentos", "setecentos", "oitocentos", "novecentos"]


def pt_below1000(n):
    if n == 100:
        return "cem"
    out = []
    h, r = divmod(n, 100)
    if h:
        out.append(PT_HUND[h])
    if 0 < r < 20:
        out.append(PT_ONES[r])
    elif r >= 20:
        t, u = divmod(r, 10)
        out.append(PT_TENS[t] + ((" e " + PT_ONES[u]) if u else ""))
    return " e ".join(out)


def pt_number(n):
    """巴西写法：mil e um、mil e cem、mil duzentos e cinquenta、dois milhões e quinhentos mil"""
    if n == 0:
        return PT_ONES[0]
    if n > 999_999_999_999:
        return str(n)
    groups = []   # (值, 说法)，从高到低
    for div, one, many in ((1_000_000_000, "um bilhão", "bilhões"), (1_000_000, "um milhão", "milhões"), (1000, "mil", "mil"), (1, "", "")):
        g = n // div % 1000
        if not g:
            continue
        if div == 1:
            w = pt_below1000(g)
        elif div == 1000:
            w = "mil" if g == 1 else pt_below1000(g) + " mil"
        else:
            w = one if g == 1 else pt_below1000(g) + " " + many
        groups.append((g, w))
    out = groups[0][1]
    for i in range(1, len(groups)):
        g, w = groups[i]
        last = i == len(groups) - 1
        out += (" e " if g <= 100 or (last and g % 100 == 0) else " ") + w   # 后一段不超过一百、或最后一段是整百才加 e（同 num2words）
    return out


_CLOCK = re.compile(r"(?<!\d)(\d{1,2}):(\d{2})(?!\d)")
_THOU = re.compile(r"(?<![\d.,])(\d{1,3})((?:[.,]\d{3})+)(?![\d])")
_DEC = re.compile(r"(\d+)([.,])(\d{1,2})(?!\d)")
_DIG = re.compile(r"\d+")
_PCT = re.compile(r"(?<=\d)\s?%")
_CODE = re.compile(r"(?<=[A-Za-z])(\d+)")   # 航班号、门牌这类字母后面紧跟的数字：一个一个念（AM583 → AM cinco ocho tres）


def verbalize(text, lang):
    if not re.search(r"\d", text):
        return text
    num = es_number if lang == "es" else pt_number
    n = lambda s: num(int(s)) if len(s) <= 12 else s   # noqa: E731
    text = _CODE.sub(lambda m: " " + " ".join(num(int(c)) for c in m.group(1)), text)
    if not re.search(r"\d", text):
        return text
    text = _PCT.sub(" por ciento" if lang == "es" else " por cento", text)

    def clock(m):
        h, mm = m.group(1), m.group(2)
        if mm == "00":
            return n(h)
        if lang == "es":
            return f"{n(h)} {'cero ' if mm[0] == '0' else ''}{n(mm)}"
        return f"{n(h)} e {n(mm)}"
    text = _CLOCK.sub(clock, text)
    text = _THOU.sub(lambda m: m.group(1) + re.sub(r"[.,]", "", m.group(2)), text)
    comma = {"es": {",": "coma", ".": "punto"}, "pt": {",": "vírgula", ".": "ponto"}}[lang]
    text = _DEC.sub(lambda m: f"{n(m.group(1))} {comma[m.group(2)]} {n(m.group(3))}", text)
    return _DIG.sub(lambda m: n(m.group()), text)


if __name__ == "__main__":
    import random
    from num2words import num2words
    rng = random.Random(1)
    nums = list(range(0, 100001)) + [rng.randrange(100000, 10**9) for _ in range(20000)] + [10**6, 2 * 10**6, 10**9, 21 * 10**6, 1001000, 1000001]
    for lang, f, nl in (("es", es_number, "es"), ("pt", pt_number, "pt_BR")):
        # num2words 西语不缩 veintiuno/uno（规范写法 veintiún mil、treinta y un mil），葡语多逗号：比之前先抹平
        def ref(x):
            w = num2words(x, lang=nl).replace(",", "")
            return re.sub(r"\buno (?=mil|millones)", "un ", w.replace("veintiuno mil", "veintiún mil"))
        bad = [(x, f(x), ref(x)) for x in nums if f(x) != ref(x)]
        print(lang, "和 num2words 不同：", len(bad), bad[:12])
    for s in ("El vuelo sale a las 7:40 y cuesta 1.250 pesos, un 15% menos.", "Tengo 38,5 de fiebre. Son las 9:05, a las 10:00 cierran."):
        print(verbalize(s, "es"))
    for s in ("O voo sai às 7:40 e custa R$ 1.250,50, 15% a menos.", "Estou com 38,5 de febre. O ônibus 112 passa às 10:00."):
        print(verbalize(s, "pt"))
