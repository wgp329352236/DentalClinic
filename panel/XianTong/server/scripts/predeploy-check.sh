#!/usr/bin/env bash
# 部署前检查：先看《部署记录》确认线上版本与回滚点，再探一次线上实况。
# 用法：server/scripts/predeploy-check.sh [--no-remote] [条数]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
DOC="$ROOT/doc/部署记录.md"
HOST="${DEPLOY_HOST:-39.97.234.241}"
LIMIT=3
REMOTE=1
for arg in "$@"; do
  case "$arg" in
    --no-remote) REMOTE=0 ;;
    ''|*[!0-9]*) ;;
    *) LIMIT="$arg" ;;
  esac
done

[ -f "$DOC" ] || { echo "缺少部署记录：$DOC" >&2; exit 1; }

echo "══════ 1. 记录中的「当前线上状态」 ══════"
sed -n '/^## 1\. 当前线上状态/,/^## 2\./p' "$DOC" | sed '$d'

echo "══════ 2. 最近 $LIMIT 条部署记录 ══════"
grep -m "$LIMIT" '^### ' "$DOC" | sed 's/^### /  /'

[ "$REMOTE" -eq 1 ] || exit 0

echo "══════ 3. 线上实况（$HOST） ══════"
ssh -o BatchMode=yes -o ConnectTimeout=8 "root@$HOST" '
  echo "服务: $(systemctl is-active spring_DentalClinic)  监听: $(ss -ltn | grep -c ":8090") 条"
  ls -la --time-style=+%Y-%m-%d\ %H:%M /www/jar/server-all.jar /www/wwwroot/dentalclinic/index.html
  echo "可用回滚 jar:"; ls -1t /www/jar/server-all.jar.bak_* 2>/dev/null | head -3
  echo "最近库备份:";   ls -1t /root/*.dump 2>/dev/null | head -3
' || echo "（SSH 不可达，跳过线上探测）"
