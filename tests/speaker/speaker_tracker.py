#!/usr/bin/env python3
"""旁听模式“区分说话人”的在线分人规则（Python 对照实现 ↔ App core/SpeakerTracker.kt，G-mirror）。

D-016S 实测选定（tests/speaker/reports/speaker-2026-12-20.md）：
- 声纹模型 3D-Speaker CAM++ 中英 advanced（28 MB），每段（App 切出的一句）算一个声纹，先归一化；
- 每个人的“中心”= 归给他的各段声纹 × min(时长, 4 秒) 的和，比较时归一化后算余弦；
- 和最像的人相似度 ≥ 0.525，或这段不到 1 秒（太短的声纹不可靠，不新开人），或人数已到上限，就归给最像的人；否则新开一个人；
- 人数上限默认 3（实测“最多 3 人”比不限少错约四分之一，1945 句真人对话 8.2% → 6.3%）。
App 里一段被并进上一个气泡时，用气泡的 id 提交，声纹累加在同一个人身上；用户长按改说话人时，把这条的贡献挪到新的人。

用法：
  python3 tests/speaker/speaker_tracker.py eval <声纹缓存.pkl>          # 用 spk_a2 缓存的声纹在 1945 句上复算分错率
  python3 tests/speaker/speaker_tracker.py gen-expected <声纹缓存.pkl>  # 生成 app/src/test/resources/speaker_tracker_expected.json
  python3 tests/speaker/speaker_tracker.py add-merge <expected.json>     # 只给已有的 expected 补并句判断
"""
import json
import math
import sys
from pathlib import Path

THRESHOLD = 0.525
MIN_NEW_SECONDS = 1.0
WEIGHT_CAP_SECONDS = 4.0
DEFAULT_MAX_SPEAKERS = 3
# 并句门槛（D-044L）：分成另一个人、但和上一个气泡那个人相似度 ≥ 0.4 时照样并（只管并不并，编号照旧）
KEEP_MERGE = 0.4


def _norm(v):
    n = math.sqrt(sum(x * x for x in v))
    return [x / n for x in v] if n > 0 else list(v)


class SpeakerTracker:
    def __init__(self, max_speakers=DEFAULT_MAX_SPEAKERS):
        self.max_speakers = max_speakers
        self.sums = []        # 每个人的加权声纹和
        self.contrib = {}     # 消息 id -> (人, 加权声纹)

    def classify(self, emb, dur):
        """返回 (人编号 从 0 起, 和这个人的相似度 或 None 表示新开)"""
        e = _norm(emb)
        if not self.sums:
            return 0, None
        scores = [sum(a * b for a, b in zip(e, _norm(c))) for c in self.sums]
        best = max(range(len(scores)), key=lambda i: scores[i])
        if scores[best] >= THRESHOLD or dur < MIN_NEW_SECONDS or len(self.sums) >= self.max_speakers:
            return best, scores[best]
        return len(self.sums), None

    def similarity(self, emb, label):
        """这段声纹和 label 这个人的中心有多像（余弦）；还没有这个人时 None"""
        if label >= len(self.sums):
            return None
        return sum(a * b for a, b in zip(_norm(emb), _norm(self.sums[label])))

    def keep_merge(self, emb, prev_label, label):
        """App 并句判断（ConversationController.takeMergeable）：同一个人，或和上一个气泡的人相似度够高"""
        if prev_label is None or label is None or prev_label == label:
            return True
        s = self.similarity(emb, prev_label)
        return s is not None and s >= KEEP_MERGE

    def commit(self, msg_id, label, emb, dur):
        e = _norm(emb)
        w = min(dur, WEIGHT_CAP_SECONDS)
        v = [x * w for x in e]
        while len(self.sums) <= label:
            self.sums.append([0.0] * len(v))
        self.sums[label] = [a + b for a, b in zip(self.sums[label], v)]
        old = self.contrib.get(msg_id)
        if old is not None and old[0] == label:
            v = [a + b for a, b in zip(old[1], v)]
        elif old is not None:   # 同一条换了人（不会发生：并句只在同一人时）——旧贡献挪走
            self._sub(old[0], old[1])
        self.contrib[msg_id] = (label, v)
        return label

    def relabel(self, msg_id, label):
        old = self.contrib.get(msg_id)
        if old is None or old[0] == label:
            return
        self._sub(old[0], old[1])
        while len(self.sums) <= label:
            self.sums.append([0.0] * len(old[1]))
        self.sums[label] = [a + b for a, b in zip(self.sums[label], old[1])]
        self.contrib[msg_id] = (label, old[1])

    def _sub(self, label, v):
        self.sums[label] = [a - b for a, b in zip(self.sums[label], v)]

    def count(self):
        return len(self.sums)


