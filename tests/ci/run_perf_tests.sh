#!/usr/bin/env bash
# 性能基准（在 run_device_tests.sh 末尾调用：App 已安装、模型已在 App 模型目录里）。
# 产出（仓库根目录）：
#   perf-results.json   PerfBenchmarkTest 的结果（模型加载、识别、翻译、朗读、内存峰值、打开对话页到首帧）
#   perf-coldstart.json 严格冷启动：am force-stop 后 am start -W 的 TotalTime（启动到首帧），多次取中位数
#   perf-test.txt / perf-log.txt  测试输出与 logcat（标签 PERF）
# 之后由 tests/ci/perf_report.py 对照 tests/perf/budgets.json 出报告。
set -uo pipefail
PKG=com.offlinetranslator.app
COLD_RUNS=${COLD_RUNS:-5}
rm -f perf-results.json perf-coldstart.json perf-coldstart.txt

adb logcat -c
# D-011L J10：连续使用 N 分钟（tests/perf/long_session.txt 写分钟数，0 = 不跑）
LONG_MIN=$(grep -oP '^minutes=\K\d+' tests/perf/long_session.txt 2>/dev/null || echo 0)
adb shell am instrument -w -r -e class $PKG.PerfBenchmarkTest -e long_session_min "$LONG_MIN" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee perf-test.txt
adb exec-out run-as $PKG cat files/ci/perf/perf-results.json > perf-results.json 2>/dev/null
if ! python3 -c "import json,sys; json.load(open('perf-results.json'))" 2>/dev/null; then
  echo "没有取到有效的 perf-results.json，尝试从 logcat 拼回"
  # 测试每写一次结果都会在 logcat 里分段打印完整 JSON（"json i/n ..."），取最后一组
  adb logcat -d -s PERF:I | python3 -c "
import re, sys, json
groups, cur = [], {}
for line in sys.stdin:
    m = re.search(r'PERF\s*: json (\d+)/(\d+) (.*)$', line.rstrip('\r\n'))
    if not m: continue
    i, n, part = int(m.group(1)), int(m.group(2)), m.group(3)
    if i == 1: cur = {}
    cur[i] = part
    if i == n and len(cur) == n: groups.append(''.join(cur[k] for k in range(1, n + 1)))
if groups:
    json.loads(groups[-1]); open('perf-results.json', 'w').write(groups[-1]); print('已从 logcat 恢复')
" || rm -f perf-results.json
fi
adb logcat -d -s PERF:I > perf-log.txt

# 严格冷启动：杀掉进程后由系统启动，TotalTime = 启动到首帧绘制完成
for i in $(seq 1 "$COLD_RUNS"); do
  adb shell am force-stop $PKG
  sleep 2
  t=$(adb shell am start -W -n $PKG/.MainActivity | tr -d '\r' | awk -F': *' '/^TotalTime/{print $2}')
  echo "冷启动第 $i 次：${t:-?} ms"
  [ -n "$t" ] && echo "$t" >> perf-coldstart.txt
  sleep 5  # 让 App 后台预加载模型跑一会再杀，下次启动更接近真实冷启动
done
adb shell am force-stop $PKG
if [ -s perf-coldstart.txt ]; then
  python3 -c "
import json, statistics, sys
vals = [float(x) for x in open('perf-coldstart.txt').read().split()]
json.dump({'schema': 1, 'source': 'am start -W', 'metrics': {'cold_start_ms': {
    'value': statistics.median(vals), 'unit': 'ms', 'samples': vals, 'first': vals[0],
    'note': '进程不存在时 am start -W 的 TotalTime（启动到首帧），中位数'}}},
    open('perf-coldstart.json', 'w'), ensure_ascii=False)
"
  cat perf-coldstart.json; echo
fi

# R66（D-004S）：刚打开 App（后台正在加载、预热模型）时界面掉不掉帧。
# 冷启动 → 等 6 秒（预热正在跑）→ 在对话区上下滑几下 → 读系统的逐帧统计（gfxinfo），写 perf-jank.json。
# 模拟器是软件画图（swiftshader），数字只和本项目之前几轮比、看趋势，不和真机比。
rm -f perf-jank.json
adb shell am force-stop $PKG; sleep 2
adb shell am start -W -n $PKG/.MainActivity > /dev/null
adb shell dumpsys gfxinfo $PKG reset > /dev/null
sleep 6
sz=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${sz%x*}; H=${sz#*x}
for k in 1 2 3; do
  adb shell input swipe $((W/2)) $((H*45/100)) $((W/2)) $((H*25/100)) 250; sleep 0.6
  adb shell input swipe $((W/2)) $((H*25/100)) $((W/2)) $((H*45/100)) 250; sleep 0.6
done
adb shell dumpsys gfxinfo $PKG > perf-gfxinfo.txt
python3 - <<'PY2'
import json, re
t = open('perf-gfxinfo.txt', errors='replace').read()
def num(pat, cast=float):
    m = re.search(pat, t)
    return cast(m.group(1)) if m else None
out = {
    'frames': num(r'Total frames rendered:\s*(\d+)', int),
    'janky_frames': num(r'Janky frames:\s*(\d+)', int),
    'janky_pct': num(r'Janky frames:\s*\d+\s*\(([\d.]+)%\)'),
    'p50_ms': num(r'50th percentile:\s*(\d+)ms'),
    'p90_ms': num(r'90th percentile:\s*(\d+)ms'),
    'p99_ms': num(r'99th percentile:\s*(\d+)ms'),
    'slow_ui_thread': num(r'Number Slow UI thread:\s*(\d+)', int),
    'note': '冷启动后 6 秒内（后台加载预热模型时）+ 上下滑 6 次，调试包，模拟器软件画图；只看趋势',
}
json.dump(out, open('perf-jank.json', 'w'), ensure_ascii=False, indent=1)
print('掉帧统计：', json.dumps(out, ensure_ascii=False))
PY2
adb shell am force-stop $PKG

[ -s perf-results.json ] || { echo "性能基准没有产出结果"; exit 1; }
grep -q "OK (" perf-test.txt || { echo "性能基准测试有失败项（已产出部分结果）"; exit 1; }
