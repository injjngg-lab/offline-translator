"""生成 App MaskPower（asr/NoisyDenoise.kt）的对照期望值：denoise_front.mask_power 在一段固定录音上的输出（D-001DN）。
改了 mask_power 或 Kotlin 一边，都要重跑：python3 tests/speech_e2e/gen_mask_power_expected.py"""
import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import denoise_front  # noqa: E402

OUT = Path(__file__).resolve().parents[2] / "app/src/test/resources/asr/mask_power_expected.json"


def signal(n=3000):
    """确定的“话 + 噪声”：几个正弦 + 线性同余伪随机噪声（Kotlin 测试按同样的式子重算输入，不存输入）"""
    t = np.arange(n)
    s = 0.3 * np.sin(2 * np.pi * 220 * t / 16000) + 0.2 * np.sin(2 * np.pi * 1330 * t / 16000) * (t > 900)
    r, noise = 12345, np.empty(n)
    for i in range(n):
        r = (r * 1103515245 + 12345) % 2147483648
        noise[i] = r / 2147483648.0 - 0.5
    x = (s + 0.1 * noise).astype(np.float32)
    y = (0.9 * s).astype(np.float32)   # 当作“降噪后”的声音
    return x, y


def main():
    x, y = signal()
    cases = []
    for a in (0.2, 0.3, 1.0):
        z = denoise_front.mask_power(x, y, a)
        cases.append({"alpha": a, "out": [round(float(v), 6) for v in z]})
    # 调音量倍数：原样、缩小 20 倍（要放大）、放大 3 倍（峰值封顶）
    gains = [{"scale": s, "gain": round(float(denoise_front.normalize_gain(x * s)), 5)} for s in (1.0, 0.05, 3.0)]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"n": len(x), "cases": cases, "gains": gains}, ensure_ascii=False))
    print(OUT, len(x))


if __name__ == "__main__":
    main()
