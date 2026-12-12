#!/usr/bin/env bash
# 按 App 的目录结构准备全部模型：<输出目录>/<模型包 id>/...（与 ModelManager 解压后的结构相同）
# 离线翻译模型从 Hugging Face 下载，文件名通过 API 查询，并检查 App 里的默认地址是否有效。
set -euo pipefail
OUT="${1:?用法：prepare_models.sh 输出目录}"
cd "$(dirname "$0")/../.."
mkdir -p "$OUT"
grep -v '^#' tests/model_urls.txt | while IFS=$'\t' read -r id url; do
  [ -z "$id" ] && continue
  mkdir -p "$OUT/$id"
  name=$(basename "$url")
  marker="$OUT/$id/.got-$name"
  [ -f "$marker" ] && continue
  echo "下载 $id: $name"
  if [[ "$name" == *.tar.bz2 ]]; then
    curl -fsSL "$url" | tar xj -C "$OUT/$id"
  else
    curl -fsSL -o "$OUT/$id/$name" "$url"
  fi
  touch "$marker"
done

# 与 App 的 ModelManager.cleanup 一致：Kokoro 包里的 jieba 词典（dict/）和英式英语词典用不到，删掉省空间
rm -rf "$OUT"/tts-kokoro-zh/*/dict "$OUT"/tts-kokoro-zh/*/lexicon-gb-en.txt

# 离线翻译模型
mkdir -p "$OUT/mt"
if [ ! -s "$OUT/mt/translator.gguf" ]; then
  files=$(curl -fsSL "https://huggingface.co/api/models/tencent/Hy-MT2-1.8B-GGUF" | python3 -c "import sys,json; print('\n'.join(s['rfilename'] for s in json.load(sys.stdin)['siblings']))")
  echo "Hugging Face 上的文件："; echo "$files"
  q4=$(echo "$files" | grep -i 'q4_k_m.*\.gguf$' | head -1)
  [ -n "$q4" ] || { echo "找不到 Q4_K_M 文件"; exit 1; }
  echo "MT_FILE=$q4" | tee -a "${GITHUB_ENV:-/dev/null}"
  curl -fsSL -o "$OUT/mt/translator.gguf" "https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/main/$q4"
fi

# App 里写死的默认下载地址是否有效（标准档 1.8B Q6_K、高质量档 7B Q4_K_M、旧版默认 1.8B Q4_K_M）
# 注意：自动化测试使用的翻译模型仍是上面的 1.8B Q4_K_M（CI 速度），这里只检查地址能否访问
: > "$OUT/mt-default-url.txt"
for default_url in $(grep -o 'https://huggingface.co/tencent/Hy-MT2[^"]*' app/src/main/java/com/offlinetranslator/app/core/Settings.kt | sort -u); do
  code=$(curl -s -o /dev/null -w '%{http_code}' -I -L "$default_url")
  echo "App 默认翻译模型地址 $default_url -> HTTP $code" | tee -a "$OUT/mt-default-url.txt"
done

for d in "$OUT"/*/; do touch "$d/.done"; rm -f "$d"/.got-*; done
du -sh "$OUT"/*
