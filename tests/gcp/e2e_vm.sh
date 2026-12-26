#!/usr/bin/env bash
# 在谷歌云临时大机器上跑“整链路测试”（和 .github/workflows/speech-e2e-bench.yml 同一套：识别 → 翻译 → 打分 → 合并报告）。
# GitHub 上的瓶颈：识别最多 6 片并行要排队，翻译每个语言/条件组只有一个 4 核作业（英语全量单作业 284 分钟）。
# 这里在一台机器上把“语言×识别分片”和“语言×翻译条件组”都铺开跑，每个进程 4 线程。
# 参数从 tests/gcp/run-e2e.txt 读，写法和 tests/speech_e2e/run-bench.txt 一样（langs= label= shards= limit_real= comet= conds= mt_groups= …）。
# 产物放 results/：bench-<label>-gcp-report.md、-summary.json、-detail.tar.gz、timing.txt、各步日志。
set -uo pipefail
cd "$(dirname "$0")/../.."
W=$PWD
CFG=${BENCH_CFG:-tests/gcp/run-e2e.txt}
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l
T0=$(date +%s); stamp() { echo "[$(( $(date +%s) - T0 ))s] $*" | tee -a results/timing.txt; }
mkdir -p results/logs; ln -sfn results/logs logs   # 日志直接放结果目录，没跑完被取回时也能看到
get() { grep -oP "^$1=\K.*" "$CFG" 2>/dev/null | tail -1 || true; }
LANGS=$(get langs); LANGS=${LANGS:-"zh en ja ko vi th lo"}
LABEL=$(get label); LABEL=${LABEL:-base}-gcp
SH=$(get shards); SH=${SH:-4}
LIM=$(get limit_real); LIM=${LIM:-0}
CO=$(get comet); CO=${CO:-true}
CONDS=$(get conds); CONDS=${CONDS:-clean,phone,noisy}
MG=$(get mt_groups); MR=$(get mt_rates); MT_TIERS=$(get mt_tiers)
SP=$(get synth_pkg); SP=${SP:-synth}
export E2E_ASR_OVERRIDE="$(get asr_override)" E2E_QUIET="$(get quiet)" E2E_ENSEMBLE="$(get ensemble)" \
       E2E_ZH_NUM="$(get zh_num)" E2E_QUIET_SWEEP="$(get quiet_sweep)" E2E_FT_TAG="$(get ft_tag)"
[ -z "$E2E_FT_TAG" ] && unset E2E_FT_TAG
NP=$(nproc); P=$(( NP / 4 )); [ $P -lt 1 ] && P=1
REL=https://github.com/injjngg-lab/offline-translator/releases/download
B=https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models
stamp "机器 $NP 核；配置 $CFG：langs=$LANGS label=$LABEL shards=$SH limit_real=$LIM comet=$CO conds=$CONDS mt_groups=${MG:-全部} mt_tiers=${MT_TIERS:-默认}"

sudo apt-get -qq update >/dev/null
sudo apt-get -qq install -y build-essential cmake git curl python3-venv python3-dev zstd bzip2 xz-utils >/dev/null || { echo "装工具失败"; exit 2; }
python3 -m venv ~/venv && . ~/venv/bin/activate
pip -q install --upgrade pip >/dev/null
pip -q install sherpa-onnx==2.0.4 numpy scipy soundfile pypinyin jieba huggingface_hub >/dev/null || { echo "装 Python 包失败"; exit 2; }
[ -f ~/.hf ] && export HF_TOKEN=$(cat ~/.hf)
stamp "工具装好"

# ---------- 数据和识别模型 ----------
dl() { curl -fsSL --retry 5 "$1"; }
dl $REL/speech-e2e/noise-bank.tar.gz | tar xz || { echo "噪声库下载失败"; exit 3; }
dl $REL/speech-e2e/scene-bank.tar.gz | tar xz || echo "（没有场景库，scene_* 条件会退回人声嘈杂）"
mkdir -p models && curl -fsSL -o models/silero_vad.onnx "$B/silero_vad.onnx"
for L in $LANGS; do
  mkdir -p data/$L/real data/$L/synth
  dl $REL/speech-e2e/real-$L.tar.gz | tar xz -C data/$L/real || { echo "real-$L 下载失败"; exit 3; }
  dl $REL/speech-e2e/$SP-$L.tar.gz | tar xz -C data/$L/synth || echo "（还没有 $SP-$L，只测真人录音）"
  for m in $(python3 -c "import sys;sys.path.insert(0,'tests/speech_e2e');import app_chain as a;print(' '.join(a.models_needed('$L')))"); do
    [ -d models/$m ] && continue
    u=$(python3 -c "import sys;sys.path.insert(0,'tests/speech_e2e');import app_chain as a;print(a.model_url('$m'))")
    echo "下载 $m"
    case "$u" in
      hf:*) python3 -c "import sys;from pathlib import Path;sys.path.insert(0,'tests/speech_e2e');import app_chain as a,hims_asr as h;h.fetch_hf('${u#hf:}',a.hf_inc('$m'),Path('models/$m'));a.finish_pack('$m','models/$m')" || { echo "$m 下载失败"; exit 3; } ;;
      *) (cd models && curl -fsSL --retry 5 "$u" | tar xj) || { echo "$m 下载失败"; exit 3; } ;;
    esac
  done
