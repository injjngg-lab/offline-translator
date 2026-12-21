#!/usr/bin/env python3
"""长段测试流（1–3 分钟一个人连续说话）真人录音抓取（D-016 长段线，12-21）。

用户 12-21：“同意，去补充样本，再提升，长对话通常是普通场景，广播，说明，演讲等等”；样本规模定为每种语言 × 每种场景
（长对话 conv / 广播 announce / 说明讲解 explain / 演讲 talk）各 ≥100 段、每段 1–3 分钟；“可以，重点场景是英文和中文”。
广播类真人录音找不到带转写的，用合成（longform-synth.yml，台词 scripts_longform/）；这里只管真人。

做法：每个来源给出“录音 → 分句（起止秒、说话人、文字、人工译文可有可无）”，按说话人“占着话头”切窗口：
从某句开始，同一说话人的句子一直往后接（别人插的 ≤3 秒短句如“嗯”“对”丢掉、不算打断），说够目标时长（60–180 秒里随机）
就收一段；句间停顿：有整段录音、且停顿里没有别人说话、≤2 秒的用原录音（真实呼吸/底噪），否则垫静音（0.25–1.5 秒）。
只有分句短片段没有整段录音的来源（GigaSpeech、WenetSpeech、ACL 60/60、VoxPopuli），按原时间轴停顿垫静音。

来源（探查见 discover_longform.py / longform-discover.yml）：
  en conv    SBCSAE 美式日常口语（整段录音 + STM 分句，多人）
  en talk    ACL 60/60（学术报告录音 + 10 语人工译文，含中文 → 人工参考）、VoxPopuli 欧洲议会英语发言
  en explain GigaSpeech 测试集（YouTube/播客讲解、评测、教学）
  zh conv    MagicData-RAMC 手机自由对话（整段录音 + 分句说话人）
  zh talk    AISHELL-4 会议（整段录音 + TextGrid 每人一层，取一个人连着讲的段）
  zh explain WenetSpeech test_net（网络视频/播客）
输出 out/<lang>/<scene>/manifest.jsonl：{"id","lang","scene","corpus","real":true,"wav","dur","speech_sec","rec","spk",
  "segs":[{"b","e","text","refs":{"zh"|"en":人工译文}}]}，wav 16 kHz 单声道 16-bit。

用法（CI，本地拦 huggingface.co）：python3 tests/speech_e2e/longform_fetch.py --lang en --scene talk --n 150 --out lf --cache hf-cache
"""
import argparse
import glob
import io
import json
import os
import random
import re
import subprocess
import sys
import tarfile
import urllib.parse
import wave
import zlib
from collections import defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import fetch_real as fr  # noqa: E402

SR = 16000
SEED = 20261221


def rng_for(name):
    return random.Random(SEED + zlib.crc32(name.encode()))


def decode(data):
    """任意编码字节 → float32 16 kHz 单声道（ffmpeg）"""
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", "pipe:0", "-ac", "1", "-ar", str(SR),
                        "-f", "s16le", "pipe:1"], input=data, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    if r.returncode != 0 or not r.stdout:
        return None
    return np.frombuffer(r.stdout, dtype=np.int16).astype(np.float32) / 32768


def decode_file(path, channel=0):
    r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", path, "-af", f"pan=mono|c0=c{channel}",
                        "-ar", str(SR), "-f", "s16le", "pipe:1"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    if r.returncode != 0 or not r.stdout:
        return None
    return np.frombuffer(r.stdout, dtype=np.int16).astype(np.float32) / 32768


GIGA_TAGS = {"<COMMA>": ",", "<PERIOD>": ".", "<QUESTIONMARK>": "?", "<EXCLAMATIONPOINT>": "!"}


def giga_text(t):
    if re.search(r"<(SIL|MUSIC|NOISE|OTHER)>", t):
        return ""
    for k, v in GIGA_TAGS.items():
        t = t.replace(" " + k, v).replace(k, v)
    t = fr.clean_text(t, "en")
    return re.sub(r"(^|[.?!]\s+)([a-z])", lambda m: m.group(1) + m.group(2).upper(), t)


class Seg:
    __slots__ = ("b", "e", "spk", "text", "refs", "clip")

    def __init__(self, b, e, spk, text, refs=None, clip=None):
        self.b, self.e, self.spk, self.text, self.refs, self.clip = float(b), float(e), str(spk), text, refs or {}, clip


