#!/usr/bin/env python3
"""界面语言检查（R57，门禁 G-ui-lang）。

1. 源码里每个 tr("中文") / trKey("中文") 在每种界面语言的译文表 assets/i18n/<代码>.json 里都要有，且不为空；
2. 占位符 {0}{1}… 和 %.1f / %s / %d 这类格式符，译文里一个不少、一个不多；
3. 界面代码（ui/、通知、小组件等）里不许再有没包 tr() 的中文字面量（确实不该翻的行写 // i18n:skip）；
4. Android 资源 values/strings.xml 的每一条，在 values-<代码>/strings.xml 里都有。

用法：
  python3 tests/acceptance/i18n_check.py                 # 检查，有问题退出码 1
  python3 tests/acceptance/i18n_check.py --dump-missing en > missing.json   # 导出某语言缺的条目（给翻译用）
  python3 tests/acceptance/i18n_check.py --keys > keys.json                  # 导出全部键
"""
import json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "app/src/main/java/com/offlinetranslator/app"
ASSETS = ROOT / "app/src/main/assets/i18n"
RES = ROOT / "app/src/main/res"
LANGS = ["en", "vi", "th", "lo", "ja", "ko",
         # 12-31 用户：“这个界面语言不全”→ App 支持的语言都能当界面语言
         "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl", "tr", "it", "fa", "bn", "ur"]
# 安卓资源目录用旧代码：印尼语 values-in，菲律宾语 values-tl
RES_DIR = {"id": "in"}
# 必须全部包 tr() 的界面代码
UI_GLOBS = ["ui/*.kt", "TextTranslateActivity.kt", "MainActivity.kt", "widget/*.kt", "launch/*.kt", "bg/*.kt",
            "history/HistoryFormat.kt", "history/HistoryExport.kt", "model/DownloadErrors.kt", "model/DownloadService.kt",
            "media/CaptureService.kt", "model/ModelCatalog.kt"]

CJK = re.compile(r"[\u4e00-\u9fff]")
LIT = r'"((?:[^"\\\n]|\\.)*)"'
CALL = re.compile(r'\b(?:tr|trKey)\(\s*' + LIT)
PH = re.compile(r"\{\d+\}")
FMT = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxc%]")


def unescape(s: str) -> str:
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == "\\" and i + 1 < len(s):
            n = s[i + 1]
            if n == "u":
                out.append(chr(int(s[i + 2:i + 6], 16))); i += 6; continue
            out.append({"n": "\n", "t": "\t", "r": "\r", "b": "\b", '"': '"', "'": "'", "\\": "\\", "$": "$"}.get(n, n)); i += 2; continue
        out.append(c); i += 1
    return "".join(out)


def extract_keys():
    keys = {}
    for p in sorted(SRC.rglob("*.kt")):
        text = p.read_text(encoding="utf-8")
        for m in CALL.finditer(text):
            raw = m.group(1)
            if "${" in raw or re.search(r"\$[A-Za-z_]", raw):
                keys.setdefault("__bad__", []).append(f"{p.relative_to(ROOT)}: tr 里不能用 $ 模板，改成 {{0}} 占位符：{raw[:60]}")
                continue
            k = unescape(raw)
            keys.setdefault(k, f"{p.relative_to(SRC)}:{text.count(chr(10), 0, m.start()) + 1}")
    return keys


def sig(s: str):
    return sorted(PH.findall(s)), sorted(FMT.findall(s))


def raw_cjk_literals():
    bad = []
    for g in UI_GLOBS:
        for p in sorted(SRC.glob(g)):
            for n, line in enumerate(p.read_text(encoding="utf-8").split("\n"), 1):
                st = line.strip()
                if st.startswith(("//", "*", "/*")) or "i18n:skip" in line or "Log." in line:
                    continue
                s = CALL.sub("", line)
                s = re.sub(r"//.*", "", s)
                for m in re.finditer(LIT, s):
                    if CJK.search(m.group(1)):
                        bad.append(f"{p.relative_to(SRC)}:{n}: {st[:100]}")
    return bad


def res_strings(path):
    if not path.exists():
        return {}
    return dict(re.findall(r'<string name="(\w+)">(.*?)</string>', path.read_text(encoding="utf-8"), re.S))


def main(argv):
    keys = extract_keys()
    bad_tpl = keys.pop("__bad__", [])
    if "--keys" in argv:
        json.dump({k: v for k, v in keys.items()}, sys.stdout, ensure_ascii=False, indent=1); return 0
    if "--dump-missing" in argv:
        code = argv[argv.index("--dump-missing") + 1]
        table = json.loads((ASSETS / f"{code}.json").read_text(encoding="utf-8")) if (ASSETS / f"{code}.json").exists() else {}
        json.dump({k: keys[k] for k in keys if not table.get(k)}, sys.stdout, ensure_ascii=False, indent=1); return 0

    problems = list(bad_tpl)
    summary = []
    for code in LANGS:
        f = ASSETS / f"{code}.json"
        dup = []
        def _no_dup(pairs, dup=dup):
            seen = set()
            for k, _ in pairs:
                if k in seen: dup.append(k)
                seen.add(k)
            return dict(pairs)
        # 安卓 org.json 遇到重复键直接报错（合并分支时两边都留了同一条最容易出这个）
        table = json.loads(f.read_text(encoding="utf-8"), object_pairs_hook=_no_dup) if f.exists() else {}
        problems += [f"[{code}] 重复的键（安卓读表会报错）：{k[:50]!r}" for k in dup]
        missing = [k for k in keys if not table.get(k, "").strip()]
        mism = [k for k in keys if table.get(k) and sig(k) != sig(table[k])]
        same_cjk = [k for k in keys if table.get(k) and CJK.search(table[k]) and code not in ("ja",)]
        unused = [k for k in table if k not in keys]
        summary.append(f"{code}: {len(keys) - len(missing)}/{len(keys)} 条有译文，占位符不符 {len(mism)}，未用 {len(unused)}")
        problems += [f"[{code}] 缺译文：{k[:50]!r}（{keys[k]}）" for k in missing]
        problems += [f"[{code}] 占位符/格式符不一致：{k[:40]!r} → {table[k][:40]!r}" for k in mism]
        problems += [f"[{code}] 译文里还有汉字：{k[:30]!r} → {table[k][:40]!r}" for k in same_cjk]
    raw = raw_cjk_literals()
    problems += [f"没包 tr() 的界面中文：{r}" for r in raw]
    base = res_strings(RES / "values/strings.xml")
    for code in LANGS:
        other = res_strings(RES / f"values-{RES_DIR.get(code, code)}/strings.xml")
        for k in base:
            if not other.get(k, "").strip():
                problems.append(f"[{code}] 资源 strings.xml 缺 {k}")
    print(f"界面文字键 {len(keys)} 条")
    for s in summary:
        print("  " + s)
    if problems:
        print(f"\n问题 {len(problems)} 处：")
        for p in problems[:200]:
            print("  " + p)
        return 1
    print(f"通过：{len(LANGS) + 1} 种界面语言都齐全，占位符一致，界面代码没有漏包的中文")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