done
find models -name test_wavs -type d -exec rm -rf {} + 2>/dev/null
stamp "数据和识别模型好了：$(du -sh data models | tr '\n' ' ')"

# ---------- 翻译模型、编译、打分工具：都提前备好，快测要用 ----------
curl -fsSL --retry 5 -o model.gguf $REL/model-mirror/Hy-MT3-1.8B-Q4_K_M.gguf || { echo "翻译模型下载失败"; exit 4; }
if echo " $LANGS " | grep -qE ' (zh|lo) ' && [ "$(get molo)" != 0 ]; then
  U=$(grep -oP 'https://huggingface\.co/[^"]*MiLMMT[^"]*\.gguf' app/src/main/java/com/offlinetranslator/app/model/ModelCatalog.kt | head -1)
  curl -fsSL --retry 5 -o lo.gguf "$U" || echo "（老挝语专用翻译模型下载失败，中/老挝按 1.8B 翻）"
fi
ABIS="" ./scripts/fetch-deps.sh >/dev/null || { echo "依赖下载失败"; exit 4; }
cmake -S tests/host -B build-host -DCMAKE_BUILD_TYPE=Release >/dev/null && cmake --build build-host -j$NP --target mt_cli intimacy_cli >/dev/null || { echo "编译失败"; exit 4; }
# 打分工具装在单独的环境里，免得它带的旧版 numpy 影响识别。版本要写明：只写 numpy 时 pip 会退到很老的 comet，装不上（12-25 快测抓到）
SCORE_PY=$(command -v python3)
if [ "$CO" = true ]; then
  python3 -m venv ~/score && ~/score/bin/pip -q install "setuptools<70" "pyarrow<17" "numpy<2" scipy soundfile pypinyin jieba "unbabel-comet>=2.2" whisper-normalizer \
    --extra-index-url https://download.pytorch.org/whl/cpu >/dev/null || { echo "装打分工具失败"; exit 4; }
  SCORE_PY=~/score/bin/python3
  $SCORE_PY -c 'from comet import download_model; download_model("Unbabel/wmt22-comet-da")' >/dev/null 2>&1 || { echo "COMET 模型下载失败"; exit 4; }
else
  pip -q install whisper-normalizer >/dev/null
fi
export SCORE_PY CO MR NOISE_BANK=noise SCENE_BANK=scene CONDS LIM TIERS1="${MT_TIERS:-standard}"
stamp "翻译模型、编译、打分工具好了"

# ---------- 快测：每个语言几句话走完 识别→翻译→打分，不过就停，不铺开（用户 12-25：先快测，没问题再完整测试） ----------
mkdir -p results/smoke
for L in $LANGS; do echo $L; done | xargs -P $P -I{} sh -c '
  D=results/smoke
  { python3 tests/speech_e2e/e2e_bench.py asr --lang {} --data data/{} --models models --threads 4 --smoke 3 --limit-real "$LIM" --conds "$CONDS" --out $D/asr-{}.jsonl &&
    python3 tests/speech_e2e/e2e_bench.py mt --lang {} --mt-cli build-host/mt_cli --model model.gguf --threads 4 $([ -f lo.gguf ] && echo --model-lo lo.gguf) \
      --mt-tiers "$TIERS1" --out $D/mt-{}.jsonl $D/asr-{}.jsonl &&
    OMP_NUM_THREADS=4 MKL_NUM_THREADS=4 TOKENIZERS_PARALLELISM=false $SCORE_PY tests/speech_e2e/e2e_bench.py score --out-dir $D/score-{} \
      $([ "$CO" = true ] && echo --comet) $D/asr-{}.jsonl $D/mt-{}.jsonl; } > logs/smoke-{}.txt 2>&1 || { echo "快测 {} 中途出错："; tail -15 logs/smoke-{}.txt; exit 1; }
  python3 tests/gcp/smoke_check.py e2e $([ "$CO" = true ] && echo --comet) $D/asr-{}.jsonl $D/mt-{}.jsonl $D/score-{}' || { stamp "快测没过，不跑完整测试"; exit 5; }
