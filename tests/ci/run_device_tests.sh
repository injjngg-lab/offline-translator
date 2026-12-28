#!/usr/bin/env bash
# 在已启动的模拟器上：安装 App、推送模型和测试录音、运行设备测试、收集日志
set -uo pipefail
MODELS="$1"
PKG=com.offlinetranslator.app
APK=app/build/outputs/apk/debug/app-debug.apk
TAPK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# 推送一个目录，失败就等设备恢复后重试
push_dir() {
  local src="$1" dst="$2"
  for attempt in 1 2 3 4; do
    if adb push "$src" "$dst" > /dev/null; then return 0; fi
    echo "  推送失败（第 $attempt 次），重试"
    sleep 10; adb wait-for-device
  done
  return 1
}

adb install -r -g "$APK"
adb install -r "$TAPK"
adb wait-for-device
# 直接 adb push 到 /sdcard/Android/data/<包名> 在 API 34 模拟器上会被拒，run-as 又看不到 /storage/emulated。
# 所以：先推到 /data/local/tmp，再用 run-as 以 App 身份复制进 App 内部目录 files/ci/，
# 测试开始时由 App 自己搬进模型目录。
TMP=/data/local/tmp/ot
adb shell rm -rf $TMP
adb shell mkdir -p $TMP/models $TMP/testdata
adb shell df -h /data
# 老挝/印地/马来语的模型（约 1 GB）模拟器存储放不下，整机测试也用不到；它们在“真实模型测试”里用电脑版验证
SKIP=" asr-lid-whisper-base asr-omni-300m tts-lo-mms "
for d in "$MODELS"/*/; do
  id=$(basename "$d")
  [[ "$SKIP" == *" $id "* ]] && { echo "跳过模型 $id"; continue; }
  # 模型包目录都以包 id 命名；sherpa-onnx-* 是别的检查顺手放进缓存的整包模型（如 1GB 的 Qwen3-ASR），App 用不到
  [[ "$id" == sherpa-onnx-* ]] && { echo "跳过多余目录 $id"; continue; }
  echo "推送模型 $id"
  push_dir "$d" "$TMP/models/" || { echo "模型 $id 推送失败"; exit 1; }
done
for w in en zh ja; do
  push_dir "$(ls "$MODELS"/asr-sensevoice/*/test_wavs/$w.wav)" $TMP/testdata/ || exit 1
