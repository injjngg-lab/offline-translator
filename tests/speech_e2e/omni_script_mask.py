"""给 Omnilingual CTC 模型加一层“只许输出某些文字”的偏置：不在允许范围的字符 logits 减 1e4。"""
import sys, unicodedata, onnx, numpy as np
from onnx import helper, numpy_helper
src, tokens, dst, allow = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4].split(",")
ids = []
for line in open(tokens, encoding="utf-8"):
    line = line.rstrip("\n")
    sym, i = line.rsplit(" ", 1) if " " in line.strip() else (" ", line.strip())
    ids.append((int(i), sym))
n = max(i for i, _ in ids) + 1
bias = np.zeros(n, np.float32)
bad = 0
for i, s in ids:
    if i <= 4 or s.startswith("<") and s.endswith(">"):
        continue
    ok = True
    for ch in s:
        if ch.isspace() or not ch.isalpha():
            continue  # 数字、标点、组合符号放行
        name = unicodedata.name(ch, "?").split()[0]
        if name not in allow:
            ok = False
    if not ok:
        bias[i] = -1e4
        bad += 1
print(f"屏蔽 {bad}/{n} 个字符")
m = onnx.load(src)
out = m.graph.output[0]
old = out.name
for node in m.graph.node:
    for k, o in enumerate(node.output):
        if o == old:
            node.output[k] = old + "_raw"
m.graph.initializer.append(numpy_helper.from_array(bias, "script_bias"))
m.graph.node.append(helper.make_node("Add", [old + "_raw", "script_bias"], [old], name="script_mask"))
onnx.save(m, dst)
