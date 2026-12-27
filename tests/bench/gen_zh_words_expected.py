"""生成 app/src/test/resources/zh_words_expected.json（ZhWordsTest 用）：中文词边界判断的对照结果。
句子：说明里的例子 + 普通回归集里的中文句；位置：每句按固定步子取的 2～4 个字的片段（不只词表命中的，边界情况都比到）。
用法：python3 tests/bench/gen_zh_words_expected.py"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import zh_words as Z  # noqa: E402

TEXTS = ["我点了一个三明治", "我们都会安排好的", "合同里写了", "车在仓库里", "克里斯来了", "阿曼达说好", "安东尼奥是谁", "艾德里安是谁", "我是日本人",
         "只有一张明信片", "我去过会安", "我在快手上看到的", "我在杭州市工作", "旧金山市很贵", "你们能代订吗", "旅途平安顺利", "我想去三明",
         "诵经期间请勿拍照", "我们结伴游泳吧", "社会上拜金主义盛行", "机场有专门的网约车上车点", "这个拼单价比单买便宜好多",
         "A：你老挝语说得真好。B：OK，谢谢！", "Wi-Fi密码是8个8", "我的手指交叉着"]
for p in sorted((ROOT / "tests/general").glob("*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        if line.strip():
            c = json.loads(line)
            if c["src_lang"] == "zh":
                TEXTS.append(c["src"])
out = []
for t in dict.fromkeys(TEXTS):
    n = len(t)
    hits = [[a, a + k, Z.ok(t, a, a + k), Z.accident(t, a, a + k)] for k in (2, 3, 4) for a in range(0, n - k + 1) if n < 30 or a % 3 == 0]
    out.append({"text": t, "hits": hits})
(ROOT / "app/src/test/resources/zh_words_expected.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
print(len(out), "句", sum(len(x["hits"]) for x in out), "处")
