"""从 YODAS（espnet/yodas1.1，CC-BY-4.0，YouTube 人工字幕子集）按视频 id 抽出句子音频和字幕。
用法：python3 yodas_extract.py jobs.json 分片号 分片数 输出目录
jobs.json：[{"sub":"ja000","shard":"00000107","vids":["GJM7wIDQrjg",...]}, ...]
"""
import json, os, sys, tarfile, urllib.request
jobs, k, n, out = json.load(open(sys.argv[1])), int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
B = "https://huggingface.co/datasets/espnet/yodas1.1/resolve/main/data"
os.makedirs(out, exist_ok=True)
rows = []
for i, j in enumerate(jobs):
    if i % n != k:
        continue
    vids = set(j["vids"])
    text = {}
    for line in urllib.request.urlopen(f"{B}/{j['sub']}/text/{j['shard']}.txt", timeout=300).read().decode("utf-8", "ignore").splitlines():
        p = line.split(" ", 1)
        if len(p) == 2 and p[0][:11] in vids:
            text[p[0]] = p[1]
    with urllib.request.urlopen(f"{B}/{j['sub']}/audio/{j['shard']}.tar.gz", timeout=1800) as r:
        with tarfile.open(fileobj=r, mode="r|gz") as tf:
            for m in tf:
                uid = os.path.basename(m.name)[:-4]
                if m.isfile() and uid in text:
                    dst = os.path.join(out, j["sub"][:2], uid + ".wav")
                    os.makedirs(os.path.dirname(dst), exist_ok=True)
                    with open(dst, "wb") as f:
                        f.write(tf.extractfile(m).read())
                    rows.append({"uid": uid, "lang": j["sub"][:2], "vid": uid[:11], "text": text[uid], "shard": j["shard"]})
    print(j["sub"], j["shard"], len(rows))
with open(os.path.join(out, f"rows-{k}.jsonl"), "w", encoding="utf-8") as f:
    for r in rows:
        f.write(json.dumps(r, ensure_ascii=False) + "\n")
