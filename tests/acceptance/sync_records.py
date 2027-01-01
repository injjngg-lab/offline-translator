#!/usr/bin/env python3
"""把云端测试记录（各 release 里的报告、汇总、逐条结果）存进仓库 test-records/，并生成索引。

用户 12-17 15:04：“所有测试记录都记录下来，也放到github”。
以前报告只在 release 里，而且同名文件（如 hims-asr-detail.jsonl）每跑一次就被覆盖，旧结果没了。
这个脚本每次运行：
  - 列出指定 release 的文本类附件（.md .json .jsonl .txt .csv .tsv）；
  - 新的或有更新的就下载：.md/.json 原样存，.jsonl 等逐条大文件存成 .gz；
  - 同名文件被覆盖过（更新时间变了）时，旧版本改名为 <名字>@<旧更新时间> 保留，不丢；
  - 写 test-records/INDEX.md（每个文件：来源 release、更新时间、大小、说明）和 manifest.json（判断是否要更新）。
只用 gh api（REST）。用法：python3 tests/acceptance/sync_records.py [--releases speech-e2e,adult-eval,...]
本机跑出来的报告（云端排不上队时在本机跑的大规模翻译评测等）也要进来（用户 12-17 原话"所有测试记录都记录下来"）：
  python3 tests/acceptance/sync_records.py --local mt-big /tmp/x/report-a.md /tmp/x/report-a.jsonl
来源栏写成 "<tag>（本机）"，其余同云端。
真人成人语音的转写结果不在这些 release 里（加密后另存私有仓库 speech-testsets），这里不碰。
"""
import argparse
import gzip
import sys as _sys
_sys.path.insert(0, __import__('os').path.dirname(__import__('os').path.abspath(__file__)))
import redact  # noqa: E402
import json
import os
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "test-records"
REPO = "injjngg-lab/offline-translator"
TEXT_EXT = (".md", ".json", ".jsonl", ".txt", ".csv", ".tsv")
GZ_EXT = (".jsonl", ".txt", ".csv", ".tsv")
DEFAULT_RELEASES = "speech-e2e,adult-eval,asian4-bench,newlang-bench,intimacy-exp,arabic-bench,mt-big"
MAX_BYTES = 80_000_000   # 单个附件上限（压缩前）；更大的只登记不下载


def gh_json(path):
    r = subprocess.run(["gh", "api", path], capture_output=True, text=True)
    if r.returncode:
        raise RuntimeError(f"gh api {path}: {r.stderr.strip()}")
    return json.loads(r.stdout)


def list_assets(tag):
    rel = gh_json(f"repos/{REPO}/releases/tags/{tag}")
    out, page = [], 1
    while True:
        batch = gh_json(f"repos/{REPO}/releases/{rel['id']}/assets?per_page=100&page={page}")
        out += batch
        if len(batch) < 100:
            return out
        page += 1


def download(asset_id):
    r = subprocess.run(["gh", "api", "-H", "Accept: application/octet-stream",
                        f"repos/{REPO}/releases/assets/{asset_id}"], capture_output=True)
    if r.returncode:
        raise RuntimeError(r.stderr.decode(errors="replace").strip())
    return r.stdout


