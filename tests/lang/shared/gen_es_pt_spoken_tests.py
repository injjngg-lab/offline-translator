"""由对照实现 es_pt_spoken.py 生成 App 单测 lang/es/EsSpokenTest.kt、lang/pt/PtSpokenTest.kt（改了规则就重跑一次，两边保持一致）。"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import es_pt_spoken as M  # noqa: E402

ROOT = Path(__file__).resolve().parents[3]
NUMS = [0, 1, 15, 16, 21, 22, 30, 31, 99, 100, 101, 121, 200, 500, 700, 900, 999, 1000, 1001, 1100, 1250, 2026, 21000, 31000, 100000,
        101000, 1000000, 1500000, 2000000, 21000000, 1000000000, 3000000000, 1001000001]
SENT = {"es": ["El vuelo sale a las 7:40.", "Nos vemos a las 9:00.", "Son las 9:05.", "Tengo 38,5 de fiebre.", "Cuesta 1.250 pesos.",
               "Son 1,250 dólares.", "Un 15% menos.", "Puerta 21, vuelo AM583.", "Habitación B12.", "Sin números."],
        "pt": ["O voo sai às 7:40.", "A gente se vê às 9:00.", "Estou com 38,5 de febre.", "Custa R$ 1.250,50.", "São 2.500 reais.",
               "15% a menos.", "Portão 21, voo LA3582.", "Ônibus 112.", "Sem números."]}


def q(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


for lang, obj, f, zh in (("es", "EsSpoken", M.es_number, "西班牙语"), ("pt", "PtSpoken", M.pt_number, "葡萄牙语")):
    L = [f"package com.offlinetranslator.app.lang.{lang}\n\nimport org.junit.Assert.assertEquals\nimport org.junit.Test\n",
         f"/** {zh}朗读前把数字写成词（D-001SP）；期望值由 tests/lang/shared/gen_es_pt_spoken_tests.py 用对照实现算出，别手改 */",
         f"class {obj}Test {{", "    @Test fun cardinals() {"]
    L += [f"        assertEquals({q(f(n))}, {obj}.number({n}L))" for n in NUMS]
    L += ["    }", "", "    @Test fun sentences() {"]
    L += [f"        assertEquals({q(M.verbalize(s, lang))}, {obj}.verbalize({q(s)}))" for s in SENT[lang]]
    L += ["    }", "}", ""]
    (ROOT / f"app/src/test/java/com/offlinetranslator/app/lang/{lang}/{obj}Test.kt").write_text("\n".join(L), encoding="utf-8")
    print(obj, "ok")
