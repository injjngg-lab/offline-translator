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
adb shell am instrument -w -r -e class $PKG.OnDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee device-test.txt
# 界面逐帧测试：译文逐字出来时不能闪、不能掉出屏幕（结果并入 device-test.txt 一起判定）
adb shell am instrument -w -r -e class $PKG.StreamingFlickerTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 切到其他应用时继续听和翻译（R48，D-001B）：真按 Home 键，看收音、前台服务（microphone）、麦克风没被静音、后台能翻译
adb shell am instrument -w -r -e class $PKG.BackgroundListenDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 内录其他软件的声音（R55 实时字幕 V0）：媒体声音抓得到、通话和禁录的抓不到、放出到抓到的延迟
adb shell am instrument -w -r -e class $PKG.CaptureProbeDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 实时字幕 V1（R55）：内录 → 边听边识别 → 悬浮窗出原文和译文
adb shell am instrument -w -r -e class $PKG.CaptionDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 默认按住说话 + 连续对话（R54，D-001H）：按着时分段照样先译、不念、并进一个气泡，松开才念；短按照旧；连续对话自动判语种、朗读开关
adb shell am instrument -w -r -e class $PKG.PushToTalkDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# RW14：录音按真实速度从“麦克风”进来连着说 1 分钟，逐 0.1 秒记屏幕上原文、译文字数，证明是随着说话一直出字
adb shell am instrument -w -r -e class $PKG.LiveSpeechTimelineDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 耳机同传（R82，D-001J）：旁听+当作戴耳机，对方连着说 1 分钟，说话中途就开始念、念出的覆盖全部译文（不跳过）
adb shell am instrument -w -r -e class $PKG.EarInterpDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 使用流畅度（R66，D-001S）：音量变化不许让对话页整页重组，光圈仍跟着音量变
adb shell am instrument -w -r -e class $PKG.SmoothnessTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 诊断录屏（R71 第二批，D-002G）：只截本 App 窗口编码成 mp4，能播放、时长对、有画面
adb shell am instrument -w -r -e class $PKG.DiagScreenDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 新词表、英语读音纠错在手机（ICU 正则）上能加载、能纠错（D-004W：电脑单测过、手机上 (?U) 编不过的教训）
adb shell am instrument -w -r -e class $PKG.LexiconDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 收音诊断（R71 第三批，D-003G）：说话→8 秒空白→说话的回放，时间线直接看出空白期间音量/倍数/检测；切段原因；连续原始录音
adb shell am instrument -w -r -e class $PKG.DiagCaptureDeviceTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee -a device-test.txt
# 取回界面截图
mkdir -p shots
for f in $(adb shell run-as $PKG ls files/ci/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as $PKG cat "files/ci/shots/$f" > "shots/$f"
done
ls -la shots
adb logcat -d -s NewWords:I EnSound:I OnDeviceTest:I ListenService:I CaptureService:I PlaybackCapture:I ProjectionRequest:I CaptionEngine:I TranslatorCore:E IntimacyCore:E ContextScorer:I EnRoute:I AndroidRuntime:E DEBUG:F libc:F > device-log.txt
# 进程崩溃（Process crashed）却没有原生崩溃栈时，多半是内存不够被系统杀掉：把崩溃缓冲区和杀进程记录也留下来
{
  echo "----- 崩溃缓冲区 / 被系统杀进程记录 -----"
  adb logcat -d -b crash 2>/dev/null | tail -80
  adb logcat -d -b main,system,events 2>/dev/null | grep -iE "lowmemorykiller|lmkd|am_kill|am_proc_died|has died|Out of memory|oom" | tail -60
  adb shell cat /proc/meminfo 2>/dev/null | head -5
} >> device-log.txt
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