def kind_of(name):
    for k, d in (("report", "报告"), ("summary", "汇总"), ("items", "逐条结果"), ("detail", "逐条结果"),
                 ("perf", "耗时"), ("comet", "翻译分数")):
        if k in name:
            return d
    return "记录"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--releases", default=DEFAULT_RELEASES)
    ap.add_argument("--local", nargs="+", metavar="ARG", help="<tag> <文件...>：登记本机跑出来的报告，不碰 release")
    a = ap.parse_args()
    OUT.mkdir(exist_ok=True)
    mpath = OUT / "manifest.json"
    man = json.loads(mpath.read_text()) if mpath.exists() else {}
    new = changed = 0
    if a.local:
        tag, files = a.local[0], a.local[1:]
        d = OUT / tag
        d.mkdir(exist_ok=True)
        for fp in files:
            fp = pathlib.Path(fp)
            key = f"{tag}/{fp.name}"
            upd = __import__("datetime").datetime.fromtimestamp(fp.stat().st_mtime, __import__("datetime").timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
            old = man.get(key)
            if old and old["updated_at"] == upd:
                continue
            store = fp.name + (".gz" if fp.name.endswith(GZ_EXT) else "")
            if old and old.get("file") and (d / old["file"]).exists():
                stamp = old["updated_at"].replace(":", "").replace("-", "")[:13]
                keep = f"{old['file']}@{stamp}"
                os.replace(d / old["file"], d / keep)
                man[f"{key}@{stamp}"] = dict(old, file=keep, superseded=True)
                changed += 1
            data = redact.scrub(fp.read_bytes().decode("utf-8", errors="surrogateescape")).encode("utf-8", errors="surrogateescape")   # 去隐私（用户 12-23）
            if store.endswith(".gz"):
                with gzip.open(d / store, "wb", compresslevel=9) as f:
                    f.write(data)
            else:
                (d / store).write_bytes(data)
            man[key] = dict(file=store, updated_at=upd, size=len(data), local=True)
            new += 1
            print(f"  {key}（本机，{len(data) // 1000} KB）", flush=True)
        a.releases = ""
    for tag in [t for t in a.releases.split(",") if t]:
        d = OUT / tag
        d.mkdir(exist_ok=True)
        for x in list_assets(tag):
            name = x["name"]
            if not name.endswith(TEXT_EXT):
                continue
            key = f"{tag}/{name}"
            old = man.get(key)
            if old and old["updated_at"] == x["updated_at"]:
                continue
            store = name + (".gz" if name.endswith(GZ_EXT) else "")
            if old and old.get("file") and (d / old["file"]).exists():   # 同名附件被覆盖过：旧版本留着，改名带上旧时间
                stamp = old["updated_at"].replace(":", "").replace("-", "")[:13]
                keep = f"{old['file']}@{stamp}"
                os.replace(d / old["file"], d / keep)
                man[f"{key}@{stamp}"] = dict(old, file=keep, superseded=True)
                changed += 1
            if x["size"] > MAX_BYTES:
                man[key] = dict(file=None, updated_at=x["updated_at"], size=x["size"], note="太大没下载，见 release")
                continue
            data = redact.scrub(download(x["id"]).decode("utf-8", errors="surrogateescape")).encode("utf-8", errors="surrogateescape")   # 去隐私（用户 12-23）
            if store.endswith(".gz"):
                with gzip.open(d / store, "wb", compresslevel=9) as f:
                    f.write(data)
            else:
                (d / store).write_bytes(data)
            man[key] = dict(file=store, updated_at=x["updated_at"], size=x["size"])
            new += 1
            print(f"  {key}（{x['size'] // 1000} KB）", flush=True)
    mpath.write_text(json.dumps(man, ensure_ascii=False, indent=1, sort_keys=True))
    write_index(man)
    print(f"新增/更新 {new} 个，保留旧版本 {changed} 个；索引 {OUT / 'INDEX.md'}")
    import status_table        # 记录变了，现状总表跟着重算（第七轮排查 N2）
    status_table.main([])


def write_index(man):
    rows = sorted(man.items(), key=lambda kv: kv[1]["updated_at"], reverse=True)
    L = ["# 测试记录索引（自动生成，勿手改）",
         "",
         "用户 12-17 要求所有测试记录都存进 GitHub。来源是各工作流上传到 release 的报告、汇总、逐条结果；"
         "由 `tests/acceptance/sync_records.py` 同步，逐条结果存成 .gz（`zcat` 或 Python gzip 打开）。"
         "同名文件被新一次运行覆盖时，旧版本以 `@时间` 结尾保留。逐条用例的轮次趋势另见 `tests/acceptance/history/`。",
         "",
         "| 更新时间（UTC） | 来源 release | 文件 | 类型 | 原大小 |",
         "|---|---|---|---|---|"]
    for key, m in rows:
        tag = key.split("/", 1)[0] + ("（本机）" if m.get("local") else "")
        f = m.get("file")
        link = f"[{f}]({key.split('/', 1)[0]}/{f})" if f else f"{key.split('/', 1)[1]}（{m.get('note', '')}）"
        old = "（旧版本）" if m.get("superseded") else ""
        L.append(f"| {m['updated_at'][:16].replace('T', ' ')} | {tag} | {link}{old} | {kind_of(key)} | {m['size'] // 1000} KB |")
    (OUT / "INDEX.md").write_text("\n".join(L) + "\n")


if __name__ == "__main__":
    sys.exit(main())
