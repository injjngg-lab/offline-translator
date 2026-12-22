#!/usr/bin/env bash
# R66（D-001S）：发布包开了 R8 代码优化，整机测试跑的是调试包看不出 R8 的问题。
# 这里把 R8 优化过的发布包（x86_64）装上模拟器：冷启动 5 次取中位数、确认没闪退，结果写 release-smoke.json。
set -uo pipefail
PKG=com.offlinetranslator.app
APK=$(ls app/build/outputs/apk/release/*.apk 2>/dev/null | head -1)
[ -n "$APK" ] || { echo "没有发布包，跳过"; exit 1; }
adb uninstall $PKG > /dev/null 2>&1 || true
adb uninstall $PKG.test > /dev/null 2>&1 || true
adb install -r -g "$APK" || { echo "发布包安装失败"; exit 1; }
adb logcat -c
rm -f release-coldstart.txt
for i in 1 2 3 4 5 6; do
  adb shell am force-stop $PKG; sleep 2
  t=$(adb shell am start -W -n $PKG/.MainActivity | tr -d '\r' | awk -F': *' '/^TotalTime/{print $2}')
  echo "第 $i 次冷启动 ${t:-?} ms"
  # 第一次装完要建 dex 缓存等，不计入
  [ "$i" -gt 1 ] && [ -n "$t" ] && echo "$t" >> release-coldstart.txt
  sleep 4
  if ! adb shell pidof $PKG > /dev/null; then echo "发布包启动后进程没了（闪退）"; fi
done
# 来回切到后台再回来，看有没有崩
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 4
adb logcat -d -s AndroidRuntime:E DEBUG:F libc:F > release-smoke-log.txt
cat release-smoke-log.txt
alive=1; adb shell pidof $PKG > /dev/null || alive=0
crash=0; grep -q "FATAL EXCEPTION\|Fatal signal" release-smoke-log.txt && crash=1
python3 - "$alive" "$crash" <<'PY'
import json, os, statistics, sys
alive, crash = sys.argv[1] == '1', sys.argv[2] == '1'
rel = [float(x) for x in open('release-coldstart.txt').read().split()] if os.path.exists('release-coldstart.txt') else []
dbg = None
if os.path.exists('perf-coldstart.json'):
    try: dbg = json.load(open('perf-coldstart.json'))['metrics']['cold_start_ms']['value']
    except Exception: pass
out = {'release_cold_start_ms': statistics.median(rel) if rel else None, 'release_runs': rel,
       'debug_cold_start_ms': dbg, 'alive': alive, 'crash': crash,
       'note': 'R8 优化的发布包 x86_64，模拟器（swiftshader），am start -W TotalTime 中位数；调试包数字来自 perf-coldstart.json'}
json.dump(out, open('release-smoke.json', 'w'), ensure_ascii=False, indent=1)
print(json.dumps(out, ensure_ascii=False))
PY
[ "$alive" = 1 ] && [ "$crash" = 0 ] || { echo "发布包冒烟失败（闪退或进程不在）"; exit 1; }
echo "发布包冒烟通过"
