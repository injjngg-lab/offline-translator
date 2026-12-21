"""生成 app/src/test/resources/lyrics_expected.json：lyrics.py 的结果，LyricsTest 逐条核对（G-mirror，镜像 lyrics）"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from lyrics import clean_title, first_artist, guess_lang, line_at, parse_lrc, pick, title_keys  # noqa: E402

OUT = HERE.parent.parent / "app/src/test/resources/lyrics_expected.json"

LRC = [
    "[ar:周杰伦]\n[ti:晴天]\n[00:01.20]故事的小黄花\n[00:05.5]从出生那年就飘着\n\n[00:10]\n[00:12.345][01:02.03]童年的荡秋千",
    "[offset:500]\n[00:01.00]hello\n[00:03.00]<00:03.00>wo<00:03.40>rld",
    "[offset:-200]\n[00:02.00]b\n[00:01.00]a",
    "no timestamps here\n[00:00.00]",
    "",
]
POS = [-1000, 0, 700, 899, 900, 4800, 9999, 62000, 999999]
TITLES = ["Through the Night (밤편지)", "Shape of You [Shape of You, 2017]", "ลาลาลอย (100%)", "Hello (Live)",
          "Blinding Lights - Remastered 2020", "Señorita feat. Camila Cabello", "光年之外（电影《太空旅客》中国区主题曲）",
          "Ｆｕｌｌ　Ｗｉｄｔｈ", "夜に駆ける", "", "2002"]
ARTISTS = ["周杰伦、费玉清", "Ed Sheeran, Justin Bieber", "A & B", "Daft Punk feat. Pharrell", "BTS", "", "Simon x Garfunkel"]


def cand(t, a, d, synced=True, plain=True, inst=False):
    return {"trackName": t, "artistName": a, "duration": d, "syncedLyrics": "[00:01.00]x" if synced else None,
            "plainLyrics": "x" if plain else None, "instrumental": inst}


PICK = [
    ("밤편지", "아이유", 253.5, [cand("밤편지 (Through the Night)", "IU", 253.0, synced=False), cand("Through the Night (밤편지)", "IU", 253.0),
                              cand("Through the Night (밤편지)", "IU", 220.0)]),
    ("밤편지", "아이유", None, [cand("Through the Night (밤편지)", "IU", 253.0)]),
    ("李白", "李荣浩", 274.0, [cand("李白", "Ronghao Li", 275.0), cand("李白", "Li, Ronghao", 280.0)]),
    ("遇见", "孙燕姿", None, [cand("遇见", "云菲菲", 205.0, synced=False), cand("遇见", "孙燕姿", 210.0)]),
    ("좋은 날", "아이유", 230.0, [cand("고백하기 좋은 날", "Younha", 312.0), cand("햇살 좋은 날", "김재중", 231.0)]),
    ("Shape of You", "Ed Sheeran", 234.0, [cand("Shape of You", "Ed Sheeran", 234.0, inst=True), cand("Shape of You [Shape of You, 2017]", "Ed Sheeran", 233.0)]),
    ("Hello", "Adele", 295.0, [cand("Hello", "Lionel Richie", 250.0), cand("Hello", "Adele", 296.0, synced=False, plain=True)]),
    ("Hello", "Adele", 295.0, [cand("Hello", "Adele", 296.0, synced=False, plain=False)]),
]
LANG = ["故事的小黄花", "夜に駆ける", "밤편지", "ขอใจเธอแลกเบอร์โทร", "ສາວນາໂພ", "Hãy trao cho anh thứ anh đang mong chờ", "Hãy trao cho anh", "Shape of you",
        "Lemon 米津玄師", "OK 오케이 사랑해 너를", "", "123 !!", "Café au lait", "我爱你 I love you so much baby"]


def main():
    lrc = []
    for t in LRC:
        lines = parse_lrc(t)
        lrc.append({"text": t, "lines": [[ms, w] for ms, w in lines], "at": [line_at(lines, p) for p in POS]})
    data = {
        "pos": POS,
        "lrc": lrc,
        "title": [{"t": t, "clean": clean_title(t), "keys": sorted(title_keys(t))} for t in TITLES],
        "artist": [{"a": a, "first": first_artist(a)} for a in ARTISTS],
        "pick": [{"title": t, "artist": a, "dur": d, "cands": c, "picked": (c.index(pick(c, t, a, d)) if pick(c, t, a, d) else -1)}
                 for t, a, d, c in PICK],
        "lang": [{"text": t, "lang": guess_lang(t)} for t in LANG],
    }
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n")
    print(OUT)


if __name__ == "__main__":
    main()
