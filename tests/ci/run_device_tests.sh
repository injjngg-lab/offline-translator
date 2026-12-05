#!/usr/bin/env bash
# 在已启动的模拟器上：安装 App、推送模型和测试录音、运行设备测试、收集日志
set -uo pipefail
MODELS="$1"
PKG=com.offlinetranslator.app
APK=app/build/outputs/apk/debug/app-debug.apk
TAPK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r -g "$APK"
adb install -r "$TAPK"
DEST=/sdcard/Android/data/$PKG/files
adb shell mkdir -p $DEST/models $DEST/testdata
for d in "$MODELS"/*/; do
  id=$(basename "$d")
  echo "推送模型 $id"
  adb push "$d" "$DEST/models/" > /dev/null
done
adb push "$MODELS"/asr-sensevoice/*/test_wavs/en.wav $DEST/testdata/
adb push "$MODELS"/asr-sensevoice/*/test_wavs/zh.wav $DEST/testdata/
adb push "$MODELS"/asr-sensevoice/*/test_wavs/ja.wav $DEST/testdata/
adb shell ls -la $DEST/models
adb logcat -c
adb shell am instrument -w -r -e class $PKG.OnDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee device-test.txt
adb logcat -d -s OnDeviceTest:I TranslatorCore:E AndroidRuntime:E > device-log.txt
cat device-log.txt
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" device-test.txt && exit 1
grep -q "OK (" device-test.txt
