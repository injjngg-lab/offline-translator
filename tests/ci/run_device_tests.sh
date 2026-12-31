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
SKIP=" asr-lid-whisper-base asr-omni-300m tts-lo-mms asr-tl-fastconf tts-tl-mms "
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
# 重跑只跑没过的（用户 12-28：“别再这样浪费时间了”）：
# 每个测试类（OnDeviceTest 是每一项，各自单独进程）跑完马上判过没过，没过的写进 device-failed.txt；最后一行写“#完整”表示这一轮跑到了头。
# 失败自动重跑时，工作流把上一次的清单放成 rerun-only.txt，这次只跑清单里的；门槛不变：清单里的每一项都要过。
: > device-failed.txt
RERUN=$(grep -v '^#' rerun-only.txt 2>/dev/null)
if [ -n "$RERUN" ]; then
  echo "===== 这次是失败重跑，只跑上次没过的："; echo "$RERUN"
  # 上次跑过的报告文件（截图、耗电、自测结果）先放回来，这次重跑到的再覆盖
  if [ -d carry ]; then
    for f in carry/*; do
      case "$(basename "$f")" in device-failed.txt) ;; shots) mkdir -p shots; cp -n carry/shots/* shots/ 2>/dev/null ;; *) cp "$f" . ;; esac
    done
  fi
fi
LONG_MIN=$(grep -v '^#' tests/ci/long-run-minutes.txt 2>/dev/null | head -1 | tr -dc 0-9)
case "${GITHUB_REF_NAME:-}" in claude/project-thread-v3ymza|main) [ "${LONG_MIN:-0}" -ge 30 ] || LONG_MIN=30 ;; esac
# 跑一个目标（类名，或 类名#方法名），输出并进 device-test.txt；没过就把要重跑的目标记进 device-failed.txt
run_one() {
  local target="$1" extra=()
  [[ "$target" == LongRunPowerDeviceTest* ]] && extra=(-e minutes "${LONG_MIN:-0}")
  # 联网打开真实网页的测试给上限，卡住了不拖垮整轮（超时算没过，日志照样收）
  local lim=()
  [[ "$target" == ScreenMenuWebTest* ]] && lim=(timeout 1500)
  "${lim[@]}" adb shell am instrument -w -r "${extra[@]}" -e class "$PKG.$target" $PKG.test/androidx.test.runner.AndroidJUnitRunner > one-run.txt
  [ ${#lim[@]} -gt 0 ] && [ -z "$(grep -E '^OK \(|FAILURES' one-run.txt)" ] && { echo "FAILURES!!! $target 超时（25 分钟）" >> one-run.txt; adb shell am force-stop $PKG; }
  tee -a device-test.txt < one-run.txt
  # 整类跑的，没过就整类重跑（类里的测试可能按顺序互相依赖）；OnDeviceTest 本来就是一项一个进程，只重跑那一项
  if [ -n "$(python3 tests/ci/instr_failed.py one-run.txt "$target")" ]; then echo "$target" >> device-failed.txt; fi
}
OD_METHODS() {
  awk '/@Test/{t=1;next} t&&/fun /{match($0,/fun [A-Za-z0-9_]+/); print substr($0,RSTART+4,RLENGTH-4); t=0}' \
    app/src/androidTest/java/com/offlinetranslator/app/OnDeviceTest.kt | LC_ALL=C sort
}
RAN=" "
run_class() {
  [[ "$RAN" == *" $1 "* ]] && return 0
  RAN="$RAN$1 "
  # OnDeviceTest 有二十几项、各自加载不同语言的模型，同一个进程里越攒越多：第八批起到后几项时 App 约 4 GB，
  # 模拟器上被系统按内存杀掉（不是闪退）。这个类改成每项单独一个进程跑，顺序不变（和 NAME_ASCENDING 一样按名字排）
  if [ "$1" = OnDeviceTest ]; then
    local m
    for m in $(OD_METHODS); do run_one "OnDeviceTest#$m"; done
    return 0
  fi
  run_one "$1"
}
# 模型由 OnDeviceTest 开头搬进 App 模型目录：先跑它里面最短的一条，把模型装好
adb shell am instrument -w -r -e class "$PKG.OnDeviceTest#a_nativeLibrariesLoad" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee quick-setup.txt
grep -q "OK (" quick-setup.txt || { cat quick-setup.txt >> device-test.txt; echo "FAILURES!!! 装模型没成" >> device-test.txt; echo "OnDeviceTest#a_nativeLibrariesLoad" >> device-failed.txt; }
SMOKE_WANTED=1
if [ -n "$RERUN" ]; then
  SMOKE_WANTED=0
  for t in $RERUN; do
    case "$t" in
      RELEASE_SMOKE) SMOKE_WANTED=1 ;;
      OnDeviceTest#a_nativeLibrariesLoad) grep -q "OK (" quick-setup.txt && cat quick-setup.txt >> device-test.txt ;;
      *) run_class "$t" ;;
    esac
  done
else
# 快测（用户 12-24：“之后都先快速测试一下没问题再测试”）：这次改动影响到的测试类写在 tests/ci/quick-first.txt，排最前面跑。
# 12-28 起快测没过也接着把后面的跑完（用户：别为两项偶发把整轮重跑），没过的记下来，失败重跑时只跑它们
QUICK=$(grep -v '^#' tests/ci/quick-first.txt 2>/dev/null)
for c in $QUICK; do run_class "$c"; done
if [ -s device-failed.txt ]; then
  echo "快测有没过的（下面接着跑完其余的，失败重跑时只跑这些）："; cat device-failed.txt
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
if [ "${LONG_MIN:-0}" -gt 0 ]; then
  run_class LongRunPowerDeviceTest
fi
# 诊断录屏（R71 第二批，D-002G）：只截本 App 窗口编码成 mp4，能播放、时长对、有画面
run_class DiagScreenDeviceTest
# 新词表、英语读音纠错在手机（ICU 正则）上能加载、能纠错（D-004W：电脑单测过、手机上 (?U) 编不过的教训）
run_class LexiconDeviceTest
# 收音诊断（R71 第三批，D-003G）：说话→8 秒空白→说话的回放，时间线直接看出空白期间音量/倍数/检测；切段原因；连续原始录音
run_class DiagCaptureDeviceTest
# 排查清单第十节 M2/M8：麦克风断了/被静音自动接着听、界面明说暂时听不到；连续对话很久没人说话自动暂停、点一下继续
run_class MicInterruptDeviceTest
# 屏幕翻译（R121，D-002ST）：别的 App 的英文菜单上盖译文、滚动跟着走、点穿、静止不耗电、关掉撤干净
run_class ScreenTranslateDeviceTest
# ScreenMenuWebTest（真实在线菜单网页）不在这里跑：开真实网页时模拟器会整台掉线，拖垮整轮。单独在 screen-menus.yml 跑
fi
# 取回界面截图
mkdir -p shots
for f in $(adb shell run-as $PKG ls files/ci/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as $PKG cat "files/ci/shots/$f" > "shots/$f"
done
ls -la shots
# 先写临时文件：重跑时这次没跑到的，留着上次的结果
adb exec-out run-as $PKG cat files/ci/perf-power.json > got.json 2>/dev/null || true
[ -s got.json ] && mv got.json perf-power.json; rm -f got.json
adb exec-out run-as $PKG cat files/ci/perf-longrun.json > got.json 2>/dev/null || true
[ -s got.json ] && mv got.json perf-longrun.json; rm -f got.json
adb exec-out run-as $PKG cat files/ci/screen-translate.json > got.json 2>/dev/null || true
[ -s got.json ] && mv got.json screen-translate.json; rm -f got.json
adb exec-out run-as $PKG cat files/ci/screen-menus.json > got.json 2>/dev/null || true
[ -s got.json ] && mv got.json screen-menus.json; rm -f got.json
adb exec-out run-as $PKG cat files/ci/selftest.json > got.json 2>/dev/null || true
[ -s got.json ] && mv got.json selftest.json; rm -f got.json
adb logcat -d -s NewWords:I EnSound:I OnDeviceTest:I EarDbg:I ListenService:I CaptureService:I PlaybackCapture:I ProjectionRequest:I CaptionEngine:I TranslatorCore:E IntimacyCore:E ContextScorer:I EnRoute:I AndroidRuntime:E DEBUG:F libc:F > device-log.txt
kill_records >> device-log.txt
cat device-log.txt
# 判定（门槛不变）：没有任何没过的；全跑时至少 11 段“OK (”，重跑时清单里每一项都有一段“OK (”
DEVICE_RC=0
grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" device-test.txt && DEVICE_RC=1
[ -s device-failed.txt ] && DEVICE_RC=1
if [ -n "$RERUN" ]; then
  NEED=$(echo "$RERUN" | grep -vc '^RELEASE_SMOKE$')
else
  NEED=11
fi
[ "$(grep -c "OK (" device-test.txt)" -ge "$NEED" ] || DEVICE_RC=1
# 性能基准：结果只供报告（tests/ci/perf_report.py），不影响上面整机测试的结论；重跑时用上次的结果，不再跑
if [ "$DEVICE_RC" -eq 0 ] && [ -z "$RERUN" ]; then
  ./tests/ci/run_perf_tests.sh || echo "性能基准未完整完成（不影响整机测试结果）"
fi
# R66（D-003S）：导出整机测试跑过的代码，做基线配置文件候选（只出文件，不影响结论）
[ -z "$RERUN" ] && { ./tests/ci/dump_profile.sh || echo "基线配置候选导出失败（不影响整机测试结果）"; }
# R66：R8 优化过的发布包装上去冷启动、看会不会闪退（放最后：会卸掉调试包和测试数据）
SMOKE_RC=0
if [ "$SMOKE_WANTED" = 1 ]; then
  ./tests/ci/release_smoke.sh | tee release-smoke.txt
  SMOKE_RC=${PIPESTATUS[0]}
  [ "$SMOKE_RC" -eq 0 ] || echo RELEASE_SMOKE >> device-failed.txt
fi
[ "$DEVICE_RC" -eq 0 ] && DEVICE_RC=$SMOKE_RC
echo "#完整" >> device-failed.txt
echo "===== 没过的（失败重跑时只跑这些）："; grep -v '^#' device-failed.txt || echo "（无）"
exit $DEVICE_RC
