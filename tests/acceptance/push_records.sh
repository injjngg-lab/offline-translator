#!/usr/bin/env bash
# 云端工作流把测试记录提交回本分支：撞上别的自动提交（INDEX.md、manifest.json 冲突）就拿最新的分支重新同步一遍再推，最多 4 次。
# 用法：push_records.sh <记录名> <提交说明> <文件...>
T="$1"; MSG="$2"; shift 2
B="${GITHUB_REF_NAME}"
git config user.name "github-actions[bot]"; git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
mkdir -p /tmp/rec-src && cp "$@" /tmp/rec-src/
for i in 1 2 3 4; do
  git fetch -q origin "$B" && git reset -q --hard FETCH_HEAD || { sleep $((i*10)); continue; }
  python3 tests/acceptance/sync_records.py --local "$T" /tmp/rec-src/* || true
  [ -n "${FP_LINE:-}" ] && echo "$FP_LINE" >> test-records/api-fingerprints.txt   # 这份触发文件跑过了，别的分支带过去不再花钱
  python3 tests/acceptance/redact.py --fix || true
  git add test-records && git commit -qm "$MSG" || exit 0
  git push -q origin "HEAD:$B" && exit 0
  sleep $((i*10))
done
echo "测试记录推送失败（结果仍在本次运行的附件里）" >&2
