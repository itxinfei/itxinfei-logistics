#!/usr/bin/env bash
# ⚠️ 服务器执行版收编（2026-12-23 于 88 实跑通过）。凭据经环境变量（REDIS_PASS/ADMIN_PASS，真源《57》）——入库前确认无明文。
# 等待应用栈就绪后自动跑 forms 主链冒烟（《116》DoD#2/#3）
# 用法: bash wait_and_smoke.sh [最长等待秒数=600]
# 放置位置: 88:~/sql-pending/；应用栈起好后（或手动触发）执行即可，零参数。
MAX=${1:-600}
WAITED=0
while [ $WAITED -lt $MAX ]; do
  if timeout 3 bash -c "echo > /dev/tcp/127.0.0.1/8760" 2>/dev/null; then
    echo "8760 OPEN，等待 auth/gateway 稳定 25s 后开始冒烟…"
    sleep 25
    bash ~/sql-pending/smoke_forms_20261222.sh http://127.0.0.1:8760
    exit $?
  fi
  sleep 10; WAITED=$((WAITED+10)); echo "waiting… ${WAITED}s"
done
echo "超时（${MAX}s）内 8760 未就绪——应用栈未起或网关未部署，检查 docker compose -f ~/xinfei-apps/docker-compose.min.yml ps"
