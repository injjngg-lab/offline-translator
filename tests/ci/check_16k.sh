#!/usr/bin/env bash
# 审查 P1（R43 的 K2）：列出发布包里每个原生库的可加载段对齐。小于 16 KB（0x4000）的在 16 KB 页的手机上加载不了。
# 只报告、不让打包失败：第三方预编译库要等上游给出对齐的版本。
set -u
apk=$(ls app/build/outputs/apk/release/*.apk 2>/dev/null | head -1)
[ -z "$apk" ] && { echo "没找到发布包，跳过"; exit 0; }
tmp=$(mktemp -d)
unzip -q -o "$apk" 'lib/*' -d "$tmp" || { echo "包里没有原生库，跳过"; exit 0; }
bad=0
while IFS= read -r so; do
  al=$(readelf -lW "$so" 2>/dev/null | awk '$1=="LOAD"{print $NF}' | sort -u | tr '\n' ' ')
  ok=1
  for a in $al; do [ $((a)) -lt 16384 ] && ok=0; done
  if [ "$ok" = 1 ]; then echo "已对齐  ${so#$tmp/}  $al"; else echo "未对齐  ${so#$tmp/}  $al"; bad=$((bad+1)); fi
done < <(find "$tmp/lib" -name '*.so' | sort)
echo "未按 16 KB 对齐的原生库：$bad 个"
rm -rf "$tmp"
exit 0