done
adb shell chmod -R a+rX $TMP
adb shell run-as $PKG sh -c "'mkdir -p files/ci && cp -r $TMP/models $TMP/testdata files/ci/ && echo 复制完成'" || exit 1
# CI 缓存里是镜像站原名，App 只认自己下载时用的名字：名字不对的，App 一启动就当旧模型整包删掉，
# 后面再跑的测试就会报“CI 没有放好模型：mt-vnx”（PR 156 的模拟器测试就是这么没过的）
adb shell run-as $PKG sh -c "'cd files/ci/models/mt-vnx && [ -f VoxNexus-MT-0.6B-adult-r1-Q4_0.gguf ] && mv VoxNexus-MT-0.6B-adult-r1-Q4_0.gguf mt-vnx-0.6b-adult-r1-q4_0.gguf; ls'"
adb shell rm -rf $TMP
adb shell run-as $PKG ls -la files/ci/models
adb logcat -c
: > device-test.txt
# 每个测试类只跑一次（先跑过的后面跳过）
# 进程崩溃（Process crashed）却没有原生崩溃栈时，多半是内存不够被系统杀掉：把崩溃缓冲区和杀进程记录也留下来
kill_records() {
  echo "----- 崩溃缓冲区 / 被系统杀进程记录 -----"
  adb logcat -d -b crash 2>/dev/null | tail -80
  adb logcat -d -b main,system,events 2>/dev/null | grep -iE "lowmemorykiller|lmkd|am_kill|am_proc_died|has died|Out of memory|oom" | tail -60
  adb shell cat /proc/meminfo 2>/dev/null | head -5
}
RAN=" "
run_class() {
  [[ "$RAN" == *" $1 "* ]] && return 0
  RAN="$RAN$1 "
  # OnDeviceTest 有二十几项、各自加载不同语言的模型，同一个进程里越攒越多：第八批起到后几项时 App 约 4 GB，
  # 模拟器上被系统按内存杀掉（不是闪退）。这个类改成每项单独一个进程跑，顺序不变（和 NAME_ASCENDING 一样按名字排）
  if [ "$1" = OnDeviceTest ]; then
    local m
    for m in $(awk '/@Test/{t=1;next} t&&/fun /{match($0,/fun [A-Za-z0-9_]+/); print substr($0,RSTART+4,RLENGTH-4); t=0}' \
        app/src/androidTest/java/com/offlinetranslator/app/OnDeviceTest.kt | LC_ALL=C sort); do
      adb shell am instrument -w -r -e class "$PKG.OnDeviceTest#$m" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
    done
    return 0
  fi
  adb shell am instrument -w -r -e class "$PKG.$1" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
}
# 快测（用户 12-24：“之后都先快速测试一下没问题再测试”）：这次改动影响到的测试类写在 tests/ci/quick-first.txt，先跑它们，
# 没过就马上停，不再花几十分钟跑其余的
QUICK=$(grep -v '^#' tests/ci/quick-first.txt 2>/dev/null)
if [ -n "$QUICK" ]; then
  # 模型由 OnDeviceTest 开头搬进 App 模型目录：先跑它里面最短的一条，把模型装好
  adb shell am instrument -w -r -e class "$PKG.OnDeviceTest#a_nativeLibrariesLoad" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee quick-setup.txt
  grep -q "OK (" quick-setup.txt || { cat quick-setup.txt >> device-test.txt; echo "FAILURES!!! 装模型没成" >> device-test.txt; }
fi
for c in $QUICK; do run_class "$c"; done
if grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" device-test.txt; then
  echo "快测没过，后面的不跑了"
  adb logcat -d -s OnDeviceTest:I AndroidRuntime:E DEBUG:F libc:F | tee device-log.txt
  kill_records | tee -a device-log.txt
  exit 1
fi
run_class OnDeviceTest
# 界面逐帧测试：译文逐字出来时不能闪、不能掉出屏幕（结果并入 device-test.txt 一起判定）
run_class StreamingFlickerTest
# 切到其他应用时继续听和翻译（R48，D-001B）：真按 Home 键，看收音、前台服务（microphone）、麦克风没被静音、后台能翻译
run_class BackgroundListenDeviceTest
# 内录其他软件的声音（R55 实时字幕 V0）：媒体声音抓得到、通话和禁录的抓不到、放出到抓到的延迟
run_class CaptureProbeDeviceTest
# 实时字幕 V1（R55）：内录 → 边听边识别 → 悬浮窗出原文和译文
run_class CaptionDeviceTest
# 默认按住说话 + 连续对话（R54，D-001H）：按着时分段照样先译、不念、并进一个气泡，松开才念；短按照旧；连续对话自动判语种、朗读开关
run_class PushToTalkDeviceTest
# RW14：录音按真实速度从“麦克风”进来连着说 1 分钟，逐 0.1 秒记屏幕上原文、译文字数，证明是随着说话一直出字
run_class LiveSpeechTimelineDeviceTest
# 一键真机自测（M1）：内置录音一来一回、结果有数字、自测记录删掉
run_class SelfTestDeviceTest
# 耳机同传（R82，D-001J）：旁听+当作戴耳机，对方连着说 1 分钟，说话中途就开始念、念出的覆盖全部译文（不跳过）
run_class EarInterpDeviceTest
# 使用流畅度（R66，D-001S）：音量变化不许让对话页整页重组，光圈仍跟着音量变
run_class SmoothnessTest
# 长对话流畅度（R66，D-004S）：300 条记录里逐字更新只重组那一个气泡；上下滑的逐帧耗时记录（只记不卡）
run_class LongConversationSmoothnessTest
# 快速档耗电量尺（D-005S，用户 12-27 耗电发热）：开着不说话 / 连续对话没人说 / 一来一回说，各段每分钟处理器秒数、按线程分组、每秒画几帧
run_class PowerProfileDeviceTest
# 连续使用 N 分钟（E6，D-005S）：整个 App 按真实速度连续对话，每分钟记处理器、内存、线程、耗时。
# 分钟数在 tests/ci/long-run-minutes.txt；主开发分支和 main 出包时至少跑 30 分钟（清单第二轮：出包前自动跑）。
# PerfBenchmarkTest 的 J10（tests/perf/long_session.txt）是只测识别+翻译两个部件、不停地压满跑，看越用越慢；这里是真实节奏下的耗电，两个互补。
LONG_MIN=$(grep -v '^#' tests/ci/long-run-minutes.txt 2>/dev/null | head -1 | tr -dc 0-9)
case "${GITHUB_REF_NAME:-}" in claude/project-thread-v3ymza|main) [ "${LONG_MIN:-0}" -ge 30 ] || LONG_MIN=30 ;; esac
if [ "${LONG_MIN:-0}" -gt 0 ]; then
  adb shell am instrument -w -r -e minutes "$LONG_MIN" -e class "$PKG.LongRunPowerDeviceTest" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
