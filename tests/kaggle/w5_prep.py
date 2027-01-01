# D-012L W5（普通话耳语微调）数据准备：在 GitHub Actions 上跑（有 HF_TOKEN），产物上传成 Kaggle 私有数据集给训练笔记本用。
# 不在 Kaggle 笔记本里下 AISHELL6：那要把 HF 令牌写进笔记本代码，不安全。
#
# 做法：
#  1. 流式读 AISHELL6-Whisper train.tar.gz / valid.tar.gz（不落盘压缩包），只取 audio/ 下 wav，48k → 16k flac。
#     耳语、正常按路径里的 /whisper/ /normal/ 分；同一句话两种说法文件名相同（W1 已核对）。
#  2. 标点搬运：AISHELL6 参考没标点，App 用 SenseVoice 带标点（use_itn=True）输出，翻译靠标点断句。
#     直接用无标点参考训练 withitn 会把标点训没 → 用原版 SenseVoice 识别“正常说法”那条录音（错误率约 1.5%），
#     去掉标点后和参考一致就整句用识别结果（连数字写法），否则按字对齐只把标点搬到参考上。
#  3. 写 manifest.jsonl（key/style/spk/text_ref/text_punc/path/dur/split），音频按 ~400 MB 打成 tar 分片。
import argparse
import difflib
import io
import json
import os
import re
import sys
import tarfile
from pathlib import Path

import numpy as np
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "speech_e2e"))
import whisper_real as wr  # noqa: E402

REPO = "SMIIP-lab/AISHELL6-Whisper"
PUNC = "，。？！、；：,.?!"
MAX_S = 20.0


def load_text():
    from huggingface_hub import hf_hub_download
    text = {}
    for l in Path(hf_hub_download(REPO, "text_sentence", repo_type="dataset")).read_text(encoding="utf-8").splitlines():
        k, _, t = l.strip().partition(" ")
        if not t:
            k, _, t = l.strip().partition("\t")
        t = re.sub(r"\s+", "", t)
        if t:
            text[k.strip()] = t
    return text


def stream_tar(fn):
    import requests
    from huggingface_hub import hf_hub_url
    tok = os.environ.get("HF_TOKEN", "")
    r = requests.get(hf_hub_url(REPO, fn, repo_type="dataset"), headers={"Authorization": f"Bearer {tok}"},
                     stream=True, timeout=120)
    r.raise_for_status()
    r.raw.decode_content = True
    return tarfile.open(fileobj=r.raw, mode="r|gz")


