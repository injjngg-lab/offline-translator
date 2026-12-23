#!/usr/bin/env bash
# 在谷歌云临时大机器上跑“大规模翻译评测”（和 mt-big-eval.yml 同一套 run.txt、同一个 run_eval.py），
# 一台机器同时跑多片（每片 4 线程，和 GitHub 机器一样），省掉排队。输出 out-<模型>-<片>.jsonl 到当前目录 results/。
# 环境变量：HF_TOKEN（快模型原版要用）。
set -euo pipefail
cd "$(dirname "$0")/../.."
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l
sudo apt-get -qq update >/dev/null && sudo apt-get -qq install -y build-essential cmake python3-pip python3-venv curl git >/dev/null
python3 -m venv .venv && . .venv/bin/activate && pip -q install --upgrade pip >/dev/null
kv() { grep "^$1=" tests/mt_big/run.txt | cut -d= -f2- || true; }
NP=$(nproc); PAR=$(( NP / 4 )); [ $PAR -lt 1 ] && PAR=1
echo "机器 $NP 核，同时跑 $PAR 片"
ABIS="" ./scripts/fetch-deps.sh >/dev/null
mkdir -p results
t0=$(date +%s)
REL=https://github.com/injjngg-lab/offline-translator/releases/download/model-mirror
for m in $(kv models); do
  case $m in
    hy*|milmmt) [ -x build-host/mt_cli ] || { cmake -S tests/host -B build-host -DCMAKE_BUILD_TYPE=Release >/dev/null; cmake --build build-host -j$NP --target mt_cli >/dev/null; }
                CLI=build-host/mt_cli; KIND=hy; [ $m = milmmt ] && KIND=milmmt ;;
    vnx*) [ -d build-vnx ] || { cmake -S tests/host/vnx -B build-vnx -DCMAKE_BUILD_TYPE=Release >/dev/null; cmake --build build-vnx -j$NP --target vnx_ext >/dev/null; }
          CLI=$(find build-vnx/vnx-build -name voxnexus-mt-cli -type f | head -1); KIND=vnx ;;
  esac
  case $m in
    hy18) curl -fsSL --retry 5 -o model-$m.gguf $REL/Hy-MT3-1.8B-Q4_K_M.gguf ;;
    hy7bh) H=https://huggingface.co; R=kalle07/Hy-MT3-7B-heresy-ara-GGUF
           F=$(curl -fsSL $H/api/models/$R | python3 -c "import sys,json;fs=[s['rfilename'] for s in json.load(sys.stdin)['siblings'] if 'q4_k_m' in s['rfilename'].lower() and s['rfilename'].endswith('.gguf')];print(sorted(fs,key=len)[0])")
           curl -fsSL --retry 5 -o model-$m.gguf "$H/$R/resolve/main/$F" ;;
    milmmt) curl -fsSL --retry 5 -o model-$m.gguf https://huggingface.co/mradermacher/MiLMMT-46-4B-v1.0-GGUF/resolve/main/MiLMMT-46-4B-v1.0.Q4_K_M.gguf ;;
    vnxft) curl -fsSL --retry 5 -o model-$m.gguf $REL/VoxNexus-MT-0.6B-adult-r1-Q4_0.gguf ;;
    vnxbase|vnxlex) curl -fsSL --retry 5 -H "Authorization: Bearer $HF_TOKEN" -o model-$m.gguf \
                      https://huggingface.co/voxnexusai/VoxNexus-MT-0.6B-GGUF/resolve/main/VoxNexus-MT-0.6B-Q4_0.gguf ;;
  esac
  n=$(case $m in hy18|milmmt) kv shards ;; hy7bh) kv shards7 ;; *) kv shards_vnx ;; esac); n=${n:-4}
  pk=$(kv pick_$m); [ -z "$pk" ] && pk=$(kv pick)
  extra="--subset $(kv subset) --threads 4"; [ -n "$(kv dirs)" ] && extra="$extra --dirs $(kv dirs)"; [ -n "$pk" ] && extra="$extra --pick $pk"
  [ $m = vnxlex ] && extra="$extra --names"
  # 每片在自己的目录里跑：run_eval.py 的快模型分支把输入写到当前目录固定文件名 vnx_in.txt，同目录并行会互相覆盖（12-23 试跑 3 踩到：译文错位一句）
  W=$PWD; CLIA=$(readlink -f "$CLI")
  seq 1 $n | xargs -P $PAR -I{} sh -c "mkdir -p $W/shards/$m-{} && cd $W/shards/$m-{} && python3 $W/tests/mt_big/run_eval.py run $KIND $CLIA $W/model-$m.gguf $W/results/out-$m-{}_$n.jsonl --shard {}/$n $extra > $W/results/log-$m-{}.txt 2>&1 || echo 片 {} 失败"
  echo "$m 翻完：$(( $(date +%s) - t0 )) 秒"
done
if grep -q '^comet=1' tests/mt_big/run.txt; then
  pip -q install numpy "setuptools<70" unbabel-comet --extra-index-url https://download.pytorch.org/whl/cpu >/dev/null
  echo "翻译全部完成：$(( $(date +%s) - t0 )) 秒，开始 COMET" | tee -a results/timing.txt
  # 并行打分（用户 12-24 同意）：先单独下好模型，再按文件分多个进程，每个进程 4 线程；大文件先跑
  python3 -c 'from comet import download_model; download_model("Unbabel/wmt22-comet-da")' >/dev/null 2>&1
  CP=$(( $(nproc) / 4 )); [ $CP -lt 1 ] && CP=1
  ls -S results/out-*.jsonl | xargs -P $CP -I{} sh -c 'OMP_NUM_THREADS=4 MKL_NUM_THREADS=4 TOKENIZERS_PARALLELISM=false python3 tests/mt_big/run_eval.py comet {} > {}.comet.log 2>&1 || echo "打分失败 {}"'
  tail -q -n1 results/*.comet.log
fi
echo "全部完成：$(( $(date +%s) - t0 )) 秒" | tee -a results/timing.txt
