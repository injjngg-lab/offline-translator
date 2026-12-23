#!/usr/bin/env python3
"""实时字幕量尺的歌曲部分（R55 V0）：从公开歌词识别集准备“伴奏 + 唱腔”的歌，输出 caption_bench build 认的格式。

  songs/<lang>/manifest.jsonl   {"id","wav","utts":[[起,止,歌词行]],"src","timing"}   wav 是 16 kHz 单声道
  - 英语：Jam-ALT（jamendolyrics/jam-alt，Jamendo 的 CC 授权歌曲，原混音带伴奏；有逐行时间就按行，没有就整首一句，timing="song"）
  - 中文：Opencpop 测试集清唱（255doesnotexist/GreendamOpencpop，逐句切好）按歌拼起来，再混 noise-bank 的 music_tv 当伴奏
    （人声比伴奏高 --vocal-db，默认 3 dB——流行歌混音里人声通常只比伴奏高几 dB），timing="line"
数据只用于测试，许可只记录（用户 12-18：“我只是做训练，测试，不要管版权问题”）。

用法（CI，带 HF_TOKEN）：python3 tests/media_cap/fetch_songs.py --out songs --noise noise --max-en 20 --max-zh 5
"""
import argparse
import json
import os
import random
import subprocess
import sys
import urllib.request
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from caption_bench import SR, decode_any, mix_music, music_bed, write_wav  # noqa: E402

HF = "https://huggingface.co"


def get(url, dest: Path = None):
    req = urllib.request.Request(url)
    tok = os.environ.get("HF_TOKEN")
    if tok:
        req.add_header("Authorization", f"Bearer {tok}")
    with urllib.request.urlopen(req, timeout=120) as r:
        data = r.read()
    if dest:
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)
    return data


def tree(repo, path=""):
    url = f"{HF}/api/datasets/{repo}/tree/main/{path}?recursive=true"
    return json.loads(get(url))


def jam_alt(out: Path, cache: Path, max_n):
    repo = "jamendolyrics/jam-alt"
    rows = []
    for cand in ("subsets/en/metadata.jsonl", "metadata.jsonl"):
        try:
            rows = [json.loads(x) for x in get(f"{HF}/datasets/{repo}/resolve/main/{cand}").decode().splitlines() if x.strip()]
            print(f"Jam-ALT 元数据 {cand}：{len(rows)} 行，字段 {sorted(rows[0].keys()) if rows else []}", flush=True)
            break
        except Exception as e:  # noqa: BLE001
            print(f"Jam-ALT {cand} 取不到：{e}", flush=True)
    rows = [r for r in rows if r.get("language", "en") == "en"][:max_n]
    man = []
    for r in rows:
        name = r.get("file_name") or r.get("audio") or ""
        if isinstance(name, dict):
            name = name.get("path", "")
        if not name:
            continue
        rel = name if name.startswith("subsets/") else f"subsets/en/{name}"
        try:
            mp3 = cache / Path(rel).name
            if not mp3.exists():
                get(f"{HF}/datasets/{repo}/resolve/main/{rel}", mp3)
        except Exception as e:  # noqa: BLE001
            print(f"  下载失败 {rel}：{e}", flush=True)
            continue
        x = decode_any(mp3)
        if x is None:
            continue
        sid = Path(rel).stem
        lines = r.get("lines") or r.get("line_timings") or []
        utts = []
        for ln in lines if isinstance(lines, list) else []:
            if isinstance(ln, dict) and "start" in ln and "end" in ln and ln.get("text", "").strip():
                utts.append([round(float(ln["start"]), 3), round(float(ln["end"]), 3), ln["text"].strip()])
        timing = "line" if utts else "song"
        if not utts:
            utts = [[0.0, round(len(x) / SR, 3), " ".join((r.get("text") or "").split())]]
        write_wav(out / "en" / f"{sid}.wav", x)
        man.append(dict(id=sid, wav=f"{sid}.wav", utts=utts, src="jam-alt:" + str(r.get("license_type", "")), timing=timing))
    return man


