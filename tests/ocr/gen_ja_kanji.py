#!/usr/bin/env python3
"""生成日文识别后“简体字改回日文写法”表（D-008P）：app/src/main/java/com/offlinetranslator/app/ocr/JaKanji.kt。

为什么：PP-OCRv6 一体识别模型中日共用字表，日文实拍小票上常把 費/対/値/額 认成 费/对/值/额（公开实拍日文小票 100 张里有 200 个）。
做法：GB2312 里日文常用字集（cp932）没有的简体字，经 OpenCC 简→繁→日本新字体（s2t + t2jp）得到单个、cp932 里有的字，就收进表。
App（OcrFix.apply）和 Python（ocr_engine.post_fix）都只在识别语言是日文时查这张表；Python 直接读生成的 Kotlin 文件，两边同一份。
用法：pip install opencc && python3 tests/ocr/gen_ja_kanji.py
"""
import os

import opencc

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "java", "com", "offlinetranslator", "app", "ocr", "JaKanji.kt")


def sj(c):
    try:
        c.encode("cp932")
        return True
    except UnicodeEncodeError:
        return False


def build():
    s2t, t2jp = opencc.OpenCC("s2t"), opencc.OpenCC("t2jp")
    m = {}
    for b1 in range(0xB0, 0xF8):
        for b2 in range(0xA1, 0xFF):
            try:
                c = bytes([b1, b2]).decode("gb2312")
            except UnicodeDecodeError:
                continue
            if sj(c):
                continue
            t = t2jp.convert(s2t.convert(c))
            if len(t) == 1 and t != c and sj(t):
                m[c] = t
    return m


def main():
    m = build()
    pairs = "".join(a + b for a, b in sorted(m.items()))
    src = f'''package com.offlinetranslator.app.ocr

/**
 * 日文识别结果里的简体字改回日文写法（费→費、对→対、值→値…），共 {len(m)} 个。
 * 由 tests/ocr/gen_ja_kanji.py 生成，别手改；Python 的 ocr_engine.post_fix 直接读这个文件里的 PAIRS。
 */
object JaKanji {{
    private const val PAIRS = "{pairs}"

    private val MAP: Map<Char, Char> by lazy {{
        HashMap<Char, Char>(PAIRS.length).apply {{
            var i = 0
            while (i + 1 < PAIRS.length) {{ put(PAIRS[i], PAIRS[i + 1]); i += 2 }}
        }}
    }}

    fun fix(text: String): String = buildString(text.length) {{ text.forEach {{ append(MAP[it] ?: it) }} }}
}}
'''
    open(OUT, "w", encoding="utf-8").write(src)
    print(len(m), "条 →", os.path.relpath(OUT))


if __name__ == "__main__":
    main()
