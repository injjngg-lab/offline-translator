#!/usr/bin/env python3
"""真实噪声 / 背景声库：从公开录音里按场景类别挑片段，统一成 16 kHz 单声道 flac，给 acoustics.py 混音用。

只在 GitHub Actions 里跑（本地容器拦了 huggingface.co / zenodo）。产物打包成 noise-bank.tar.gz 上传 release speech-e2e。

类别（真机常见环境，每类尽量多个来源、多段录音，免得测试只适应一种噪声）：
  restaurant  餐厅/咖啡馆人声嘈杂：DEMAND PRESTO/PCAFETER/SCAFE、CHiME-3 CAF（咖啡馆）
  street      街道车流/广场：DEMAND STRAFFIC/SPSQUARE、CHiME-3 STR（街道）/PED（步行街）
  transport   公交/地铁/车内/车站：DEMAND TBUS/TMETRO/TCAR/PSTATION、CHiME-3 BUS
  music_tv    音乐/电视：公开音乐片段（GTZAN/音乐风格集，按能下载的取）；混音时一半概率再叠一个人说话（电视节目）
  wind_rain   户外风声/雨声：ESC-50 wind/rain/thunderstorm、DEMAND NFIELD/NPARK/NRIVER
  indoor      室内底噪：DEMAND DLIVING/DKITCHEN/DWASHING/OOFFICE/OHALLWAY/OMEETING、MUSAN 环境噪声（free-sound/sound-bible）
人声嘈杂（远处很多人同时说话）另外由 acoustics.babble 用同语种真人录音现叠，不在这里。

输出：
  noise/{cat}/{src}_{n}.flac   每段 20–60 秒（ESC-50 是 5 秒原片，拼成 30 秒）
  noise/manifest.jsonl         {"cat","src","file","dur","license","note"}
  noise/stats.md               每类来源、段数、总时长
用法：python3 tests/speech_e2e/noise_bank.py --out noise --cache nb-cache
"""
import argparse
import collections
import io
import json
import os
import random
import subprocess
import sys
import time
import urllib.request
import zipfile

import numpy as np
import soundfile as sf

HF = "https://huggingface.co"
SR = 16000
SEED = 20261214
PER_CAT_MAX_S = 30 * 60   # 每类最多 30 分钟
SEG_S = 45                # 长录音切成 45 秒一段

DEMAND_CAT = {"PRESTO": "restaurant", "PCAFETER": "restaurant", "SCAFE": "restaurant",
              "STRAFFIC": "street", "SPSQUARE": "street",
              "TBUS": "transport", "TMETRO": "transport", "TCAR": "transport", "PSTATION": "transport",
              "NFIELD": "wind_rain", "NPARK": "wind_rain", "NRIVER": "wind_rain",
              "DLIVING": "indoor", "DKITCHEN": "indoor", "DWASHING": "indoor",
              "OOFFICE": "indoor", "OHALLWAY": "indoor", "OMEETING": "indoor"}
CHIME_CAT = {"CAF": "restaurant", "STR": "street", "PED": "street", "BUS": "transport"}
ESC_CAT = {"wind": "wind_rain", "rain": "wind_rain", "thunderstorm": "wind_rain", "car_horn": "street",
           "engine": "street", "siren": "street", "footsteps": "indoor", "clock_tick": "indoor",
           "vacuum_cleaner": "indoor", "washing_machine": "indoor", "keyboard_typing": "indoor",
           "door_wood_knock": "indoor", "train": "transport", "airplane": "transport", "church_bells": "street"}
# 能下载哪个用哪个（按顺序试）；字段名在代码里自动找
MUSIC_REPOS = ["lewtun/music_genres_small", "marsyas/gtzan", "sanchit-gandhi/gtzan", "lewtun/music_genres",
               "ccmusic-database/music_genre"]


def log(*a):
    print(*a, flush=True)


def http_json(url, tries=4):
    last = None
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "speech-e2e"}), timeout=60) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa
            last = e
            time.sleep(3 * (i + 1))
    raise RuntimeError(f"{url}: {last}")


def download(url, dst):
    if os.path.exists(dst) and os.path.getsize(dst) > 0:
        return dst
    os.makedirs(os.path.dirname(dst) or ".", exist_ok=True)
    tmp = dst + ".part"
    for i in range(4):
        r = subprocess.run(["curl", "-fsSL", "--retry", "5", "--retry-delay", "5", "-o", tmp, url])
        if r.returncode == 0:
            os.replace(tmp, dst)
            return dst
        time.sleep(10 * (i + 1))
    raise RuntimeError(f"下载失败 {url}")


def hf_tree(repo):
    return [f for f in http_json(f"{HF}/api/datasets/{repo}/tree/main?recursive=true") if f.get("type") == "file"]


