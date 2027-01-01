#!/usr/bin/env python3
"""从一次 `am instrument -r` 的原始输出里找出没过的测试（用户 12-28：重跑只跑没过的）。

用法：instr_failed.py 输出文件 默认目标
  - 每行打印一个要重跑的目标：类名#方法名
  - 进程崩溃（Process crashed，多半是内存不够被系统杀掉）、整类没跑起来、找不到具体方法时，打印“默认目标”（整个类或这一项），
    因为崩溃后这个类后面的测试根本没跑，只重跑崩的那一项不够
  - 全过时什么都不打印
"""
import sys


def failed_targets(text: str, default: str) -> list[str]:
    ok = "OK (" in text
    bad_run = ("INSTRUMENTATION_FAILED" in text or "Process crashed" in text
               or "shortMsg=" in text)
    status: dict[str, str] = {}
    failed: list[str] = []
    started: set[str] = set()
    done: set[str] = set()
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("INSTRUMENTATION_STATUS: ") and "=" in line:
            k, _, v = line[len("INSTRUMENTATION_STATUS: "):].partition("=")
            if k in ("class", "test"):
                status[k] = v.strip()
        elif line.startswith("INSTRUMENTATION_STATUS_CODE:"):
            code = line.split(":", 1)[1].strip()
            cls, test = status.get("class", ""), status.get("test", "")
            name = f"{cls.rsplit('.', 1)[-1]}#{test}" if cls and test and test != "null" else ""
            if code == "1":
                if name:
                    started.add(name)
            else:
                if name:
                    done.add(name)
                if code in ("-1", "-2"):
                    if not name:
                        return [default]   # 类级别出错（@BeforeClass 等），整类重跑
                    if name not in failed:
                        failed.append(name)
            status = {}
    if bad_run or (not ok and not failed):
        return [default]
    unfinished = sorted(started - done)
    if unfinished:   # 开始了没结束：进程中途没了
        return [default]
    return failed


def main() -> None:
    path, default = sys.argv[1], sys.argv[2]
    with open(path, encoding="utf-8", errors="replace") as f:
        text = f.read()
    for t in failed_targets(text, default):
        print(t)


if __name__ == "__main__":
    main()
