"""重新生成 App 单元测试用的场景术语期望值 app/src/test/resources/scene_terms_expected.json。
句子：普通对话回归集 tests/general 全部 + 成人对话开发集每个方向前 6 句（用来证明成人句不触发）+ 几条边界句。
Kotlin SceneTerms.lookup / merge 必须逐句一致（SceneTermsTest）。用法：python3 tests/bench/gen_scene_terms_expected.py
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import adult_lexicon as a  # noqa: E402
import scene_terms as s  # noqa: E402

items = []
for p in sorted((ROOT / "tests/general").glob("*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        if line.strip():
            c = json.loads(line)
            items.append((c["src"], c["src_lang"], c["tgt_lang"]))
per = {}
for p in sorted((ROOT / "tests/adult_dialogue").glob("cases_*.jsonl")):
    for line in p.read_text(encoding="utf-8").splitlines():
        c = json.loads(line)
        k = (c["src_lang"], c["tgt_lang"])
        if per.get(k, 0) < 6:
            per[k] = per.get(k, 0) + 1
            items.append((c["src"], *k))
items += [
    ("The garden gate is open, come in.", "en", "zh"),          # 没有机场场景：gate 不触发
    ("We lost the connection, can you hear me?", "en", "zh"),   # 网络断线：不触发
    ("Gate B12 is closing, final call for flight 88.", "en", "ja"),
    ("Show your boarding pass and photo ID at gate 7.", "en", "ko"),
    ("Is there a standby list for the next flight?", "en", "zh"),
]
# N1：快速档译完核对（missing）用的几句译文：给了 out 就核对这一句，没给就拿空译文核对（命中的全算少了）
probes = {
    ("Gate B12 is closing, final call for flight 88.", "en", "ja"): "B12搭乗口はまもなく締め切ります。",
    ("Show your boarding pass and photo ID at gate 7.", "en", "ko"): "7번 게이트에서 탑승권을 보여주세요.",
}
items += [
    ("Even though I already have both boarding passes?", "en", "zh", "即使我已经拿到了两张登机证?"),
    ("Keep both passes handy. If your connection is under 45 minutes, check in with the transfer desk before you join the security line.", "en", "zh",
     "请随身携带两张登机卡。如果您的转机时间在45分钟以内，请先与中转柜台联系。"),
    ("My app says gate 13, the screen says 30. Which flight do I trust?", "en", "zh", "我的应用程序显示的是13号门，屏幕上显示的是30号。"),
    ("Please have your photo ID ready at the gate for your flight.", "en", "zh", "请在登机口准备好带照片的身份证明。"),
]
out = []
for it in items:
    text, src, tgt = it[:3]
    probe = it[3] if len(it) > 3 else probes.get((text, src, tgt), "")
    out.append({"text": text, "src": src, "tgt": tgt,
                "scene": [list(x) for x in s.lookup(text, src, tgt)],
                "merged": [list(x) for x in s.merge(a.glossary(text, src, tgt), text, src, tgt, 6)],
                "mix": s.mix(text, src, tgt), "probe": probe, "missing": s.missing(probe, text, src, tgt)})
(ROOT / "app/src/test/resources/scene_terms_expected.json").write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print(f"{len(out)} 句，命中场景术语 {sum(1 for o in out if o['scene'])} 句")
