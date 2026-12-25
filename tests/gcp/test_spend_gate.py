#!/usr/bin/env python3
"""花费开关的检查（不连谷歌云）"""
from spend_gate import judge

M, N = {"gh-spend-ok": "1", "gh-spend-cap": "256"}, 1_000_000
r = lambda spend, age_h=0.5, ok=True: dict(spend=spend, at=N - age_h * 3600, ok=ok)  # noqa: E731
assert not judge([r(50)], M, N)
assert judge([], M, N) and judge([r(50, 25)], M, N), "没有新读数必须拒绝"
assert judge([r(231)], M, N) and judge([r(50, ok=False)], M, N) and judge([r(50)], dict(M, **{"gh-spend-ok": "0"}), N) and judge([r(50)], {}, N)
assert judge([r(50, 3), r(240, 1)], M, N) and not judge([r(60, 1), r(50, 3)], M, N), "要看最新的读数"
print("花费开关检查通过")
