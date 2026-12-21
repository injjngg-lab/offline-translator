#!/usr/bin/env python3
"""歌词库覆盖率（R55 V3a）：七种语言各一批常听的流行歌，查 LRCLIB 能不能找到、有没有逐行时间。

App 实际查时有播放软件给的歌名/歌手/时长；这里没有时长，只按歌名+歌手查，结果偏保守。
只发歌名和歌手（公开信息），不带任何用户或设备信息。

用法：python3 tests/media_cap/lyrics_coverage.py --out lyrics_cov.json
"""
import argparse
import json
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from lyrics import parse_lrc, pick  # noqa: E402

API = "https://lrclib.net/api/search"
UA = "offline-translator-caption-test (https://github.com/injjngg-lab/offline-translator)"

SONGS = {
    "zh": [("晴天", "周杰伦"), ("七里香", "周杰伦"), ("稻香", "周杰伦"), ("光年之外", "G.E.M. 邓紫棋"), ("泡沫", "G.E.M. 邓紫棋"),
           ("江南", "林俊杰"), ("十年", "陈奕迅"), ("演员", "薛之谦"), ("消愁", "毛不易"), ("红豆", "王菲"),
           ("李白", "李荣浩"), ("倔强", "五月天"), ("吻别", "张学友"), ("遇见", "孙燕姿"), ("罗刹海市", "刀郎")],
    "en": [("Shape of You", "Ed Sheeran"), ("Blinding Lights", "The Weeknd"), ("Someone Like You", "Adele"),
           ("bad guy", "Billie Eilish"), ("Perfect", "Ed Sheeran"), ("Let It Go", "Idina Menzel"), ("Hello", "Adele"),
           ("Flowers", "Miley Cyrus"), ("Anti-Hero", "Taylor Swift"), ("As It Was", "Harry Styles")],
    "vi": [("Hãy Trao Cho Anh", "Sơn Tùng M-TP"), ("Lạc Trôi", "Sơn Tùng M-TP"), ("Nơi Này Có Anh", "Sơn Tùng M-TP"),
           ("Chạy Ngay Đi", "Sơn Tùng M-TP"), ("See Tình", "Hoàng Thùy Linh"), ("Để Mị Nói Cho Mà Nghe", "Hoàng Thùy Linh"),
           ("Bạc Phận", "Jack"), ("Waiting For You", "MONO"), ("Em Của Ngày Hôm Qua", "Sơn Tùng M-TP"), ("Hoa Nở Không Màu", "Hoài Lâm")],
    "th": [("ขอใจเธอแลกเบอร์โทร", "หญิงลี ศรีจุมพล"), ("ทางของฝุ่น", "Atom Chanakan"), ("ลาลาลอย", "The TOYS"),
           ("ก่อนฤดูฝน", "The TOYS"), ("พรหมลิขิต", "Bowkylion"), ("แค่คุณ", "Musketeers")],
    "lo": [("ສາວນາໂພ", ""), ("ຮັກແທ້", ""), ("ລາວດວງເດືອນ", "")],
    "ja": [("Lemon", "米津玄師"), ("夜に駆ける", "YOASOBI"), ("アイドル", "YOASOBI"), ("紅蓮華", "LiSA"),
           ("Pretender", "Official髭男dism"), ("残酷な天使のテーゼ", "高橋洋子"), ("ドライフラワー", "優里")],
    "ko": [("Dynamite", "BTS"), ("봄날", "BTS"), ("좋은 날", "아이유"), ("밤편지", "아이유"), ("Hype Boy", "NewJeans"),
           ("강남스타일", "PSY"), ("사건의 지평선", "윤하"), ("첫눈처럼 너에게 가겠다", "에일리")],
}


def search(**q):
    url = API + "?" + urllib.parse.urlencode({k: v for k, v in q.items() if v})
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for i in range(3):
        try:
            with urllib.request.urlopen(req, timeout=20) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            if i == 2:
                print("查不到", q, e, flush=True)
                return []
            time.sleep(1 + i)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="lyrics_cov.json")
    a = ap.parse_args()
    rows, summ = [], {}
    for lang, songs in SONGS.items():
        n = found = synced = 0
        for title, artist in songs:
            t0 = time.time()
            cands = search(track_name=title, artist_name=artist) if artist else []
            best = pick(cands, title, artist, None)
            if best is None:
                cands = search(q=f"{title} {artist}".strip())
                best = pick(cands, title, artist, None)
            if best is None:
                # 只按歌名查：歌手名在库里可能是拼音/英文（李荣浩 = Ronghao Li）；App 有时长核对，这里没有就只认歌手对得上的
                cands = search(track_name=title)
                best = pick(cands, title, artist, None)
            ms = int((time.time() - t0) * 1000)
            lines = parse_lrc(best.get("syncedLyrics")) if best else []
            n += 1
            found += best is not None
            synced += bool(lines)
            rows.append({"id": f"{lang}:{title}", "lang": lang, "title": title, "artist": artist, "found": int(best is not None),
                         "synced": int(bool(lines)), "lines": len(lines), "hit_artist": (best or {}).get("artistName"),
                         "hit_title": (best or {}).get("trackName"), "ms": ms})
            print(json.dumps(rows[-1], ensure_ascii=False), flush=True)
            time.sleep(0.3)
        summ[lang] = {"n": n, "found": found, "synced": synced}
    Path(a.out).write_text(json.dumps({"summary": summ, "rows": rows}, ensure_ascii=False, indent=1) + "\n")
    print(json.dumps(summ, ensure_ascii=False))


if __name__ == "__main__":
    main()
