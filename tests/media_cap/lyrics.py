"""歌曲字幕走歌词库（R55 V3a）的纯逻辑，App 版 core/Lyrics.kt 逐条一致（G-mirror，镜像 lyrics）。

- parse_lrc：带时间的 LRC 歌词 → [(毫秒, 行)]；一行多个时间戳、[offset:]、空行、[ar:] 这类标签都处理
- line_at：播放位置 → 该显示第几行（提前 LEAD_MS 出，人眼读要时间）
- clean_title：歌名去掉 (Live)、- Remastered、（伴奏）、feat. 之类再去匹配
- pick：歌词库返回的候选里挑一首：时长差 ≤ DUR_TOL_S，名字/歌手对得上，有逐行时间的优先
"""
import re
import unicodedata

LEAD_MS = 300
DUR_TOL_S = 3.0

_TS = re.compile(r"\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]")
_OFFSET = re.compile(r"\[offset:\s*([+-]?\d+)\]", re.I)
_TAG = re.compile(r"^\[[a-zA-Z]+:.*\]$")


def parse_lrc(text):
    if not text:
        return []
    m = _OFFSET.search(text)
    offset = int(m.group(1)) if m else 0
    out = []
    for raw in text.splitlines():
        line = raw.strip()
        if not line or (_TAG.match(line) and not _TS.match(line)):
            continue
        stamps = []
        pos = 0
        while True:
            m = _TS.match(line, pos)
            if not m:
                break
            mm, ss, frac = int(m.group(1)), int(m.group(2)), m.group(3) or "0"
            ms = int(frac.ljust(3, "0")[:3])
            stamps.append((mm * 60 + ss) * 1000 + ms)
            pos = m.end()
        if not stamps:
            continue
        words = line[pos:].strip()
        # 逐字时间 <00:12.34> 去掉
        words = re.sub(r"<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>", "", words).strip()
        for t in stamps:
            # LRC 的 offset 正数 = 歌词提前出
            out.append((max(0, t - offset), words))
    out.sort(key=lambda x: x[0])
    return out


def line_at(lines, pos_ms, lead_ms=LEAD_MS):
    """当前该显示的行号；还没到第一行返回 -1。空行（间奏）也算一行，显示时当作没字幕。"""
    lo, hi, ans = 0, len(lines) - 1, -1
    p = pos_ms + lead_ms
    while lo <= hi:
        mid = (lo + hi) // 2
        if lines[mid][0] <= p:
            ans = mid
            lo = mid + 1
        else:
            hi = mid - 1
    return ans


_BRACKET = re.compile(r"\s*[\(（\[【][^\)）\]】]*[\)）\]】]")
_SUFFIX = re.compile(r"\s+-\s+.*$")
_FEAT = re.compile(r"\s+(?:feat\.?|ft\.?|featuring)\s+.*$", re.I)


def clean_title(title):
    t = (title or "").strip()
    t = _FEAT.sub("", t)
    t2 = _BRACKET.sub("", t).strip()
    if t2:
        t = t2
    t2 = _SUFFIX.sub("", t).strip()
    if t2:
        t = t2
    return t


_INNER = re.compile(r"[\(（\[【]([^\)）\]】]*)[\)）\]】]")


def title_keys(title):
    """歌名可比的几种写法：去掉括号后缀的主名 + 括号里的别名（“Through the Night (밤편지)”两种都算）"""
    keys = {norm(clean_title(title))}
    for m in _INNER.finditer(title or ""):
        inner = m.group(1).strip()
        if not re.match(r"(?i)^(live|remaster|feat|ft\.|with |prod|伴奏|现场|official|mv|ver|version|\d{4})", inner):
            keys.add(norm(clean_title(inner)))
    return {k for k in keys if k and not k.isdigit()}


def norm(s):
    s = unicodedata.normalize("NFKC", s or "").lower()
    return "".join(c for c in s if c.isalpha() or unicodedata.category(c) == "Nd")


def first_artist(artist):
    a = (artist or "").strip()
    for sep in ("、", "/", ",", "，", "&", ";", " x ", " X ", " feat", " ft."):
        i = a.find(sep)
        if i > 0:
            a = a[:i]
    return a.strip()


def score(cand, title, artist, duration_s):
    """候选得分；返回 None = 不要。cand 是歌词库一条：trackName/artistName/duration/syncedLyrics/plainLyrics/instrumental"""
    if cand.get("instrumental"):
        return None
    synced = bool(cand.get("syncedLyrics"))
    if not synced and not cand.get("plainLyrics"):
        return None
    d = cand.get("duration")
    if duration_s and duration_s > 0 and d:
        if abs(float(d) - duration_s) > DUR_TOL_S:
            return None
    if not (title_keys(title) & title_keys(cand.get("trackName", ""))):
        return None
    s = 2.0
    na, ca = norm(first_artist(artist)), norm(cand.get("artistName", ""))
    if na and ca:
        if na in ca or ca in na:
            s += 2
        elif not (duration_s and d):
            # 歌手对不上（常是拼音/英文名），又没有时长可核对：同名歌太多，不要
            return None
        else:
            s -= 1
    if synced:
        s += 3
    if duration_s and d:
        s += 1 - abs(float(d) - duration_s) / DUR_TOL_S
    return s


def pick(cands, title, artist, duration_s):
    best, best_s = None, None
    for c in cands or []:
        s = score(c, title, artist, duration_s)
        if s is None:
            continue
        if best_s is None or s > best_s:
            best, best_s = c, s
    return best


_VI = set("ăâđêôơưĂÂĐÊÔƠƯ")


def guess_lang(text):
    """歌词是什么语言（只看文字，够分中日韩泰老越英）：用来决定翻不翻、从哪种语言翻"""
    han = kana = hangul = thai = lao = latin = vi = 0
    for c in text or "":
        o = ord(c)
        if 0xAC00 <= o <= 0xD7AF or 0x1100 <= o <= 0x11FF or 0x3130 <= o <= 0x318F:
            hangul += 1
        elif 0x3040 <= o <= 0x30FF:
            kana += 1
        elif 0x4E00 <= o <= 0x9FFF or 0x3400 <= o <= 0x4DBF:
            han += 1
        elif 0x0E00 <= o <= 0x0E7F:
            thai += 1
        elif 0x0E80 <= o <= 0x0EFF:
            lao += 1
        elif "a" <= c <= "z" or "A" <= c <= "Z" or 0x00C0 <= o <= 0x024F or 0x1E00 <= o <= 0x1EFF:
            latin += 1
            if c in _VI or 0x1EA0 <= o <= 0x1EF9:
                vi += 1
    total = han + kana + hangul + thai + lao + latin
    if total == 0:
        return None
    if kana > 0 and kana + han >= 0.3 * total:
        return "ja"
    best, n = max((("ko", hangul), ("th", thai), ("lo", lao), ("zh", han)), key=lambda x: x[1])
    if n >= 0.3 * total:
        return best
    return "vi" if vi > 0 else "en"
