"""生成 app/src/test/resources/speaker_gender_expected.json：speaker_gender.apply 的输入/输出，
App 的 SpeakerGenderTest 逐条核对 mt/SpeakerGender.kt 和 Python 一致。改了规则就重跑：
    python3 tests/bench/gen_speaker_gender_expected.py
句子：自然对话集中→泰、中→越的快模型和混元译文（test-records/natural-context/context-turns-big）+ 下面手写的边界句。
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import speaker_gender  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
HAND = [
    ("th", "ไม่ใช่ร้านนั้นหรอกครับ", "不是那家"),
    ("th", "ผมยาวมากครับ", "我头发很长"),
    ("th", "ผมจะไปตัดผมครับ", "我要去剪头"),
    ("th", "ผมจะไปตัดผมพรุ่งนี้ครับ", "我明天去理发"),
    ("th", "ผมจะไปด้วยครับ", "我也去"),
    ("th", "คุณจะไปไหมครับ", "你去吗"),
    ("th", "รอสักครู่นะครับ", "等一下"),
    ("th", "ใช่ค่ะ ผมนัดไว้สิบโมง แล้วคุณล่ะคะ?", "对，我约的十点，你呢？"),
    ("th", "คะแนนของฉันดีค่ะ", "我的分数很好"),
    ("th", "ดิฉันเข้าใจแล้วค่ะ", "我明白了"),
    ("th", "ได้ครับผม", "好的"),
    ("vi", "Anh có việc gì à?", "你有事啊？"),
    ("vi", "Anh đang nói về bình nước nóng à?", "您是说热水器？"),
    ("vi", "Tôi đã cho chị Wang mượn nó rồi.", "我借给她了"),
    ("vi", "có vẻ như anh ấy có hai chiếc.", "你问问他"),
    ("vi", "Còn muốn nghĩ gì nữa, các chị ơi, bạn trả lời đi.", "你快回"),
    ("vi", "Chị sẽ giúp em.", "我来吧"),
    ("vi", "Anh trai tôi ở đây.", "我哥在这"),
    ("vi", "Anh ta không đến, chị đi trước đi.", "你先走"),
]
GENDERS = [("m", "f"), ("f", "m"), ("m", ""), ("", "f"), ("", "")]


def main():
    cases = [{"to": t, "text": x, "src": s} for t, x, s in HAND]
    seen = set()
    for m in ("vnx", "hy"):
        p = os.path.join(ROOT, "test-records/natural-context/context-turns-big", m, "hyp.jsonl")
        for line in open(p, encoding="utf-8"):
            r = json.loads(line)
            if r["s"] != "zh" or r["t"] not in ("th", "vi"):
                continue
            hyp = r["hyp"].get("2") or next(iter(r["hyp"].values()))
            if (r["t"], hyp) in seen:
                continue
            seen.add((r["t"], hyp))
            cases.append({"to": r["t"], "text": hyp, "src": r["src"]})
    out = []
    for c in cases:
        for me, other in GENDERS:
            out.append(dict(c, me=me, other=other, out=speaker_gender.apply(c["text"], c["src"], "zh", c["to"], me, other)))
    dst = os.path.join(ROOT, "app/src/test/resources/speaker_gender_expected.json")
    with open(dst, "w", encoding="utf-8") as f:
        json.dump({"apply": out}, f, ensure_ascii=False, indent=0)
        f.write("\n")
    changed = sum(1 for o in out if o["out"] != o["text"])
    print(f"{len(out)} 条（{len(cases)} 句 × {len(GENDERS)} 种性别组合），改了 {changed} 条 → {os.path.relpath(dst, ROOT)}")


if __name__ == "__main__":
    main()
