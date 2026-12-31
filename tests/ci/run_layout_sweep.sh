#!/usr/bin/env bash
# 界面显示全面检查：装上 App，跑 LayoutSweepDeviceTest，取回截图和报告
set -uo pipefail
PKG=com.offlinetranslator.app
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# 反复改屏幕大小会把模拟器的桌面卡住，它的“没有响应”弹窗会盖住截图
# 弹窗可能开机时就出来了，光关提示收不掉已经弹出的，所以连桌面一起停掉
adb shell settings put global hide_error_dialogs 1
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
adb shell am force-stop com.google.android.apps.nexuslauncher || true
# 停用桌面的通知可能过半分钟才送到系统界面（SystemUI），它收到就会崩一次再重启，那几秒整个屏幕是黑的，
# 赶上截图就报“没打开”。先等通知发完，再等系统界面连续 10 秒是同一个进程、状态栏也回来了才开始
sysui() { adb shell pidof com.android.systemui | tr -d '\r'; }
echo "停用桌面后系统界面进程：$(sysui)"
timeout 180 adb shell am wait-for-broadcast-idle | tail -1 || true
last=""; same=0
for _ in $(seq 60); do
  now=$(sysui)
  if [ -n "$now" ] && [ "$now" = "$last" ] && adb shell dumpsys window windows | grep -q "StatusBar"; then same=$((same + 1)); else same=0; fi
  last=$now
  [ "$same" -ge 5 ] && break
  sleep 2
done
echo "开始截图前系统界面进程：$last（稳定 $same 次）"
adb logcat -c
mkdir -p layout
# 限时：万一某页一直停不下来，到时间也要把已拍的截图和日志取回来看
timeout 2700 adb shell am instrument -w -r ${LAYOUT_CONFIGS:+-e configs $LAYOUT_CONFIGS} -e class $PKG.LayoutSweepDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee layout/test.txt
adb exec-out run-as $PKG tar -C files/ci -cf - layout > layout.tar && tar -xf layout.tar
adb logcat -d -s OnDeviceTest:I AndroidRuntime:E > layout/log.txt
ls layout | wc -l
cat layout/report.txt 2>/dev/null | cut -c1-200
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" layout/test.txt && exit 1
grep -q "OK (" layout/test.txt
