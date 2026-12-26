"""D-007H 长段先切的模拟对比（App 切段的 Python 镜像 app_chain.vad_segments）。

把若干句录音按“一个人连着讲”拼起来（句间停 0.55 秒，中间偶尔停 1.5 秒），比较开/关长段先切时：
切成几段、每段多长、每句说完后要等多久才交出去识别翻译（= 这句所在段的终点 − 这句的终点）、录音有没有重复或丢失。

用法：python3 tests/speech_e2e/long_turn_cut_sim.py <silero_vad.onnx> <wav 目录> [句数=14]
"""
import glob
import sys
from pathlib import Path

import numpy as np
import soundfile as sf

sys.path.insert(0, str(Path(__file__).resolve().parent))
import app_chain as ac  # noqa: E402

SR = ac.SR


def main():
    vad, d = sys.argv[1], sys.argv[2]
    n = int(sys.argv[3]) if len(sys.argv) > 3 else 14
    fs = sorted(glob.glob(str(Path(d) / "**" / "*.wav"), recursive=True))[:n]
    parts, t, ends = [], 0, []
    for i, f in enumerate(fs):
        a, sr = sf.read(f, dtype="float32")
        if a.ndim > 1:
            a = a.mean(1)
        assert sr == SR, sr
        gap = 1.5 if i == n // 2 - 1 else 0.55
        t += len(a)
        ends.append(t)
        t += int(gap * SR)
        parts += [a, np.zeros(int(gap * SR), dtype=np.float32)]
    x = np.concatenate(parts)
    print(f"总长 {len(x) / SR:.1f} 秒，{len(fs)} 句")
    for lc in (False, True):
        segs = ac.vad_segments(x, vad, long_cut=lc)
        # 各段在原录音里的终点：按内容定位（段是原录音的连续切片，可能带往前补的部分）
        seg_ends, pos = [], 0
        for s in segs:
            k = len(s)
            best = None
            for st in range(pos, len(x) - k + 1, 160):
                if np.array_equal(x[st:st + k], s):
                    best = st
                    break
            if best is None:
                best = pos
            seg_ends.append(best + k)
            pos = best + k - SR   # 往前补最多 1 秒，下一段可能和上一段尾巴重叠
        waits = []
        for e in ends:
            after = [se for se in seg_ends if se >= e - SR // 10]
            waits.append(((after[0] if after else len(x)) - e) / SR)
        print(f"长段先切={'开' if lc else '关'}：{len(segs)} 段，最长 {max(len(s) for s in segs) / SR:.1f} 秒，"
              f"每句说完到交出 平均 {np.mean(waits):.1f} 秒、最长 {max(waits):.1f} 秒，交出录音合计 {sum(len(s) for s in segs) / SR:.1f} 秒")


if __name__ == "__main__":
    main()