def punc_transfer(ref, hyp):
    """hyp 带标点；返回带标点的参考"""
    bare = "".join(c for c in hyp if c not in PUNC and not c.isspace())
    if bare == ref:
        return hyp.strip(), "hyp"
    # hyp 中每个非标点字的下标 → 其后跟的标点
    after, j = {}, -1
    for c in hyp:
        if c.isspace():
            continue
        if c in PUNC:
            if j >= 0:
                after[j] = after.get(j, "") + c
        else:
            j += 1
    out = list(ref)
    ins = {}
    sm = difflib.SequenceMatcher(None, ref, bare, autojunk=False)
    for a, b, n in sm.get_matching_blocks():
        for k in range(n):
            if (b + k) in after:
                ins[a + k] = after[b + k]
    if j in after and (len(ref) - 1) not in ins:   # 句末标点
        ins[len(ref) - 1] = after[j]
    s = "".join(c + ins.get(i, "") for i, c in enumerate(out))
    return s, "transfer"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="w5data")
    ap.add_argument("--model", required=True, help="原版 SenseVoice 目录（标点搬运用）")
    ap.add_argument("--valid-max", type=int, default=800, help="valid 每种说法最多取几条")
    ap.add_argument("--train-max", type=int, default=0, help="冒烟用：train 每种说法最多取几条，0=全部")
    a = ap.parse_args()
    out = Path(a.out)
    (out / "wav").mkdir(parents=True, exist_ok=True)
    text = load_text()
    print("参考", len(text), "条", flush=True)
    rows = []
    for split, fn, cap in (("train", "train.tar.gz", a.train_max), ("valid", "valid.tar.gz", a.valid_max)):
        cnt = {"whisper": 0, "normal": 0}
        tf = stream_tar(fn)
        for m in tf:
            low = m.name.lower()
            if not m.isfile() or not low.endswith(".wav") or "/audio/" not in "/" + low:
                continue
            style = "whisper" if "/whisper/" in low else "normal" if "/normal/" in low else None
            stem = Path(m.name).stem
            if style is None or stem not in text or (cap and cnt[style] >= cap):
                if cap and all(v >= cap for v in cnt.values()):
                    break
                continue
            x, sr = sf.read(io.BytesIO(tf.extractfile(m).read()), dtype="float32")
            x = wr.to16k(x, sr)
            dur = len(x) / 16000
            if dur > MAX_S or dur < 0.8:
                continue
            spk = stem.split("_")[0]
            rel = f"wav/{split}/{style}/{stem}.flac"
            (out / rel).parent.mkdir(parents=True, exist_ok=True)
            sf.write(out / rel, np.clip(x, -1, 1), 16000, format="FLAC")
            rows.append({"key": f"{style[0]}-{stem}", "stem": stem, "style": style, "spk": spk, "split": split,
                         "text_ref": text[stem], "path": rel, "dur": round(dur, 2)})
            cnt[style] += 1
            if sum(cnt.values()) % 1000 == 0:
                print(split, cnt, flush=True)
        print(split, "完", cnt, flush=True)

    # 标点搬运：识别正常说法
    import sherpa_onnx as so
    d = Path(a.model)
    rec = so.OfflineRecognizer.from_sense_voice(model=str(next(d.glob("model*.onnx"))), tokens=str(d / "tokens.txt"),
                                                language="zh", use_itn=True, num_threads=4)
    normal = {r["stem"]: r for r in rows if r["style"] == "normal"}
    hyp = {}
    stems = list(normal)
    for i in range(0, len(stems), 32):
        ss = []
        for st in stems[i:i + 32]:
            x, _ = sf.read(out / normal[st]["path"], dtype="float32")
            s = rec.create_stream()
            s.accept_waveform(16000, x)
            ss.append((st, s))
        rec.decode_streams([s for _, s in ss])
        for st, s in ss:
            hyp[st] = s.result.text
        if i % 3200 == 0:
            print("标点搬运识别", i, "/", len(stems), flush=True)
    how = {"hyp": 0, "transfer": 0, "none": 0}
    by_text = {normal[st]["text_ref"]: h for st, h in hyp.items()}   # 耳语和正常说法文件名不同，按参考文字配
    for r in rows:
        h = hyp.get(r["stem"]) or by_text.get(r["text_ref"])
        if h:
            r["text_punc"], k = punc_transfer(r["text_ref"], h)
        else:   # 没有对应正常说法：参考末尾补句号
            r["text_punc"], k = r["text_ref"] + "。", "none"
        how[k] += 1
    print("标点来源", how, flush=True)
    with open(out / "manifest.jsonl", "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    # 打分片
    shard, size, k = None, 0, 0
    pk = Path(a.out + "_pkg")
    pk.mkdir(exist_ok=True)
    for r in rows:
        if shard is None or size > 400e6:
            if shard:
                shard.close()
            shard = tarfile.open(pk / f"w5-{k:03d}.tar", "w")
            k, size = k + 1, 0
        p = out / r["path"]
        shard.add(p, arcname=r["path"])
        size += p.stat().st_size
    if shard:
        shard.close()
    (pk / "manifest.jsonl").write_bytes((out / "manifest.jsonl").read_bytes())
    hrs = {}
    for r in rows:
        hrs[(r["split"], r["style"])] = hrs.get((r["split"], r["style"]), 0) + r["dur"] / 3600
    print("小时数", {f"{a}/{b}": round(v, 2) for (a, b), v in hrs.items()}, "分片", k, flush=True)


if __name__ == "__main__":
    main()
