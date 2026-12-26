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
adb logcat -c
mkdir -p layout
adb shell am instrument -w -r -e class $PKG.LayoutSweepDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee layout/test.txt
adb exec-out run-as $PKG tar -C files/ci -cf - layout > layout.tar && tar -xf layout.tar
adb logcat -d -s OnDeviceTest:I AndroidRuntime:E > layout/log.txt
ls layout | wc -l
cat layout/report.txt 2>/dev/null | cut -c1-200
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" layout/test.txt && exit 1
grep -q "OK (" layout/test.txt
