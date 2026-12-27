"""生成回声消除 Python↔Kotlin 逐点对照数据（J1，D-015）：app/src/test/resources/echo_expected.json。
EchoCancellerTest.matchesPythonMirror 用同一公式造输入，逐块核对输出能量和最后一块的样点（误差 ≤1e-6）。
改了 echo_cancel.py 或 EchoCanceller.kt 任何一边都要重跑本脚本并让单元测试通过。"""
import json
import math
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import echo_cancel as EC  # noqa: E402

N = 256 * 188   # 约 3 秒，整数块


def signals():
    # 伪随机（线性同余，Kotlin 里同样算）× 慢变包络：像一阵一阵的说话声，互相关能找出延迟
    x, ref = 12345, np.zeros(N, np.float32)
    for i in range(N):
        x = (1103515245 * x + 12345) % 2147483648
        ref[i] = np.float32((x / 2147483648.0 - 0.5) * 0.6 * (0.6 + 0.4 * math.sin(i / 800.0)))
    h = [(0, 0.5), (37, -0.2), (74, 0.1), (111, 0.05)]
    d = 1920
    mic = np.zeros(N, np.float32)
    for i in range(N):
        y = 0.0
        for k, g in h:
            j = i - d - k
            if j >= 0:
                y += g * float(ref[j])
        near = 0.05 * math.sin(0.05 * i) if i >= 2 * 16000 else 0.0
        mic[i] = np.float32(y + near)
    return mic, ref


def main():
    mic, ref = signals()
    p = EC.EchoPipeline()
    energy, last = [], None
    for i in range(0, N, EC.BLOCK):
        o = p.push(mic[i:i + EC.BLOCK], ref[i:i + EC.BLOCK]).astype(np.float64)
        energy.append(float(np.sum(o * o)))
        last = o
    out = {"blocks": len(energy), "delay": p.delay, "energy": energy, "last": [float(x) for x in last]}
    dst = Path(__file__).resolve().parents[2] / "app/src/test/resources/echo_expected.json"
    dst.write_text(json.dumps(out))
    print("delay", p.delay, "blocks", len(energy), "->", dst)


if __name__ == "__main__":
    main()
