"""真人两性播客语料：在 CI 上用 Whisper 给片段转写（核对平台字幕）或给整集前 N 分钟转写（没有字幕的节目）。

输入 jobs/*.jsonl，每行一个任务：
  {"id":..., "lang":"en", "url":"<公开音频直链>", "t0":秒, "t1":秒}           → 片段模式（clip）
  {"id":..., "lang":"ja", "url":..., "mode":"episode", "max_min":25}          → 整集前若干分钟，出带时间戳的分段
输出：结果 jsonl 用 result_pub.pem 加密（音频不上传、日志不打印内容），只有持有私钥的人能解开。
用法：python3 asr_worker.py jobs.jsonl 分片号 分片数 模型名 输出前缀
"""
import time
import json, os, subprocess, sys, tempfile, wave
import numpy as np
from faster_whisper import WhisperModel

jobs_path, shard, nshard, model_name, out = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4], sys.argv[5]
jobs = [json.loads(l) for l in open(jobs_path, encoding="utf-8") if l.strip()]
jobs = [j for i, j in enumerate(jobs) if i % nshard == shard]
m = WhisperModel(model_name, device="cpu", compute_type="int8", cpu_threads=os.cpu_count())
UA = "Mozilla/5.0 podcast-client"


def fetch(url, ss, dur, dst):
    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error", "-user_agent", UA]
    if ss:
        cmd += ["-ss", str(ss)]
    cmd += ["-i", url]
    if dur:
        cmd += ["-t", str(dur)]
    cmd += ["-ac", "1", "-ar", "16000", "-y", dst]
    return subprocess.run(cmd, capture_output=True, timeout=1800).returncode == 0


def load(p):
    w = wave.open(p)
    return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768


ok = 0
T0 = time.time()
BUDGET = float(os.environ.get('BUDGET_MIN', '270')) * 60   # 整个分片最多跑多久，超了剩下的集跳过，已有结果照样加密上传
JOB_LIMIT = float(os.environ.get('JOB_LIMIT_MIN', '75')) * 60  # 单集上限（泰语等偶尔陷入重复输出，跑几小时不结束）
with open(out + ".jsonl", "w", encoding="utf-8") as f, tempfile.TemporaryDirectory() as td:
    for j in jobs:
        wav = os.path.join(td, "a.wav")
        if time.time() - T0 > BUDGET:
            print("skip (budget)", j["id"], file=sys.stderr)
            continue
        tj = time.time()
        try:
            if j.get("mode") == "episode":
                if not fetch(j["url"], j.get("start", 0), j.get("max_min", 25) * 60, wav):
                    continue
                segs, _ = m.transcribe(load(wav), language=j["lang"], beam_size=5, vad_filter=True,
                                       word_timestamps=True, condition_on_previous_text=False,
                                       **j.get("opts", {}))  # opts：重复惩罚等，泰语防止陷入重复输出
                audio = load(wav)
                res = []
                for s in segs:
                    res.append({"t0": round(s.start, 2), "t1": round(s.end, 2), "text": s.text.strip(),
                                "words": [[round(w.start, 2), round(w.end, 2), w.word, round(w.probability, 3)] for w in (s.words or [])]})
                    if time.time() - tj > JOB_LIMIT:
                        print("cut (job limit)", j["id"], len(res), file=sys.stderr)
                        break
                if j.get("keep_audio"):  # 训练用：按分段存句子音频（随结果一起加密）
                    os.makedirs(out + "_wav", exist_ok=True)
                    for k, r in enumerate(res):
                        if 1.0 <= r["t1"] - r["t0"] <= 25:
                            seg = audio[int(max(0, r["t0"] - 0.15) * 16000):int((r["t1"] + 0.25) * 16000)]
                            r["wav"] = f"{j['id']}-{k:04d}.wav"
                            with wave.open(os.path.join(out + "_wav", r["wav"]), "wb") as wf:
                                wf.setnchannels(1); wf.setsampwidth(2); wf.setframerate(16000)
                                wf.writeframes((np.clip(seg, -1, 1) * 32767).astype(np.int16).tobytes())
                f.write(json.dumps({"id": j["id"], "segments": res}, ensure_ascii=False) + "\n")
            else:
                s0 = max(0.0, j["t0"] - 0.2)
                if not fetch(j["url"], s0, j["t1"] - j["t0"] + 0.4, wav):
                    continue
                segs, _ = m.transcribe(load(wav), language=j["lang"], beam_size=5, vad_filter=False,
                                       condition_on_previous_text=False)
                f.write(json.dumps({"id": j["id"], "hyp": " ".join(s.text.strip() for s in segs)}, ensure_ascii=False) + "\n")
            ok += 1
        except Exception as e:  # 单条失败不影响其他
            print("fail", j["id"], type(e).__name__, file=sys.stderr)
print(f"shard {shard}: {ok}/{len(jobs)} done")
# 加密：随机对称密钥加密结果，再用公钥加密对称密钥
if os.path.isdir(out + "_wav"):
    subprocess.run(f"tar cf {out}.tar {out}.jsonl {out}_wav && rm -rf {out}_wav && mv {out}.tar {out}.jsonl", shell=True, check=True)
subprocess.run(f"openssl rand -hex 32 > {out}.k && openssl enc -aes-256-cbc -pbkdf2 -salt -in {out}.jsonl -out {out}.enc -pass file:{out}.k "
               f"&& openssl pkeyutl -encrypt -pubin -inkey tests/real_pod/result_pub.pem -in {out}.k -out {out}.k.enc && rm {out}.jsonl {out}.k",
               shell=True, check=True)
