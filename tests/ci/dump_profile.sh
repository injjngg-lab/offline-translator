#!/usr/bin/env bash
# R66（D-003S）：把整机测试里实际跑过的代码（启动、对话页、出字、设置、拍照、字幕…）导出成“基线配置文件”候选。
# 用调试包（代码名字和源码一致），在模拟器上 adb root 后让系统把 JIT 记录导出成人能读的格式（baseline-prof.txt 同格式），
# 只留本 App、Compose、协程等会用到的类，写 baseline-prof-candidate.txt。不影响测试结论。
set -uo pipefail
PKG=com.offlinetranslator.app
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
# 让系统先把内存里的 JIT 记录写盘，再导出
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 8
adb shell "kill -s SIGUSR1 \$(pidof $PKG)" 2>/dev/null; sleep 3
adb shell cmd package dump-profiles $PKG --dump-classes-and-methods 2>&1 | head -5
f=$(adb shell ls /data/misc/profman/ 2>/dev/null | tr -d '\r' | grep "^$PKG.*\.txt$" | head -1)
[ -n "$f" ] || { echo "没导出基线配置候选（系统不支持或没有 JIT 记录）"; exit 0; }
adb pull "/data/misc/profman/$f" profile-raw.txt > /dev/null
echo "导出的原始格式（前 5 行、随机 5 行）："; head -5 profile-raw.txt; shuf -n 5 profile-raw.txt 2>/dev/null
gzip -kf profile-raw.txt
python3 - <<'PY'
keep = ('Lcom/offlinetranslator/', 'Lcom/k2fsa/', 'Landroidx/compose/', 'Landroidx/activity/', 'Landroidx/lifecycle/',
        'Landroidx/core/', 'Lkotlinx/coroutines/', 'Lkotlin/', 'Landroidx/profileinstaller/', 'Landroidx/collection/')
lines = []
for l in open('profile-raw.txt', encoding='utf-8', errors='replace'):
    s = l.strip()
    # 规则行可带 H/S/P 前缀（热/启动/启动后）
    body = s.lstrip('HSP')
    if body.startswith(keep) and '$$' not in body:
        lines.append(s)
lines = sorted(set(lines))
open('baseline-prof-candidate.txt', 'w').write('\n'.join(lines) + '\n')
print(f'基线配置候选：原始 {sum(1 for _ in open("profile-raw.txt", errors="replace"))} 行 → 保留 {len(lines)} 行')
PY