def decode(data):
    """任意编码字节 → 16 kHz 单声道 float32（ffmpeg）"""
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", "pipe:0", "-ac", "1", "-ar", str(SR),
                        "-f", "f32le", "pipe:1"], input=data, capture_output=True)
    if r.returncode != 0:
        return None
    return np.frombuffer(r.stdout, dtype=np.float32).copy()


def decode_file(path):
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", path, "-ac", "1", "-ar", str(SR),
                        "-f", "f32le", "pipe:1"], capture_output=True)
    return np.frombuffer(r.stdout, dtype=np.float32).copy() if r.returncode == 0 else None


class Bank:
    def __init__(self, out):
        self.out = out
        self.rows = []
        self.secs = collections.Counter()
        self.n = collections.Counter()

    def full(self, cat):
        return self.secs[cat] >= PER_CAT_MAX_S

    def add(self, cat, src, x, license_, note, max_s=None):
        """x：float32 16 kHz；太安静（数字静音）的丢掉；长的切成 SEG_S 秒一段"""
        if x is None or len(x) < SR * 3:
            return 0
        rms = float(np.sqrt(np.mean(x ** 2)))
        if rms < 1e-4:
            return 0
        x = (x / (np.abs(x).max() + 1e-9) * 0.7).astype(np.float32)
        added = 0
        budget = max_s or SEG_S * 8
        for st in range(0, len(x), SEG_S * SR):
            if self.full(cat) or added >= budget:
                break
            seg = x[st:st + SEG_S * SR]
            if len(seg) < SR * 5:
                break
            self.n[(cat, src)] += 1
            rel = f"{cat}/{src}_{self.n[(cat, src)]:03d}.flac"
            os.makedirs(os.path.join(self.out, cat), exist_ok=True)
            sf.write(os.path.join(self.out, rel), seg, SR, format="FLAC", subtype="PCM_16")
            d = len(seg) / SR
            self.secs[cat] += d
            added += d
            self.rows.append(dict(cat=cat, src=src, file=rel, dur=round(d, 2), license=license_, note=note))
        return added


def demand(bank, cache):
    """DEMAND（Thiemann 等 2013，CC-BY-4.0）：18 种真实环境 16 声道录音，每种 5 分钟。philgzl/demand 是 16 kHz 单声道 ogg 转存。"""
    files = [f["path"] for f in hf_tree("philgzl/demand") if f["path"].endswith(".parquet") and "16k" in f["path"]]
    log(f"DEMAND parquet：{files}")
    import pyarrow.parquet as pq
    per_env = collections.Counter()
    for p in files:
        t = pq.read_table(download(f"{HF}/datasets/philgzl/demand/resolve/main/{p}", os.path.join(cache, "demand", os.path.basename(p))))
        for r in t.to_pylist():
            env = r["name"].split("_")[0]
            cat = DEMAND_CAT.get(env)
            ch = r["name"].rsplit("/", 1)[-1]
            # 每个环境取 2 个声道（不同麦克风位置，算两段不同录音）
            if not cat or per_env[env] >= 2 or not ch.startswith(("ch01", "ch09")):
                continue
            au = r["audio"]
            x = decode(au["bytes"] if isinstance(au, dict) else au)
            if bank.add(cat, f"demand-{env.lower()}", x, "CC-BY-4.0", f"DEMAND {env}", max_s=150):
                per_env[env] += 1
    log(f"  DEMAND 环境×段：{dict(per_env)}")


def chime3(bank, cache):
    """CHiME-3 背景噪声（CC-BY-4.0）：平板麦克风在咖啡馆/街道/步行街/公交上实录。每种取 CH1 前两场。"""
    files = [f["path"] for f in hf_tree("chimechallenge/chime3-background-noise") if f["path"].endswith(".CH1.wav")]
    per = collections.Counter()
    for p in sorted(files):
        env = p.rsplit("_", 1)[-1].split(".")[0]
        cat = CHIME_CAT.get(env)
        if not cat or per[env] >= 2:
            continue
        x = decode_file(download(f"{HF}/datasets/chimechallenge/chime3-background-noise/resolve/main/{p}",
                                 os.path.join(cache, "chime3", os.path.basename(p))))
        if x is not None:
            bank.add(cat, f"chime3-{env.lower()}", x, "CC-BY-4.0", f"CHiME-3 {env}", max_s=270)
            per[env] += 1
    log(f"  CHiME-3：{dict(per)}")


