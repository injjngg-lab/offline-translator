#!/usr/bin/env bash
# 用法：own_trigger.sh <触发文件> [推送前的提交]
# 这次推送里，本分支自己的提交（不算合并提交，也不算主开发分支/main 上已有的）有没有改触发文件：有 → 0，没有 → 1。
# 12-24：耳机线同步主开发分支，把别人改过的 run-e2e.txt 带了进来，差点白开一台机器跑 3 小时。
set -euo pipefail
F=$1; B=${2:-}
not=()
for r in origin/claude/project-thread-v3ymza origin/main; do git rev-parse -q --verify "$r" >/dev/null && not+=("$r"); done
if [ -n "$B" ] && [[ ! "$B" =~ ^0+$ ]]; then
  # 强推后旧提交可能不在本地，取一下；取不到就不排除它
  git cat-file -e "$B^{commit}" 2>/dev/null || git fetch -q origin "$B" 2>/dev/null || true
  git cat-file -e "$B^{commit}" 2>/dev/null && not+=("$B")
fi
c=$(git log --first-parent --no-merges --format=%h HEAD --not "${not[@]}" -- "$F")
[ -n "$c" ] && { echo "本分支改过 $F：$c"; exit 0; }
exit 1
