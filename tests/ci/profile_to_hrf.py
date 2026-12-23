#!/usr/bin/env python3
"""R66（D-003S）：把模拟器 `cmd package dump-profiles --dump-classes-and-methods` 导出的 profman 文本
（Java 写法：`void a.b.C.m(int, a.b.D)[...]`，按 hot/startup/post startup/classes 分节）
转成基线配置文件格式（`HSPLa/b/C;->m(ILa/b/D;)V`、类写 `La/b/C;`），只留本 App 和常用库。

用法：profile_to_hrf.py 原始文件 输出文件
"""
import re
import sys

KEEP = ('Lcom/offlinetranslator/', 'Lcom/k2fsa/', 'Landroidx/compose/', 'Landroidx/activity/',
        'Landroidx/lifecycle/', 'Landroidx/core/', 'Lkotlinx/coroutines/', 'Lkotlin/',
        'Landroidx/profileinstaller/', 'Landroidx/collection/', 'Landroidx/savedstate/')
PRIM = {'void': 'V', 'boolean': 'Z', 'byte': 'B', 'char': 'C', 'short': 'S', 'int': 'I',
        'long': 'J', 'float': 'F', 'double': 'D'}
SECTION = {'hot methods:': 'H', 'startup methods:': 'S', 'post startup methods:': 'P'}
METHOD = re.compile(r'^(\S+) (\S+)\((.*?)\)(?:\[.*)?$')


def desc(t: str) -> str:
    t = t.strip()
    dims = 0
    while t.endswith('[]'):
        dims += 1
        t = t[:-2]
    base = PRIM.get(t) or 'L' + t.replace('.', '/') + ';'
    return '[' * dims + base


def convert(lines):
    methods: dict[str, set] = {}
    classes: set[str] = set()
    sec = None
    for raw in lines:
        s = raw.strip().rstrip(',').strip()
        if not s:
            continue
        if s in SECTION:
            sec = SECTION[s]
            continue
        if s == 'classes:':
            sec = 'C'
            continue
        if not raw.startswith('\t\t'):
            if not raw.startswith('\t'):
                sec = None  # 新的 dex 头或其他段落
            continue
        if sec == 'C':
            if '(' not in s and ' ' not in s:
                classes.add(desc(s))
            continue
        if sec is None:
            continue
        m = METHOD.match(s)
        if not m:
            continue
        ret, full, args = m.groups()
        if '.' not in full:
            continue
        cls, name = full.rsplit('.', 1)
        a = ''.join(desc(x) for x in args.split(',') if x.strip())
        rule = f'{desc(cls)}->{name}({a}){desc(ret)}'
        methods.setdefault(rule, set()).add(sec)
    out = []
    for rule, flags in methods.items():
        if rule.startswith(KEEP):
            out.append(''.join(f for f in 'HSP' if f in flags) + rule)
    out += [c for c in classes if c.startswith(KEEP)]
    return sorted(set(out), key=lambda r: r.lstrip('HSP'))


def main():
    src, dst = sys.argv[1], sys.argv[2]
    with open(src, encoding='utf-8', errors='replace') as f:
        lines = f.read().split('\n')
    out = convert(lines)
    with open(dst, 'w', encoding='utf-8') as f:
        f.write('\n'.join(out) + '\n')
    nm = sum(1 for r in out if '->' in r)
    print(f'基线配置候选：原始 {len(lines)} 行 → 方法 {nm} 条、类 {len(out) - nm} 个')


if __name__ == '__main__':
    main()