def run_session(embs, durs, max_speakers=DEFAULT_MAX_SPEAKERS):
    t = SpeakerTracker(max_speakers)
    out = []
    for i, (e, d) in enumerate(zip(embs, durs)):
        label, _ = t.classify(e, d)
        out.append(t.commit(i, label, e, d))
    return out


def merge_decisions(embs, durs, max_speakers=DEFAULT_MAX_SPEAKERS):
    """逐段：分给谁、和上一段那个人的相似度（保留 4 位）、App 会不会并进上一段（keep_merge）"""
    t = SpeakerTracker(max_speakers)
    out = []
    prev = None
    for i, (e, d) in enumerate(zip(embs, durs)):
        label, _ = t.classify(e, d)
        keep = t.keep_merge(e, prev, label)
        out.append(keep)
        prev = t.commit(i, label, e, d)
    return out


def add_merge(path):
    """给已有的 speaker_tracker_expected.json 补上并句判断（不用重算声纹）"""
    p = Path(path)
    out = json.loads(p.read_text())
    out["keep_merge"] = KEEP_MERGE
    for c in out["cases"]:
        c["merge"] = merge_decisions(c["embs"], c["durs"])
    p.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")))
    print(p, sum(not x for c in out["cases"] for x in c["merge"]), "处不并")


def _load(pkl):
    import pickle
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from spk_a import sessions
    return sessions(), pickle.load(open(pkl, "rb"))


def main():
    cmd, pkl = sys.argv[1], sys.argv[2]
    if cmd == "add-merge":
        return add_merge(pkl)
    S, E = _load(pkl)
    if cmd == "eval":
        from spk_a import err
        n = e = 0
        by = {}
        for k, v in sorted(S.items()):
            tr = [r["spk"] for r in v]
            pr = run_session([list(map(float, E[r["wav"]])) for r in v], [r["dur"] for r in v])
            er = err(tr, pr)
            n += len(v); e += er * len(v)
            a = by.setdefault(k[0], [0, 0]); a[0] += er * len(v); a[1] += len(v)
        print(json.dumps({"all": round(100 * e / n, 2), **{l: round(100 * x / y, 1) for l, (x, y) in by.items()}}, ensure_ascii=False))
    elif cmd == "gen-expected":
        # 挑 6 段对话（中/英/印地各 2 段，含 3 人的英语）+ 一段“改说话人”的操作，Kotlin 单元测试逐条核对
        picked = []
        for lang in ("zh", "en", "hi"):
            ks = [k for k in sorted(S) if k[0] == lang]
            if lang == "en":
                ks = sorted(ks, key=lambda k: -len({r["spk"] for r in S[k]}))
            picked += ks[:2]
        cases = []
        for k in picked:
            v = S[k][:30]
            embs = [[round(float(x), 5) for x in E[r["wav"]]] for r in v]
            durs = [round(float(r["dur"]), 2) for r in v]
            cases.append({"dlg": "|".join(k), "durs": durs, "embs": embs, "labels": run_session(embs, durs),
                          "merge": merge_decisions(embs, durs)})
        # 改说话人：第一段对话跑完后把第 0 条改成 1 号，再分类最后一条
        c = cases[0]
        t = SpeakerTracker()
        for i, (e, d) in enumerate(zip(c["embs"], c["durs"])):
            lab, _ = t.classify(e, d); t.commit(i, lab, e, d)
        t.relabel(0, 1)
        after = [t.classify(e, d)[0] for e, d in zip(c["embs"], c["durs"])]
        out = {"threshold": THRESHOLD, "min_new_seconds": MIN_NEW_SECONDS, "weight_cap_seconds": WEIGHT_CAP_SECONDS,
               "max_speakers": DEFAULT_MAX_SPEAKERS, "keep_merge": KEEP_MERGE, "cases": cases, "relabel_case": 0, "relabel_after": after}
        p = Path(__file__).resolve().parents[2] / "app/src/test/resources/speaker_tracker_expected.json"
        p.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")))
        print(p, sum(len(c["labels"]) for c in cases), "条")


if __name__ == "__main__":
    main()
