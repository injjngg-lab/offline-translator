#!/usr/bin/env bash
# TinyDeviceTest（D-001Y）：装 App，推 TinyASR 韩/老挝模型和两句录音，跑测试，收 logcat（崩溃栈在 DEBUG / libc 标签）
set -uo pipefail
PKG=com.offlinetranslator.app
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb wait-for-device
TMP=/data/local/tmp/ot
adb shell rm -rf $TMP; adb shell mkdir -p $TMP
adb push ci/models $TMP/ > /dev/null || exit 1
adb push ci/testdata $TMP/ > /dev/null || exit 1
adb shell chmod -R a+rX $TMP
adb shell run-as $PKG sh -c "'mkdir -p files/ci && cp -r $TMP/models $TMP/testdata files/ci/ && echo 复制完成'" || exit 1
adb shell rm -rf $TMP
adb shell df -h /data
adb logcat -c
adb shell am instrument -w -r -e class $PKG.TinyDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee tiny-device.txt
adb logcat -d -v time > tiny-logcat.txt
grep -E "TinyDeviceTest|DEBUG|libc|tiny_jni|FATAL|SIGSEGV|lowmemory|Out of memory" tiny-logcat.txt | tail -200
grep -q "OK (1 test)" tiny-device.txt
