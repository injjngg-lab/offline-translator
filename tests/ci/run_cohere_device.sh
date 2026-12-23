#!/usr/bin/env bash
# CohereDeviceTest：装 App，推 Cohere 模型和英语录音，跑测试，收 logcat（崩溃栈在 DEBUG / libc 标签）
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
adb shell am instrument -w -r -e class $PKG.CohereDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee cohere-device.txt
adb logcat -d -v time > cohere-logcat.txt
grep -E "CohereDeviceTest|DEBUG|libc|onnx|sherpa|FATAL|SIGSEGV|lowmemory|Out of memory" cohere-logcat.txt | tail -200
grep -q "OK (1 test)" cohere-device.txt
