#!/usr/bin/env bash
# 只跑 ScreenMenuWebTest（真实在线菜单网页）。logcat 边跑边写 menus-log.txt：模拟器中途掉线也能看到停在哪一页。
set -uo pipefail
PKG=com.offlinetranslator.app
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
( adb logcat -v time -s OnDeviceTest:I ScreenRead:I ScreenTranslate:I AndroidRuntime:E chromium:E cr_AwContents:E DEBUG:F libc:F lowmemorykiller:I ActivityManager:W > menus-log.txt 2>&1 ) &
LOGPID=$!
# 宿主机这边每 30 秒记一次模拟器还活着没、内存多少，模拟器死了能看出死前状态
( while sleep 30; do echo "[$(date -u +%T)] $(adb get-state 2>&1) $(adb shell cat /proc/meminfo 2>/dev/null | grep -E 'MemAvailable' | tr -s ' ')" >> menus-log.txt; done ) &
MONPID=$!
timeout 1800 adb shell am instrument -w -r -e class "$PKG.ScreenMenuWebTest" $PKG.test/androidx.test.runner.AndroidJUnitRunner > menus-test.txt 2>&1
RC=$?
[ "$RC" -eq 124 ] && echo "FAILURES!!! ScreenMenuWebTest 超时（30 分钟）" >> menus-test.txt
cat menus-test.txt
if [ "$(timeout 10 adb get-state 2>/dev/null)" = device ]; then
  adb exec-out run-as $PKG cat files/ci/screen-menus.json > screen-menus.json 2>/dev/null || true
  [ -s screen-menus.json ] || rm -f screen-menus.json
else
  echo "模拟器已掉线，拿不到 screen-menus.json" | tee -a menus-test.txt
fi
kill $LOGPID $MONPID 2>/dev/null
grep "SCREEN MENU" menus-log.txt | tail -60
grep -q "^OK (" menus-test.txt
