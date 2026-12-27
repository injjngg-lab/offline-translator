#!/usr/bin/env bash
# 花 API 额度的工作流的触发把关：同一份触发文件（卷子、评测配置）只花一次钱。
#   api_trigger_guard.sh <触发文件> <工作流名>          输出 run=true/false（写进 $GITHUB_OUTPUT）
#   api_trigger_guard.sh --line <触发文件> <工作流名>   输出一行指纹记录（跑完写进 test-records/api-fingerprints.txt）
# 不跑的情况：推送到主开发分支或 main（合并进来的都在本线分支跑过）；test-records/api-fingerprints.txt 已有这份触发文件的指纹
# （在别的分支跑过、结果已记录，合批分支带过来的也一样）；触发文件和主开发分支一样或这次推送没变。手动触发照跑。
MAIN=claude/project-thread-v3ymza; REC=test-records/api-fingerprints.txt
fp() { git show "HEAD:$1" 2>/dev/null | grep -v '^\s*#' | sha256sum | cut -c1-16; }
if [ "$1" = "--line" ]; then echo "$3 $(fp "$2") $(date -u +%F) 云端运行 ${GITHUB_RUN_ID:-本机}"; exit 0; fi
f="$1"; w="$2"
no() { echo "run=false"; echo "$1" >&2; exit 0; }
[ "${EVENT:-push}" != "push" ] && { echo "run=true"; exit 0; }
case "${GITHUB_REF_NAME}" in "$MAIN"|main) no "主开发分支 / main 不自动跑（只手动触发）";; esac
k="$w $(fp "$f")"
[ -f "$REC" ] && grep -q "^$k " "$REC" && no "这份触发文件已经跑过（$REC 有记录），不再花钱"
new=$(git show "HEAD:$f" 2>/dev/null || true)
same() { [ "$new" = "$(git show "$1:$f" 2>/dev/null || echo "__none__")" ]; }
git fetch -q --depth=1 origin "$MAIN" 2>/dev/null && same FETCH_HEAD && no "触发文件和主开发分支一样，不跑"
if [ -n "${BEFORE:-}" ] && [ "${BEFORE}" != "0000000000000000000000000000000000000000" ]; then
  git fetch -q --depth=1 origin "$BEFORE" 2>/dev/null && same "$BEFORE" && no "触发文件这次没变，不跑"
fi
echo "run=true"