fi
# 诊断录屏（R71 第二批，D-002G）：只截本 App 窗口编码成 mp4，能播放、时长对、有画面
run_class DiagScreenDeviceTest
# 新词表、英语读音纠错在手机（ICU 正则）上能加载、能纠错（D-004W：电脑单测过、手机上 (?U) 编不过的教训）
run_class LexiconDeviceTest
# 收音诊断（R71 第三批，D-003G）：说话→8 秒空白→说话的回放，时间线直接看出空白期间音量/倍数/检测；切段原因；连续原始录音
run_class DiagCaptureDeviceTest
# 排查清单第十节 M2/M8：麦克风断了/被静音自动接着听、界面明说暂时听不到；连续对话很久没人说话自动暂停、点一下继续
run_class MicInterruptDeviceTest
# 取回界面截图
mkdir -p shots
for f in $(adb shell run-as $PKG ls files/ci/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as $PKG cat "files/ci/shots/$f" > "shots/$f"
done
ls -la shots
adb exec-out run-as $PKG cat files/ci/perf-power.json > perf-power.json 2>/dev/null || true
[ -s perf-power.json ] || rm -f perf-power.json
adb exec-out run-as $PKG cat files/ci/perf-longrun.json > perf-longrun.json 2>/dev/null || true
[ -s perf-longrun.json ] || rm -f perf-longrun.json
adb exec-out run-as $PKG cat files/ci/selftest.json > selftest.json 2>/dev/null || true
[ -s selftest.json ] || rm -f selftest.json
adb logcat -d -s NewWords:I EnSound:I OnDeviceTest:I ListenService:I CaptureService:I PlaybackCapture:I ProjectionRequest:I CaptionEngine:I TranslatorCore:E IntimacyCore:E ContextScorer:I EnRoute:I AndroidRuntime:E DEBUG:F libc:F > device-log.txt
kill_records >> device-log.txt
cat device-log.txt
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" device-test.txt && exit 1
[ "$(grep -c "OK (" device-test.txt)" -ge 11 ]
DEVICE_RC=$?
# 性能基准：结果只供报告（tests/ci/perf_report.py），不影响上面整机测试的结论
if [ "$DEVICE_RC" -eq 0 ]; then
  ./tests/ci/run_perf_tests.sh || echo "性能基准未完整完成（不影响整机测试结果）"
fi
# R66（D-003S）：导出整机测试跑过的代码，做基线配置文件候选（只出文件，不影响结论）
./tests/ci/dump_profile.sh || echo "基线配置候选导出失败（不影响整机测试结果）"
# R66：R8 优化过的发布包装上去冷启动、看会不会闪退（放最后：会卸掉调试包和测试数据）
./tests/ci/release_smoke.sh | tee release-smoke.txt
SMOKE_RC=${PIPESTATUS[0]}
[ "$DEVICE_RC" -eq 0 ] && DEVICE_RC=$SMOKE_RC
exit $DEVICE_RC
