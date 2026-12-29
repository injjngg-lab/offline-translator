#!/usr/bin/env python3
"""各语言解耦检查（用户 12-29：“注意各语言直接解耦…”“可以共用的资源，别重复复制”）。

1. 公共代码里按语言写死的分支（`Lang.ZH`、`Lang.TH` 这类引用）逐文件计数，和 docs/lang/coupling-baseline.json 比：
   只许变少不许变多。语言自己的代码放 app/.../lang/<代码>/，那里不计。
   现在是“提醒”模式（--warn）：各语言线在途的 PR 合进来前只打印不拦；第一批搬迁合入后去掉 --warn 改成硬拦。
2. 模型共用：ModelCatalog 等处同一个下载文件（同一 tag/文件名）不许定义成两个模型包（硬拦）。

用法：
  python3 tests/acceptance/lang_coupling.py            # 检查（变多就失败）
  python3 tests/acceptance/lang_coupling.py --warn     # 只提醒
  python3 tests/acceptance/lang_coupling.py --update   # 搬完一批后把基线改小（只许改小，变多要在提交说明写理由并用 --force）
"""
import json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "app/src/main/java/com/offlinetranslator/app"
BASE = ROOT / "docs/lang/coupling-baseline.json"
LANG_REF = re.compile(r"\bLang\.(ZH|EN|JA|VI|TH|KO|LO|HI|MS|AR|RU|ES|PT|FR|DE|ID|FIL|TL|EN_IN|[A-Z]{2,3}(?:_[A-Z]{2})?)\b(?!\w)")
SKIP = {"Lang.entries", "Lang.fromCode"}


def counts():
    out = {}
    for f in sorted(SRC.rglob("*.kt")):
        rel = f.relative_to(SRC).as_posix()
        if rel.startswith("lang/") or rel == "core/Lang.kt":
            continue
        n = sum(1 for m in LANG_REF.finditer(f.read_text(encoding="utf-8")) if m.group(0) not in SKIP)
        if n:
            out[rel] = n
    return out


def dup_models():
    """同一个下载文件被两个 ModelPack 引用 = 重复存了两份"""
    seen, dups = {}, []
    for f in (SRC / "model").rglob("*.kt"):
        text = f.read_text(encoding="utf-8")
        for m in re.finditer(r'val (\w+)\s*=\s*ModelPack\((.*?)\n\s*\)', text, re.S):
            name, body = m.group(1), m.group(2)
            for g in re.finditer(r'gh\(\s*"([^"]+)"\s*,\s*"([^"]+)"', body):
                key = g.group(1) + "/" + g.group(2)
                if key in seen and seen[key] != name:
                    dups.append(f"{key}: {seen[key]} 和 {name}")
                seen.setdefault(key, name)
    return dups


def main(argv):
    now = counts()
    total = sum(now.values())
    if "--update" in argv:
        old = json.loads(BASE.read_text()) if BASE.exists() else {"files": {}}
        grew = {k: v for k, v in now.items() if v > old["files"].get(k, 0)}
        if grew and old["files"] and "--force" not in argv:
            print("这些文件的按语言分支变多了，不能直接改基线（真要加先在提交说明写理由再加 --force）：", grew)
            return 1
        BASE.write_text(json.dumps({"note": "公共代码里 Lang.XX 引用数，只许变少。工具：tests/acceptance/lang_coupling.py",
                                    "total": total, "files": now}, ensure_ascii=False, indent=1) + "\n")
        print(f"基线已更新：共 {total} 处，{len(now)} 个文件")
        return 0
    base = json.loads(BASE.read_text())["files"]
    grew = {k: (base.get(k, 0), v) for k, v in now.items() if v > base.get(k, 0)}
    shrank = sum(base.values()) - total
    print(f"公共代码里按语言写死的分支：{total} 处（基线 {sum(base.values())}）")
    if shrank > 0:
        print(f"  比基线少 {shrank} 处，记得跑 --update 把基线改小")
    rc = 0
    if grew:
        print("  下面这些公共文件多了按语言的分支，应该写进 lang/<代码>/ 语言模块，经 LangModule 钩子接入（docs/lang/README.md）：")
        for k, (a, b) in sorted(grew.items()):
            print(f"    {k}: {a} → {b}")
        rc = 0 if "--warn" in argv else 1
    d = dup_models()
    if d:
        print("同一个模型文件定义了两次（应只存一份、各语言共用）：")
        for x in d:
            print("   ", x)
        rc = 1
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
