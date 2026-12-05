#!/usr/bin/env bash
# 在已启动的模拟器上：安装 App、推送模型和测试录音、运行设备测试、收集日志
set -uo pipefail
MODELS="$1"
PKG=com.offlinetranslator.app
APK=app/build/outputs/apk/debug/app-debug.apk
TAPK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
DEST=/storage/emulated/0/Android/data/$PKG/files

# 推送一个目录，失败就等存储恢复后重试
push_dir() {
  local src="$1" dst="$2"
  for attempt in 1 2 3 4; do
    if adb push "$src" "$dst" > /dev/null; then return 0; fi
    echo "  推送失败（第 $attempt 次），等存储恢复后重试"
    sleep 10; adb wait-for-device
  done
  return 1
}

adb install -r -g "$APK"
adb install -r "$TAPK"
adb wait-for-device
# 先推到 /data/local/tmp（不经过共享存储），再用 run-as 以 App 身份复制到 App 自己的目录。
# 直接 adb push 到 /sdcard/Android/data/<包名> 在 API 34 模拟器上会被拒（Operation not permitted）。
TMP=/data/local/tmp/ot
adb shell rm -rf $TMP
adb shell mkdir -p $TMP/models $TMP/testdata
adb shell df -h /data
for d in "$MODELS"/*/; do
  id=$(basename "$d")
  echo "推送模型 $id"
  push_dir "$d" "$TMP/models/" || { echo "模型 $id 推送失败"; exit 1; }
done
for w in en zh ja; do
  push_dir "$(ls "$MODELS"/asr-sensevoice/*/test_wavs/$w.wav)" $TMP/testdata/ || exit 1
done
adb shell chmod -R a+rX $TMP
# App 启动时会建好自己的外部目录（shell 和 run-as 都不能在 /storage/emulated 下自己建）
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null
for i in $(seq 1 30); do
  adb shell run-as $PKG ls $DEST/models > /dev/null 2>&1 && break
  sleep 2
done
adb shell am force-stop $PKG
adb shell run-as $PKG sh -c "'cp -r $TMP/models $TMP/testdata $DEST/ && echo 复制完成'" || exit 1
adb shell rm -rf $TMP
adb shell run-as $PKG ls -la $DEST/models
adb logcat -c
adb shell am instrument -w -r -e class $PKG.OnDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee device-test.txt
adb logcat -d -s OnDeviceTest:I TranslatorCore:E AndroidRuntime:E > device-log.txt
cat device-log.txt
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" device-test.txt && exit 1
grep -q "OK (" device-test.txt