stamp "快测过了"
[ "$(get smoke_only)" = 1 ] && { stamp "只要求快测，到此为止"; exit 0; }

# ---------- 识别：语言×分片铺开 ----------
mkdir -p results/asr; ln -sfn results/asr asr   # 放结果目录里：机器被回收时，已识别/翻译的部分也取得回来
for L in $LANGS; do for k in $(seq 1 $SH); do echo "$L $k"; done; done > asr-jobs.txt
export NOISE_BANK=noise SCENE_BANK=scene SH LIM CONDS W
xargs -P $P -L1 sh -c 'python3 tests/speech_e2e/e2e_bench.py asr --lang $0 --data data/$0 --models models --threads 4 \
  --shard $1/$SH --limit-real $LIM --conds "$CONDS" --out asr/asr-$0-$1.jsonl > logs/asr-$0-$1.txt 2>&1 || echo "识别 $0 片 $1 失败"' < asr-jobs.txt
stamp "识别完成"

# ---------- 翻译：语言×条件组铺开 ----------
# 没写 mt_groups 时按声学条件一组一组拆开（上文只在同一条件同一段对话里传，拆开不影响结果）
if [ -z "$MG" ]; then
  MG="$(echo "$CONDS" | tr ',' ' ') $(python3 -c "import sys;sys.path.insert(0,'tests/speech_e2e');import e2e_bench as e;c=set('$CONDS'.split(','));print(','.join(x for x in e.ALL_CONDS if x not in c))")"
fi
: > mt-jobs.txt
# 按 语言 × 条件组 × 档位 拆开并行（上文按 档位+条件 各自累积，拆开不影响结果；正确原文的译文每个作业各算一份）
for L in $LANGS; do i=0; for g in $MG; do for t in $(echo "${MT_TIERS:-standard}" | tr ',' ' '); do i=$((i+1)); echo "$L $i $g $t" >> mt-jobs.txt; done; done; done
xargs -P $P -L1 sh -c 'python3 tests/speech_e2e/e2e_bench.py mt --lang $0 --mt-cli build-host/mt_cli --model model.gguf --threads 4 \
  $([ -f lo.gguf ] && echo --model-lo lo.gguf) --mt-conds "$2" --mt-tiers "$3" $([ -n "$MR" ] && echo --mt-rates "$MR") \
  --out asr/mt-$0-$1.jsonl asr/asr-$0-*.jsonl > logs/mt-$0-$1.txt 2>&1 || echo "翻译 $0 组 $1（$2 $3）失败"' < mt-jobs.txt
stamp "翻译完成"

# ---------- 打分：每个语言一个进程 ----------
mkdir -p s
for L in $LANGS; do echo $L; done | xargs -P $P -I{} sh -c '
  L={}; FILES=$(python3 -c "
import json; m=json.load(open(\"app/src/main/assets/intimacy/ft-meta.json\")); l=m.get(\"langs\",{}).get(\"$L\")
print(\"\" if l is None else (m[\"models\"][l[\"model\"]][\"file\"] if l.get(\"model\") else m[\"model\"]))")
  if [ -n "$FILES" ]; then mkdir -p ftm-$L; for f in $FILES; do curl -fsSL --retry 5 -o ftm-$L/$f '$REL'/model-mirror/$f; done
    export INTIMACY_CLI=$PWD/build-host/intimacy_cli INTIMACY_MODELS_DIR=$PWD/ftm-$L; fi
  OMP_NUM_THREADS=4 MKL_NUM_THREADS=4 TOKENIZERS_PARALLELISM=false $SCORE_PY tests/speech_e2e/e2e_bench.py score --out-dir s/score-$L \
    $([ "'$CO'" = true ] && echo --comet) asr/asr-$L-*.jsonl $(ls asr/mt-$L-*.jsonl 2>/dev/null) > logs/score-$L.txt 2>&1 || echo "打分 $L 失败"'
stamp "打分完成"

python3 tests/speech_e2e/compare.py merge s results/bench-$LABEL-report.md results/bench-$LABEL-summary.json
python3 tests/speech_e2e/compare.py diff tests/speech_e2e/baseline.json results/bench-$LABEL-summary.json >> results/bench-$LABEL-report.md || true
tar czf results/bench-$LABEL-detail.tar.gz -C s .
stamp "全部完成"
