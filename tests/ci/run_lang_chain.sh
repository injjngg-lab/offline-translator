#!/usr/bin/env bash
# LangChainDeviceTest（R116）：装 App，推公共模型和这种语言的真人录音，整条链路跑一遍，收 logcat
# 用法：run_lang_chain.sh <语言代码>
set -uo pipefail
L="${1:?语言代码}"
PKG=com.offlinetranslator.app
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb wait-for-device
TMP=/data/local/tmp/ot
adb shell rm -rf $TMP; adb shell mkdir -p $TMP/models
for d in ci/models/*/; do
  for attempt in 1 2 3; do adb push "$d" $TMP/models/ > /dev/null && break; echo "推送 $d 失败，重试"; sleep 10; adb wait-for-device; done
done
adb push ci/testdata $TMP/ > /dev/null || exit 1
adb shell chmod -R a+rX $TMP
adb shell run-as $PKG sh -c "'mkdir -p files/ci && cp -r $TMP/models $TMP/testdata files/ci/ && echo 复制完成'" || exit 1
adb shell rm -rf $TMP
adb shell df -h /data
adb logcat -c
adb shell am instrument -w -r -e lang "$L" -e class $PKG.LangChainDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee lang-chain-$L.txt
adb logcat -d -v time > lang-chain-logcat-$L.txt
grep -E "LangChainDeviceTest|DEBUG|libc  |FATAL|SIGSEGV|lowmemory|Out of memory" lang-chain-logcat-$L.txt | tail -300 | tee lang-chain-log-$L.txt
grep -q "OK (5 tests)" lang-chain-$L.txt
