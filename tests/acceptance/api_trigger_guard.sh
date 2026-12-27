#!/usr/bin/env bash
# 花 API 额度的工作流的触发把关：只有“本分支自己改了触发文件”才跑。
# 推送里触发文件的内容和主开发分支一样（合并主开发分支、从主开发分支重开分支带过来的），或和推送前一样，就不跑；手动触发照跑。
# 用法：api_trigger_guard.sh <触发文件>   输出 run=true/false（写进 $GITHUB_OUTPUT）
f="$1"; MAIN=claude/project-thread-v3ymza
if [ "${EVENT:-push}" != "push" ]; then echo "run=true"; exit 0; fi
new=$(git show "HEAD:$f" 2>/dev/null || true)
same() { [ "$new" = "$(git show "$1:$f" 2>/dev/null || echo "__none__")" ]; }
if [ "${GITHUB_REF_NAME}" != "$MAIN" ] && [ "${GITHUB_REF_NAME}" != "main" ]; then
  git fetch -q --depth=1 origin "$MAIN" 2>/dev/null && same FETCH_HEAD && { echo "run=false"; echo "触发文件和主开发分支一样，不跑" >&2; exit 0; }
fi
if [ -n "${BEFORE:-}" ] && [ "${BEFORE}" != "0000000000000000000000000000000000000000" ]; then
  git fetch -q --depth=1 origin "$BEFORE" 2>/dev/null && same "$BEFORE" && { echo "run=false"; echo "触发文件这次没变，不跑" >&2; exit 0; }
fi
echo "run=true"
