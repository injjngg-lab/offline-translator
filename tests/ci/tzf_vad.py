#!/usr/bin/env python3
"""给 TinyASR 模型文件（.tzf）写入说话检测门槛 vad_on / vad_off（TZF7 自带的可选设置，见 tinyasr src/model.rs vad_thresholds）。

D-001Y：TinyASR 识别前会用自带的 Silero 再判一次有没有人说话，默认 0.5 / 0.35，耳语和嘈杂录音常被整段判成没人说话、一个字不出；
App 自己已经做过说话检测，这里把门槛放低。文件里的权重按 4 字节对齐存放，插入的字节数必须是 4 的倍数（用尾随 0 补）。

用法：python3 tests/ci/tzf_vad.py 模型.tzf 输出.tzf 0.2 0.1
"""
import struct
import sys


def patch(b: bytes, on: str, off: str) -> bytes:
    assert b[:4] == b"TZF7", "只支持 TZF7"
    p = 4

    def u32():
        nonlocal p
        v = struct.unpack_from("<I", b, p)[0]
        p += 4
        return v

    def s():
        nonlocal p
        n = struct.unpack_from("<H", b, p)[0]
        v = b[p + 2:p + 2 + n]
        p += 2 + n
        return v
    for _ in range(u32()):
        s()
        p += 4
    at = p
    n = u32()
    keys = {}
    for _ in range(n):
        k = s()
        keys[k] = s()
    assert b"vad_on" not in keys and b"vad_off" not in keys, f"已经有门槛：{keys}"

    def e(k, v):
        return struct.pack("<H", len(k)) + k + struct.pack("<H", len(v)) + v
    on_, off_ = on.encode(), off.encode()
    while (len(e(b"vad_on", on_)) + len(e(b"vad_off", off_))) % 4:
        off_ += b"0"
    return b[:at] + struct.pack("<I", n + 2) + e(b"vad_on", on_) + e(b"vad_off", off_) + b[at + 4:]


if __name__ == "__main__":
    src, dst, on, off = sys.argv[1:5]
    out = patch(open(src, "rb").read(), on, off)
    open(dst, "wb").write(out)
    print(dst, "vad_on", on, "vad_off", off, len(out))
