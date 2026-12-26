#!/usr/bin/env bash
# 按 App 的目录结构准备全部模型：<输出目录>/<模型包 id>/...（与 ModelManager 解压后的结构相同）
# 离线翻译模型从 Hugging Face 下载，文件名通过 API 查询，并检查 App 里的默认地址是否有效。
set -euo pipefail
OUT="${1:?用法：prepare_models.sh 输出目录}"
cd "$(dirname "$0")/../.."
mkdir -p "$OUT"
grep -v '^#' tests/model_urls.txt | while IFS=$'\t' read -r id url fallback; do
  [ -z "$id" ] && continue
  mkdir -p "$OUT/$id"
  name=$(basename "$url")
  marker="$OUT/$id/.got-$name"
  [ -f "$marker" ] && continue
  echo "下载 $id: $name"
  if [[ "$name" == *.tar.bz2 ]]; then
    # 先存成文件再解压：大文件下到一半断线能重试（边下边解压断了就只能整个失败）
    curl -fsSL --retry 4 --retry-all-errors -o "$OUT/.part.tar.bz2" "$url"
    tar xjf "$OUT/.part.tar.bz2" -C "$OUT/$id"
    rm -f "$OUT/.part.tar.bz2"
  elif ! curl -fsSL --retry 4 --retry-all-errors -o "$OUT/$id/$name" "$url"; then
    # 第三列：正式文件还没传上去时用的测试替身（同结构的模型），存成正式文件名，留标记方便看出来
    [ -n "${fallback:-}" ] || { echo "下载失败：$url"; exit 1; }
    echo "$id 的正式文件还下载不到，先用测试替身：$fallback"
    curl -fsSL -o "$OUT/$id/$name" "$fallback"
    echo "$fallback" > "$OUT/$id/.fallback"
  fi
  touch "$marker"
done
for f in "$OUT"/*/.fallback; do
  [ -f "$f" ] || continue
  echo "::warning::模型包 $(basename "$(dirname "$f")") 用的是测试替身 $(cat "$f")（正式文件传好后删掉 tests/model_urls.txt 的第三列）"
done

# 看上下文的打分小模型（intimacy-ft = 第三版 intimacy-me5s-pair3）在模拟器测试里用的对照分（torch 算的 ref.json）和线性头：
# 线性头和 App 的 assets/intimacy/ft-meta.json 里的相同（D-009 起正式文件已在 model-mirror，不再用测试替身）
mkdir -p "$OUT/intimacy-test"
if [ ! -s "$OUT/intimacy-test/head.json" ]; then
  curl -fsSL "https://github.com/injjngg-lab/offline-translator/releases/download/intimacy-exp/head-me5s-pair3.tar.gz" | tar xz -C "$OUT/intimacy-test"
fi
# D-010：越南语专用那份（intimacy-ft-javi = intimacy-me5b-javi1，e5-base 768 维）的对照分和线性头
mkdir -p "$OUT/intimacy-test-javi"
if [ ! -s "$OUT/intimacy-test-javi/head.json" ]; then
  curl -fsSL "https://github.com/injjngg-lab/offline-translator/releases/download/intimacy-exp/head-me5b-javi1.tar.gz" | tar xz -C "$OUT/intimacy-test-javi"
fi

# 离线翻译模型
mkdir -p "$OUT/mt"
if [ ! -s "$OUT/mt/translator.gguf" ]; then
  files=$(curl -fsSL "https://huggingface.co/api/models/tencent/Hy-MT3-1.8B-GGUF" | python3 -c "import sys,json; print('\n'.join(s['rfilename'] for s in json.load(sys.stdin)['siblings']))")
  echo "Hugging Face 上的文件："; echo "$files"
  q4=$(echo "$files" | grep -i 'q4_k_m.*\.gguf$' | head -1)
  [ -n "$q4" ] || { echo "找不到 Q4_K_M 文件"; exit 1; }
  echo "MT_FILE=$q4" | tee -a "${GITHUB_ENV:-/dev/null}"
  curl -fsSL -o "$OUT/mt/translator.gguf" "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/$q4"
fi

# App 里写死的默认下载地址是否有效（标准档 Hy-MT3-1.8B Q4_K_M、高质量档 Hy-MT3-7B Q4_K_M、旧版默认）
# 自动化测试用的就是标准档同款 Hy-MT3-1.8B Q4_K_M，这里只检查其余地址能否访问
: > "$OUT/mt-default-url.txt"
for default_url in $(grep -o 'https://huggingface.co/tencent/Hy-MT[23][^"]*' app/src/main/java/com/offlinetranslator/app/core/Settings.kt | sort -u); do
  code=$(curl -s -o /dev/null -w '%{http_code}' -I -L "$default_url")
  echo "App 默认翻译模型地址 $default_url -> HTTP $code" | tee -a "$OUT/mt-default-url.txt"
done

for d in "$OUT"/*/; do touch "$d/.done"; rm -f "$d"/.got-*; done
du -sh "$OUT"/*