class Writer:
    def __init__(self, out, lang, scene, n, per_rec, min_sec, max_sec):
        self.lang, self.scene, self.n, self.per_rec = lang, scene, n, per_rec
        self.min_sec, self.max_sec = min_sec, max_sec
        self.dir = Path(out) / lang / scene
        (self.dir / "wav").mkdir(parents=True, exist_ok=True)
        self.rows, self.by_corpus = [], defaultdict(int)

    def full(self):
        return len(self.rows) >= self.n

    def windows(self, corpus, rec, segs, audio=None, single_speaker=False):
        """segs：按时间排好的 Seg；audio：整段录音（None 时用每句自己的 clip）。返回收下的段数"""
        if self.full():
            return 0
        rnd = rng_for(f"{corpus}/{rec}")
        segs = [s for s in segs if s.text and s.e > s.b]
        got, i = 0, 0
        while i < len(segs) and got < self.per_rec and not self.full():
            spk = segs[i].spk
            target = rnd.uniform(self.min_sec, self.max_sec)
            keep, j, speech = [], i, 0.0
            while j < len(segs) and speech < target:
                s = segs[j]
                if single_speaker or s.spk == spk:
                    keep.append(s)
                    speech += s.e - s.b
                elif s.e - s.b > 3.0:
                    break
                j += 1
            if speech >= self.min_sec:
                self.emit(corpus, rec, keep, audio, single_speaker)
                got += 1
                i = j
            else:
                i += 1
        return got

    def emit(self, corpus, rec, keep, audio, single_speaker):
        parts, out_segs, t = [], [], 0.0
        for k, s in enumerate(keep):
            if k:
                prev = keep[k - 1]
                g = s.b - prev.e
                if audio is not None and 0 < g <= 2.0:
                    parts.append(audio[int(prev.e * SR): int(s.b * SR)])
                else:
                    parts.append(np.zeros(int(min(1.5, max(0.25, g)) * SR), dtype=np.float32))
                t += len(parts[-1]) / SR
            x = audio[int(s.b * SR): int(s.e * SR)] if audio is not None else s.clip
            if x is None or not len(x):
                continue
            parts.append(x)
            out_segs.append({"b": round(t, 2), "e": round(t + len(x) / SR, 2), "text": s.text,
                             **({"refs": s.refs} if s.refs else {})})
            t += len(x) / SR
        if not out_segs:
            return
        parts.append(np.zeros(2 * SR, dtype=np.float32))
        y = np.concatenate(parts)
        idx = self.by_corpus[corpus]
        self.by_corpus[corpus] += 1
        rid = f"lf-{self.lang}-{self.scene}-{corpus}-{idx:04d}"
        rel = f"wav/{rid}.wav"
        with wave.open(str(self.dir / rel), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes((np.clip(y, -1, 1) * 32767).astype(np.int16).tobytes())
        self.rows.append({"id": rid, "lang": self.lang, "scene": self.scene, "corpus": corpus, "real": True, "wav": rel,
                          "dur": round(len(y) / SR, 2), "speech_sec": round(sum(s["e"] - s["b"] for s in out_segs), 1),
                          "rec": rec, "spk": keep[0].spk if not single_speaker else "", "segs": out_segs})
        print(f"    {rid} {len(y) / SR:.0f}s {len(out_segs)} 句", flush=True)

    def close(self):
        with open(self.dir / "manifest.jsonl", "w") as f:
            for r in self.rows:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
        st = {"n": len(self.rows), "minutes": round(sum(r["dur"] for r in self.rows) / 60, 1),
              "by_corpus": dict(self.by_corpus), "with_human_ref": sum(1 for r in self.rows if all(s.get("refs") for s in r["segs"]))}
        json.dump(st, open(self.dir / "stats.json", "w"), ensure_ascii=False, indent=1)
        print(json.dumps({f"{self.lang}/{self.scene}": st}, ensure_ascii=False), flush=True)


def parquet_rows(repo, cfg, split, cache, cols=None, max_shards=None):
    """逐分片逐行读 HF parquet（下载完一片读完就删）"""
    import pyarrow.parquet as pq
    urls = fr.shard_urls(repo, cfg, split)
    for i, u in enumerate(urls[:max_shards] if max_shards else urls):
        p = fr.download(u, os.path.join(cache, f"{repo.replace('/', '_')}_{cfg}_{split}_{i}.parquet"))
        f = pq.ParquetFile(p)
        for rg in range(f.num_row_groups):
            for row in f.read_row_group(rg, columns=cols).to_pylist():
                yield row
        os.remove(p)


def audio_bytes(a):
    return a.get("bytes") if isinstance(a, dict) else None


# ---------------------------------------------------------------- 各来源
def src_acl6060(w, cache):
    """ACL 60/60：按 index 连续的句子是同一场报告；报告之间没有标记，用“Hi/Hello …”开场句断开"""
    for split in ("dev", "eval"):
        rows = list(parquet_rows("ymoslem/acl-6060", "default", split, cache))
        rows.sort(key=lambda r: int(r["index"]))
        talks, cur = [], []
        for r in rows:
            if cur and re.match(r"(?i)^(hi|hello|good (morning|afternoon)|welcome)\b", r["text_en"].strip()):
                talks.append(cur)
                cur = []
            cur.append(r)
        talks.append(cur)
        for ti, talk in enumerate(talks):
            segs, t = [], 0.0
            for r in talk:
                x = decode(audio_bytes(r["audio"]) or b"")
                if x is None:
                    continue
                segs.append(Seg(t, t + len(x) / SR, "A", r["text_en"].strip(), {"zh": r["text_zh"].strip()}, clip=x))
                t += len(x) / SR + 0.6
            w.windows("acl6060", f"{split}-{ti}", segs, single_speaker=True)


def src_voxpopuli(w, cache):
    """VoxPopuli 英语：audio_id = <会议>_<开始时刻>_<序号>，同一发言按序号接；只用人工核过的转写"""
    by = defaultdict(list)
    for split in ("test", "validation"):
        for r in parquet_rows("facebook/voxpopuli", "en", split, cache):
            aid = str(r.get("audio_id", ""))
            m = re.match(r"(.+)_(\d+)$", aid)
            t = fr.clean_text(r.get("raw_text") or r.get("normalized_text") or "", "en")
            if not m or not fr.text_ok(t, "en") or r.get("is_gold_transcript") is False:
                continue
            x = decode(audio_bytes(r["audio"]) or b"")
            if x is None:
                continue
            by[m.group(1)].append((int(m.group(2)), t, x, str(r.get("speaker_id", ""))))
    for rec, lst in sorted(by.items()):
        lst.sort()
        segs, t = [], 0.0
        for _, txt, x, spk in lst:
            segs.append(Seg(t, t + len(x) / SR, spk, txt, clip=x))
            t += len(x) / SR + 0.5
        w.windows("voxpopuli", rec, segs)
        if w.full():
            return


def src_gigaspeech(w, cache):
    """GigaSpeech 测试集（YouTube/播客），同一 audio_id 按 begin_time 接；没有说话人标注，当一个人"""
    by = defaultdict(list)
    for r in parquet_rows("fixie-ai/gigaspeech", "xl", "test", cache, max_shards=40):
        t = giga_text(str(r.get("text", "")))
        if not fr.text_ok(t, "en"):
            continue
        x = decode(audio_bytes(r["audio"]) or b"")
        if x is None:
            continue
        by[str(r["audio_id"])].append(Seg(r["begin_time"], float(r["begin_time"]) + len(x) / SR, "A", t, clip=x))
        if sum(len(v) for v in by.values()) > 40000:
            break
    keys = sorted(by)
    rng_for("giga").shuffle(keys)
    for k in keys:
        w.windows("gigaspeech", k, sorted(by[k], key=lambda s: s.b), single_speaker=True)
        if w.full():
            return


def src_wenet(w, cache, split="test_net"):
    by = defaultdict(list)
    for r in parquet_rows("TwinkStart/WenetSpeech", "default", split, cache):
        m = re.match(r"(.+)_S\d+$", str(r["sid"]))
        t = fr.clean_text(str(r.get("text", "")), "zh")
        if not m or not fr.text_ok(t, "zh"):
            continue
        x = decode(audio_bytes(r["audio"]) or b"")
        if x is None:
            continue
        by[m.group(1)].append(Seg(r["begin_time"], float(r["begin_time"]) + len(x) / SR, "A", t, clip=x))
    keys = sorted(by)
    rng_for("wenet" + split).shuffle(keys)
    for k in keys:
        w.windows(f"wenet_{split.split('_')[1]}", k, sorted(by[k], key=lambda s: s.b), single_speaker=True)
        if w.full():
            return


def src_sbcsae(w, cache):
    s = dict(stm_git="https://github.com/mmaciej2/sbcsae_preparation", stm_dir="ASR")
    gdir = os.path.join(cache, "sbcsae_stm")
    if not os.path.isdir(gdir):
        subprocess.run(["git", "clone", "--depth", "1", s["stm_git"], gdir], check=True)
    segs = defaultdict(list)
    # 仓库里 ASR/ 下有同一份转写的三个版本（aligned_for_asr / aligned_for_diar / original，时间略有不同），
    # 全读会把每句音频切 3 遍（12-21 首次全量发现：英语长对话 61% 的句子连着重复）→ 只读 aligned_for_asr
    for fn in glob.glob(os.path.join(gdir, s["stm_dir"], "**", "aligned_for_asr.stm"), recursive=True):
        for line in open(fn, encoding="utf-8", errors="replace"):
            parts = line.split(None, 5)
            if line.startswith(";;") or len(parts) < 6:
                continue
            rec, _ch, spk, b, e, rest = parts
            rest = re.sub(r"^<[^>]*>\s*", "", rest.strip())
            bad = bool(re.search(r"<UNK>|<L2|#", rest))
            t = fr.clean_text(re.sub(r"<[A-Z]+>", " ", rest).replace("~", "").replace("$", ""), "en")
            try:
                b, e = float(b), float(e)
            except ValueError:
                continue
            # 听不清的句子也要占着时间轴（别人插话的判断要用），文字留空、不进窗口
            segs[os.path.splitext(os.path.basename(rec))[0]].append(Seg(b, e, spk, "" if bad else t))
    print(f"  SBCSAE STM：{len(segs)} 段录音", flush=True)
    for row in parquet_rows("dklement/SBCSAE", "default", "test", cache):
        a = row.get("audio") or {}
        cands = [str(v) for k, v in row.items() if k != "audio" and isinstance(v, str)]
        if isinstance(a, dict) and a.get("path"):
            cands.append(os.path.splitext(os.path.basename(a["path"]))[0])
        key = next((c for c in cands if c in segs), None) or next((k for k in segs for c in cands if k.lower() in c.lower()), None)
        if not key:
            continue
        x = decode(audio_bytes(a) or b"")
        if x is None:
            continue
        lst = sorted(segs[key], key=lambda s: s.b)
        # 句子之间的说话人连续性：空文字的句子（听不清）若是同一人，留着当停顿；窗口里不输出它
        w.windows("sbcsae", key, [s for s in lst if s.text or True], audio=x)
        if w.full():
            return


def ramc_lines(body):
    """RAMC 转写行：[起,止]<TAB>说话人<TAB>性别,口音<TAB>文字（分隔可能是 TAB 也可能是空格）"""
    segs = []
    for line in body.splitlines():
        m = re.match(r"\s*\[([\d.]+),\s*([\d.]+)\]\s+(\S+)\s+(\S+)\s+(.*)$", line)
        if not m:
            continue
        t = fr.clean_text(m[5], "zh")
        ok = "爱数智慧" not in t and fr.text_ok(t, "zh")
        segs.append(Seg(m[1], m[2], m[3], t if ok else ""))
    return segs


def src_ramc(w, cache):
    """MagicData-RAMC 测试集整包：test/txt/*.txt 转写在前、test/wav/*.wav 在后（tar 流式读）"""
    repo = "EaseZh/magicdata_ramc"
    tar_path = fr.download(f"{fr.HF}/datasets/{repo}/resolve/main/test.tar.gz", os.path.join(cache, "ramc_test.tar.gz"))
    txt, shown = {}, 0
    with tarfile.open(tar_path, "r|gz") as tf:
        for m in tf:
            if not m.isfile():
                continue
            key = os.path.splitext(os.path.basename(m.name))[0]
            if m.name.endswith(".txt"):
                body = tf.extractfile(m).read().decode("utf-8", "replace")
                txt[key] = ramc_lines(body)
                if shown < 1:
                    print("   转写样例", repr(body[:300]), "→", len(txt[key]), "句", flush=True)
                    shown += 1
                continue
            if not m.name.endswith(".wav") or not txt.get(key):
                continue
            x = decode(tf.extractfile(m).read())
            if x is None:
                continue
            segs = sorted(txt[key], key=lambda s: s.b)
            got = w.windows("ramc", key, segs, audio=x)
            print(f"   {key}: {len(x) / SR:.0f}s {len(segs)} 句 说话人 {sorted(set(s.spk for s in segs))[:4]} → {got} 段", flush=True)
            if w.full():
                break


def textgrid(path):
    """Praat TextGrid（长格式）→ [(层名, 起, 止, 文字)]"""
    out, tier = [], None
    xmin = xmax = None
    for line in open(path, encoding="utf-8", errors="replace"):
        s = line.strip()
        m = re.match(r'name = "(.*)"', s)
        if m:
            tier = m.group(1)
            continue
        m = re.match(r"xmin = ([\d.]+)", s)
        if m:
            xmin = float(m.group(1))
            continue
        m = re.match(r"xmax = ([\d.]+)", s)
        if m:
            xmax = float(m.group(1))
            continue
        m = re.match(r'text = "(.*)"', s)
        if m and tier is not None and xmin is not None:
            out.append((tier, xmin, xmax, m.group(1)))
    return out


def src_aishell4(w, cache):
    repo = "AISHELL/AISHELL-4"
    files = fr.http_json(f"{fr.HF}/api/datasets/{repo}/tree/main?recursive=true&expand=false")
    paths = [f["path"] for f in files if f.get("type") == "file"]
    tgs = {os.path.splitext(os.path.basename(p))[0]: p for p in paths if p.endswith(".TextGrid")}
    flacs = {os.path.splitext(os.path.basename(p))[0]: p for p in paths if p.endswith(".flac")}
    keys = sorted(k for k in tgs if k in flacs)
    keys.sort(key=lambda k: (0 if "test" in tgs[k].lower() else 1, k))   # 测试集优先
    print(f"  AISHELL-4：{len(keys)} 场会议（TextGrid+flac 对上）", flush=True)
    for k in keys:
        tg = fr.download(f"{fr.HF}/datasets/{repo}/resolve/main/{urllib.parse.quote(tgs[k])}", os.path.join(cache, k + ".TextGrid"))
        segs = []
        for tier, b, e, t in textgrid(tg):
            t = fr.clean_text(t, "zh")
            segs.append(Seg(b, e, tier, t if fr.text_ok(t, "zh") else ""))
        fl = fr.download(f"{fr.HF}/datasets/{repo}/resolve/main/{urllib.parse.quote(flacs[k])}", os.path.join(cache, k + ".flac"))
        x = decode_file(fl, 0)
        os.remove(fl)
        if x is None:
            continue
        w.windows("aishell4", k, sorted(segs, key=lambda s: s.b), audio=x)
        if w.full():
            return


SOURCES = {
    ("en", "conv"): [src_sbcsae],
    ("en", "talk"): [src_acl6060, src_voxpopuli],
    ("en", "explain"): [src_gigaspeech],
    ("zh", "conv"): [src_ramc],
    ("zh", "talk"): [src_aishell4],
    ("zh", "explain"): [src_wenet],
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--scene", required=True)
    ap.add_argument("--n", type=int, default=150)
    ap.add_argument("--per-rec", type=int, default=4, help="每段录音最多切几段（多覆盖说话人）")
    ap.add_argument("--min-sec", type=float, help="一段至少说多少秒（默认 60；中文对话 30：RAMC 两人来回快，一个人连说 ≥60 秒的很少，实测 43 段对话摘录里 ≥30 秒的 19 段、≥60 秒 1 段）")
    ap.add_argument("--max-sec", type=float, default=180)
    ap.add_argument("--out", default="lf")
    ap.add_argument("--cache", default="hf-cache")
    a = ap.parse_args()
    os.makedirs(a.cache, exist_ok=True)
    min_sec = a.min_sec or (30 if (a.lang, a.scene) == ("zh", "conv") else 60)
    w = Writer(a.out, a.lang, a.scene, a.n, a.per_rec, min_sec, a.max_sec)
    errs = {}
    for f in SOURCES[(a.lang, a.scene)]:
        if w.full():
            break
        try:
            f(w, a.cache)
        except Exception as e:  # noqa
            import traceback
            traceback.print_exc()
            errs[f.__name__] = f"{type(e).__name__}: {e}"[:300]
    w.close()
    if errs:
        print("错误：", json.dumps(errs, ensure_ascii=False))
    if not w.rows:
        sys.exit(1)


if __name__ == "__main__":
    main()
