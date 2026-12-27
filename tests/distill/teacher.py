"""老师模型（mt_cli 跑 GGUF，和 App 同一套推理代码）把 prep.py 的分片翻出来。
  MT_TEMP=0 python3 tests/distill/teacher.py --cli build-host/mt_cli --model 7b.gguf --in shards/zh2th.jsonl --out t-zh2th.jsonl
"""
import argparse
import json
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "tests" / "speech_e2e"), str(ROOT / "tests" / "adult_dialogue")]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cli", required=True)
    ap.add_argument("--model", required=True)
    ap.add_argument("--threads", default="4")
    ap.add_argument("--in", dest="inp", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--chunk", type=int, default=50, help="每批句数（中途超时也留下已翻的）")
    a = ap.parse_args()
    from e2e_bench import run_cli
    from eval import clean
    rows = [json.loads(l) for l in open(a.inp, encoding="utf-8")]
    t0 = time.time()

    class A:
        mt_cli, model, threads = a.cli, a.model, a.threads
    with open(a.out, "w", encoding="utf-8") as fo:
        for i in range(0, len(rows), a.chunk):
            part = rows[i:i + a.chunk]
            outs = run_cli(A, [r["prompt"].replace("\n", "\\n") for r in part])
            for r, o in zip(part, outs):
                fo.write(json.dumps(dict(r, hyp=clean(o["out"]), ms=o["total_ms"]), ensure_ascii=False) + "\n")
            fo.flush()
            print(f"{i + len(part)}/{len(rows)} 句，{time.time() - t0:.0f}s", flush=True)


if __name__ == "__main__":
    main()