def opencpop(out: Path, cache: Path, noise: Path, max_n, vocal_db):
    repo = "255doesnotexist/GreendamOpencpop"
    try:
        files = [f["path"] for f in tree(repo) if f.get("type") == "file"]
    except Exception as e:  # noqa: BLE001
        print(f"Opencpop 列不出文件：{e}", flush=True)
        return []
    tr = next((p for p in files if p.endswith("transcriptions.txt")), None)
    te = next((p for p in files if p.endswith("segments/test.txt")), None)
    if not tr:
        print(f"Opencpop 没找到 transcriptions.txt（前 20 个文件 {files[:20]}）", flush=True)
        return []
    lines = get(f"{HF}/datasets/{repo}/resolve/main/{tr}").decode("utf-8").splitlines()
    test = set(get(f"{HF}/datasets/{repo}/resolve/main/{te}").decode().split()) if te else set()
    text = {}
    for ln in lines:
        p = ln.split("|")
        if len(p) >= 2:
            text[p[0]] = p[1].strip()
    wavs = {Path(p).stem: p for p in files if p.endswith(".wav") and "/wavs/" in p}
    names = sorted(n for n in text if n in wavs and (not test or n in test or n.split("_")[0] in {t.split("_")[0] for t in test}))
    songs = {}
    for n in names:
        songs.setdefault(n[:4], []).append(n)   # Opencpop 名字前 4 位是歌号（如 2001000001）
    beds = music_bed(noise, "songs-zh")
    man = []
    for k, (song, ns) in enumerate(sorted(songs.items())[:max_n]):
        parts, utts, t = [np.zeros(SR // 2, dtype=np.float32)], [], 0.5
        for n in ns:
            p = cache / Path(wavs[n]).name
            if not p.exists():
                get(f"{HF}/datasets/{repo}/resolve/main/{wavs[n]}", p)
            x = decode_any(p)
            if x is None:
                continue
            parts += [x, np.zeros(int(0.3 * SR), dtype=np.float32)]
            utts.append([round(t, 3), round(t + len(x) / SR, 3), text[n].replace("AP", "").replace("SP", "")])
            t += len(x) / SR + 0.3
        if not utts:
            continue
        v = np.concatenate(parts + [np.zeros(2 * SR, dtype=np.float32)])
        y = mix_music(v, utts, decode_any(beds[k % len(beds)]) if beds else None, vocal_db)
        if y is None:
            print("  没有伴奏库，跳过混音（只剩清唱）", flush=True)
            y = v
        sid = f"opencpop-{song}"
        write_wav(out / "zh" / f"{sid}.wav", y)
        man.append(dict(id=sid, wav=f"{sid}.wav", utts=utts, src="opencpop+music_tv", timing="line"))
    return man


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--noise", default="noise")
    ap.add_argument("--cache", default="song-cache")
    ap.add_argument("--max-en", type=int, default=20)
    ap.add_argument("--max-zh", type=int, default=5)
    ap.add_argument("--vocal-db", type=float, default=3.0)
    a = ap.parse_args()
    out, cache = Path(a.out), Path(a.cache)
    cache.mkdir(parents=True, exist_ok=True)
    for lang, rows in (("en", jam_alt(out, cache, a.max_en)), ("zh", opencpop(out, cache, Path(a.noise), a.max_zh, a.vocal_db))):
        if not rows:
            print(f"{lang}：没有准备出歌曲", flush=True)
            continue
        (out / lang).mkdir(parents=True, exist_ok=True)
        with open(out / lang / "manifest.jsonl", "w", encoding="utf-8") as f:
            for r in rows:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
        print(f"{lang}：{len(rows)} 首，逐行时间 {sum(r['timing'] == 'line' for r in rows)} 首", flush=True)


if __name__ == "__main__":
    main()
