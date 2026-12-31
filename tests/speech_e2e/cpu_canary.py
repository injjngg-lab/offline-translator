"""开跑前自检：这台云端机器上识别模型认得对不对。

12-29 发现：同一份普通话 int8 模型（小米特大、Qwen3-ASR），在一部分云端机器上整句只出 “because”，
另一部分机器正常（云端运行 52493383461 的 3 片里 2 片坏、52510663537/52510666568 的 4 片里 3 片坏），
SenseVoice 不受影响。手机（arm）上没有这个问题。为了不让坏机器白跑几个小时、产出作废的数字，
开跑前拿真人录音前几句认一遍：错误率超过门槛就打印处理器信息并失败退出（可以只重跑失败的那片）。

用法：python3 tests/speech_e2e/cpu_canary.py --lang zh --data data --models models [--tiers standard,high] [--n 8] [--max-err 0.5]
"""
import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import app_chain as ac  # noqa: E402
import e2e_bench as eb  # noqa: E402


def cpu_info():
    flags, name = set(), ""
    try:
        for ln in open("/proc/cpuinfo", encoding="utf-8"):
            if ln.startswith("model name") and not name:
                name = ln.split(":", 1)[1].strip()
            if ln.startswith("flags") and not flags:
                flags = set(ln.split(":", 1)[1].split())
    except OSError:
        pass
    keep = [f for f in ("avx2", "avx512f", "avx512_vnni", "avx_vnni", "amx_int8") if f in flags]
    return name, keep


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--lang", required=True)
    ap.add_argument("--data", default="data")
    ap.add_argument("--models", default="models")
    ap.add_argument("--tiers", default="standard,high")
    ap.add_argument("--n", type=int, default=8)
    ap.add_argument("--max-err", type=float, default=0.5)
    a = ap.parse_args()
    name, flags = cpu_info()
    print(f"处理器：{name}；指令集：{' '.join(flags) or '（读不到）'}", flush=True)
    items = [it for it in eb.load_items(Path(a.data), a.lang) if it["source"] == "real" and it.get("text")][: a.n]
    if not items:
        print("没有真人录音，跳过自检")
        return 0
    wavs = [eb.read_wav(it["wav_path"]) for it in items]
    bad = []
    for tier in filter(None, a.tiers.split(",")):
        pack = ac.pack_for(a.lang, tier)
        d = Path(a.models) / pack
        if not d.exists():
            continue
        rec = ac.build_recognizer(d, a.lang, 4)
        err = ref = 0
        for it, w in zip(items, wavs):
            r = eb.norm_tokens(it["text"], a.lang)
            h = eb.norm_tokens(ac.decode(rec, w)[0], a.lang)
            e = sum(eb.edit_ops(r, h))
            err, ref = err + e, ref + len(r)
        rate = err / max(1, ref)
        print(f"自检 {a.lang}/{tier}（{pack}）：前 {len(items)} 句真人录音错误率 {100 * rate:.1f}%", flush=True)
        if rate > a.max_err:
            bad.append((tier, pack, rate))
        del rec
    if bad:
        for tier, pack, rate in bad:
            print(f"::error::{pack} 在这台机器上认不对（{100 * rate:.0f}%），这一片的结果会作废，先停下；只重跑这一片即可（多半换到别的机器）")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
