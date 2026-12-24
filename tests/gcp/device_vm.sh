#!/usr/bin/env bash
# 在谷歌云临时 Intel 大机器（开了嵌套虚拟化）上跑“安卓模拟器测试”，步骤和 android.yml 的同名任务一致：
# 准备模型 → 编译 x86_64 调试包/测试包/发布包 → 起 API 34 模拟器（核数、内存比 GitHub 多）→ tests/ci/run_device_tests.sh。
# 产物放 out/：device-test.txt device-log.txt release-smoke* shots/ perf 结果。
# 环境变量：EMU_CORES（默认 8）、EMU_RAM（默认 8192）。
set -uo pipefail
cd "$(dirname "$0")/../.."
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l
T0=$(date +%s); stamp() { echo "[$(( $(date +%s) - T0 ))s] $*"; }
NP=$(nproc)
stamp "机器 $NP 核；装工具"
sudo apt-get -qq update >/dev/null
sudo apt-get -qq install -y openjdk-17-jdk-headless bzip2 xz-utils zstd unzip curl git python3 cmake ninja-build qemu-kvm libpulse0 libgl1 libnss3 libxcomposite1 libxcursor1 libxi6 libxtst6 libasound2t64 >/dev/null 2>&1 \
  || sudo apt-get -qq install -y openjdk-17-jdk-headless bzip2 xz-utils zstd unzip curl git python3 cmake ninja-build qemu-kvm libpulse0 libgl1 libnss3 >/dev/null
sudo chmod 666 /dev/kvm || { echo "没有 /dev/kvm（嵌套虚拟化没开？）"; exit 2; }
export ANDROID_HOME=$HOME/android-sdk ANDROID_SDK_ROOT=$HOME/android-sdk
mkdir -p $ANDROID_HOME/cmdline-tools
curl -fsSL -o /tmp/clt.zip https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip -q /tmp/clt.zip -d /tmp/clt && mv /tmp/clt/cmdline-tools $ANDROID_HOME/cmdline-tools/latest
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH
yes | sdkmanager --licenses >/dev/null 2>&1
sdkmanager "platform-tools" "emulator" "platforms;android-36" "system-images;android-34;google_apis;x86_64" >/dev/null
stamp "工具装好"
./tests/ci/prepare_models.sh models || { echo "模型准备失败"; exit 4; }
rm -rf models/asr-th
./scripts/fetch-deps.sh >/dev/null || { echo "依赖下载失败"; exit 5; }
stamp "模型和依赖好了"
./gradlew --no-daemon --max-workers=$NP assembleDebug assembleDebugAndroidTest assembleRelease -Pabis=x86_64 -q || { echo "编译失败"; exit 3; }
stamp "编译好了"
echo no | avdmanager create avd -n ci -k "system-images;android-34;google_apis;x86_64" -d pixel_6 >/dev/null
CFG=$HOME/.android/avd/ci.avd/config.ini
sed -i '/^disk.dataPartition.size/d;/^hw.ramSize/d;/^hw.cpu.ncore/d' $CFG
printf 'disk.dataPartition.size=16G\nhw.ramSize=%s\nhw.cpu.ncore=%s\n' "${EMU_RAM:-8192}" "${EMU_CORES:-8}" >> $CFG
nohup emulator -avd ci -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -camera-back none -no-snapshot -memory "${EMU_RAM:-8192}" -cores "${EMU_CORES:-8}" > emulator.log 2>&1 &
adb wait-for-device
for i in $(seq 180); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
stamp "模拟器起来了"
./tests/ci/run_device_tests.sh models; RC=$?
stamp "整机测试结束，退出码 $RC"
mkdir -p out && cp -r device-test.txt device-log.txt release-smoke* shots perf-*.json perf*.txt out/ 2>/dev/null
adb emu kill >/dev/null 2>&1
exit $RC
