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
rm -f release-coldstart.txt release-coldstart-profiled.txt
# 基线配置文件（D-003S）有没有打进发布包
# pipefail 下 grep -q 提前退出会让 unzip 收到 SIGPIPE、整条算失败（第一次就误报“没有”），所以先存下列表再查
list=$(unzip -l "$APK" 2>/dev/null); prof=0
case "$list" in *assets/dexopt/baseline.prof*) prof=1;; esac
echo "发布包内基线配置文件：$([ $prof = 1 ] && echo 有 || echo 没有)"
cold() {  # $1=输出文件 $2=次数 $3=是否跳过第一次
  for i in $(seq 1 "$2"); do
    adb shell am force-stop $PKG; sleep 2
    t=$(adb shell am start -W -n $PKG/.MainActivity | tr -d '\r' | awk -F': *' '/^TotalTime/{print $2}')
    echo "第 $i 次冷启动 ${t:-?} ms"
    # 第一次装完要建 dex 缓存等，不计入
    { [ "$3" = 0 ] || [ "$i" -gt 1 ]; } && [ -n "$t" ] && echo "$t" >> "$1"
    sleep 4
    if ! adb shell pidof $PKG > /dev/null; then echo "发布包启动后进程没了（闪退）"; fi
  done
}
echo "== 刚装好（和前几轮同口径）=="
cold release-coldstart.txt 6 1
# 手机装好后系统空闲时会按基线配置提前编译（后台 dexopt）；这里直接触发同一步再量
echo "== 按基线配置编译后（模拟手机后台优化完成）=="
adb shell cmd package compile -m speed-profile -f $PKG 2>&1 | tail -1
cold release-coldstart-profiled.txt 5 0
# 来回切到后台再回来，看有没有崩
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 4
adb logcat -d -s AndroidRuntime:E DEBUG:F libc:F > release-smoke-log.txt
cat release-smoke-log.txt
alive=1; adb shell pidof $PKG > /dev/null || alive=0
crash=0; grep -q "FATAL EXCEPTION\|Fatal signal" release-smoke-log.txt && crash=1
python3 - "$alive" "$crash" "$prof" <<'PY'
import json, os, statistics, sys
alive, crash, prof = sys.argv[1] == '1', sys.argv[2] == '1', sys.argv[3] == '1'
def runs(f): return [float(x) for x in open(f).read().split()] if os.path.exists(f) else []
rel, relp = runs('release-coldstart.txt'), runs('release-coldstart-profiled.txt')
dbg = None
if os.path.exists('perf-coldstart.json'):
    try: dbg = json.load(open('perf-coldstart.json'))['metrics']['cold_start_ms']['value']
    except Exception: pass
out = {'release_cold_start_ms': statistics.median(rel) if rel else None, 'release_runs': rel,
       'profiled_cold_start_ms': statistics.median(relp) if relp else None, 'profiled_runs': relp,
       'baseline_prof_in_apk': prof,
       'debug_cold_start_ms': dbg, 'alive': alive, 'crash': crash,
       'note': 'R8 优化的发布包 x86_64，模拟器（swiftshader），am start -W TotalTime 中位数；profiled=按基线配置编译（cmd package compile -m speed-profile）后再量；调试包数字来自 perf-coldstart.json'}
json.dump(out, open('release-smoke.json', 'w'), ensure_ascii=False, indent=1)
print(json.dumps(out, ensure_ascii=False))
PY
[ "$alive" = 1 ] && [ "$crash" = 0 ] || { echo "发布包冒烟失败（闪退或进程不在）"; exit 1; }
echo "发布包冒烟通过"