def esc50(bank, cache):
    """ESC-50（Piczak 2015，CC-BY-NC）：5 秒环境声。同类拼成 30 秒一段。"""
    import pyarrow.parquet as pq
    files = [f["path"] for f in hf_tree("ashraq/esc50") if f["path"].endswith(".parquet")]
    by = collections.defaultdict(list)
    for p in files:
        t = pq.read_table(download(f"{HF}/datasets/ashraq/esc50/resolve/main/{p}", os.path.join(cache, "esc50", os.path.basename(p))))
        cols = t.column_names
        log(f"  ESC-50 字段 {cols}")
        ccol = "category" if "category" in cols else next(c for c in cols if c in ("label", "class"))
        for r in t.to_pylist():
            c = r[ccol]
            if c in ESC_CAT:
                by[c].append(r["audio"]["bytes"])
    for c, items in by.items():
        xs = [x for x in (decode(b) for b in items) if x is not None]
        for k in range(0, len(xs), 6):
            bank.add(ESC_CAT[c], f"esc50-{c}", np.concatenate(xs[k:k + 6]), "CC-BY-NC-3.0", f"ESC-50 {c}", max_s=60)
    log(f"  ESC-50：{ {c: len(v) for c, v in by.items()} }")


def musan(bank, cache):
    """MUSAN noise（Snyder 等 2015，CC 系列）：free-sound/sound-bible 环境噪声，FluidInference 转存。随机挑 60 段进 indoor。"""
    files = [f["path"] for f in hf_tree("FluidInference/musan") if f["path"].startswith("noise/") and f["path"].endswith(".wav")]
    random.Random(SEED).shuffle(files)
    k = 0
    for p in files:
        if k >= 60 or bank.full("indoor"):
            break
        x = decode_file(download(f"{HF}/datasets/FluidInference/musan/resolve/main/{p}", os.path.join(cache, "musan", os.path.basename(p))))
        if bank.add("indoor", "musan", x, "CC (MUSAN)", f"MUSAN {p}", max_s=45):
            k += 1
    log(f"  MUSAN noise：{k} 段")


def music(bank, cache):
    import pyarrow.parquet as pq
    for repo in MUSIC_REPOS:
        try:
            files = [f["path"] for f in hf_tree(repo) if f["path"].endswith(".parquet")]
        except Exception as e:  # noqa
            log(f"  音乐 {repo} 打不开：{e}")
            continue
        if not files:
            log(f"  音乐 {repo} 没有 parquet")
            continue
        rng = random.Random(SEED)
        rng.shuffle(files)
        got = 0
        for p in files[:3]:
            try:
                t = pq.read_table(download(f"{HF}/datasets/{repo}/resolve/main/{p}", os.path.join(cache, "music", repo.replace("/", "_") + "_" + os.path.basename(p))))
            except Exception as e:  # noqa
                log(f"  {repo} {p} 读不了：{e}")
                continue
            acol = next((c for c in t.column_names if c in ("audio", "song", "wav")), None)
            if not acol:
                log(f"  {repo} 没有音频列：{t.column_names}")
                break
            rows = t.to_pylist()
            rng.shuffle(rows)
            for r in rows:
                if bank.full("music_tv") or got >= 60:
                    break
                a = r[acol]
                b = a.get("bytes") if isinstance(a, dict) else None
                if b and bank.add("music_tv", "music-" + repo.split("/")[-1], decode(b), "研究用（各曲目原许可）", repo, max_s=30):
                    got += 1
        log(f"  音乐 {repo}：{got} 段")
        if got >= 30:
            return
    log("  !! 没有拿到足够的音乐片段")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="noise")
    ap.add_argument("--cache", default="nb-cache")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    bank = Bank(a.out)
    fails = []
    for fn in (demand, chime3, musan, music, esc50):   # 长段实录优先，ESC-50 短片补缺
        try:
            log(f"== {fn.__name__}")
            fn(bank, a.cache)
        except Exception as e:  # noqa
            log(f"  !! {fn.__name__} 失败：{type(e).__name__}: {e}")
            fails.append(f"{fn.__name__}: {type(e).__name__}: {e}"[:300])
    with open(os.path.join(a.out, "manifest.jsonl"), "w", encoding="utf-8") as fo:
        for r in bank.rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")
    L = ["# 噪声 / 背景声库（noise-bank）", "", "| 类别 | 来源（段数） | 总时长（分钟） |", "|---|---|---|"]
    for cat in ("restaurant", "street", "transport", "music_tv", "wind_rain", "indoor"):
        srcs = collections.Counter(r["src"] for r in bank.rows if r["cat"] == cat)
        L.append(f"| {cat} | {'、'.join(f'{s}({n})' for s, n in sorted(srcs.items()))} | {bank.secs[cat] / 60:.1f} |")
    if fails:
        L += ["", "失败的来源：", ""] + [f"- {f}" for f in fails]
    open(os.path.join(a.out, "stats.md"), "w", encoding="utf-8").write("\n".join(L) + "\n")
    print("\n".join(L))
    miss = [c for c in ("restaurant", "street", "transport", "music_tv", "wind_rain", "indoor") if bank.secs[c] < 120]
    if miss:
        sys.exit(f"这些类别不到 2 分钟：{miss}")


if __name__ == "__main__":
    main()
