"""D-010W：中→日韩泰越，不用占位符的新词，快模型前是“混写目标语言译法”还是“换成中文普通说法（plain）”，按 API 盲评逐词条定，
写 tests/bench/new_words/plain_pick.json（{词条: [目标语言…]}，build.py 合进词表 pl 字段；App NewWords.mixPh 照它换）。
依据：new-words-eval 第 6 轮（每词条第 1 句例句，两判官 + Opus 裁定，只看整句意思对不对，test-records/new-words-judge-d010w-r6/）。
规则：这一句普通说法对、混写错 → 普通说法；混写对、普通说法错 → 混写；两样都对/都错/判不出 → 按方向整体结果：
  韩、越普通说法整体明显更好（+6.5、+9.4 个百分点，区间不含 0）→ 默认普通说法；日持平、泰偏差 → 默认混写。
只凭一句定会偏乐观，所以改完用第 2 句例句（没参与挑选）复核，见交付记录 D-010W。
用法：python3 pick_plain.py <verdicts.jsonl[.gz]> [--write]
"""
import gzip
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
DEFAULT_PLAIN = {"ko", "vi"}
TGTS = {"ja", "ko", "th", "vi"}


def _ok(r, key):
    a, b, c = r["A"], r["B"], r.get("C")
    if a[key] == b[key]:
        return a[key]
    return c[key] if c else None


def load(p):
    raw = Path(p).read_bytes()
    while raw[:2] == b"\x1f\x8b":
        raw = gzip.decompress(raw)
    return [json.loads(x) for x in raw.decode("utf-8").splitlines() if x.strip()]


def pick(rows, entries):
    case2entry = {}
    for l in (ROOT / "tests/new_words/cases.jsonl").read_text(encoding="utf-8").splitlines():
        if l.strip():
            c = json.loads(l)
            case2entry[c["id"]] = c["entry"]
    seen = {}
    for r in rows:
        e, t = case2entry.get(r["id"]), r["d"].split("-")[1]
        if e is None or t not in TGTS:
            continue
        mix, pl = _ok(r, "raw_ok"), _ok(r, "list_ok")
        if pl is True and mix is False:
            seen[(e, t)] = True
        elif mix is True and pl is False:
            seen[(e, t)] = False
    out = {}
    for e in entries:
        if e["src"] != "zh" or e.get("adult") or not e.get("plain"):
            continue
        ts = [t for t in sorted(TGTS) if t in e["tr"] and t not in e.get("ph", ()) and seen.get((e["id"], t), t in DEFAULT_PLAIN)]
        if ts:
            out[e["id"]] = ts
    return out, seen


def main(argv):
    rows = load(argv[0])
    entries = json.loads((ROOT / "app/src/main/assets/lexicon/new_words.json").read_text(encoding="utf-8"))["entries"]
    out, seen = pick(rows, entries)
    n = {t: sum(t in v for v in out.values()) for t in sorted(TGTS)}
    print(f"按这句定的 {len(seen)} 个（普通说法 {sum(seen.values())}、混写 {len(seen) - sum(seen.values())}）；各语言用普通说法的词条数 {n}")
    if "--write" in argv:
        (HERE / "plain_pick.json").write_text(json.dumps(out, ensure_ascii=False, indent=0, sort_keys=True) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1:])
