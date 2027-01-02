#!/usr/bin/env bash
# run-dev.sh —— dev 裸跑统一入口：先注入仓库根 .env，再启动模块。
#
# 背景（修《142》Q-Z23，2026-12-31）：
#   容器与 CI 侧的注入链**本来就存在**——全仓 `docker compose --env-file` 命中 30 处
#   （CI workflow 与 deploy/mac/up.sh 用 .env.apps / .env.infra，未入库）。
#   真正没有注入通道的是**本机裸跑**：全仓无 dotenv 依赖，Spring 不会原生读 .env。
#   本脚本把这条通道固化下来，为将来移除 72 处内联口令默认值做好前置。
#
# 用法：
#   bash scripts/run-dev.sh itxinfei-logistics-auth                 # mvn spring-boot:run
#   bash scripts/run-dev.sh itxinfei-logistics-auth -DskipTests     # 追加参数原样透传
#   bash scripts/run-dev.sh --dry itxinfei-logistics-auth           # 只打印将执行什么，不启动
#   bash scripts/run-dev.sh --env                                 # 只看注入链自检

set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HERE="$ROOT/scripts"

case "${1:-}" in
  --env)
    source "$HERE/dev-env.sh" --check
    exit $?
    ;;
  --dry)
    DRY=1
    shift
    ;;
  *)
    DRY=0
    ;;
esac

MODULE="${1:-}"
if [ -z "$MODULE" ]; then
  echo "用法: bash scripts/run-dev.sh [--dry|--env] <模块目录名> [maven 参数…]" >&2
  echo "可用模块:" >&2
  for d in "$ROOT"/itxinfei-logistics-*; do
    [ -f "$d/pom.xml" ] && echo "  $(basename "$d")" >&2
  done
  exit 2
fi
shift
if [ ! -f "$ROOT/$MODULE/pom.xml" ]; then
  echo "[run-dev] ✘ $MODULE 下没有 pom.xml，不是可运行模块" >&2
  exit 2
fi

# 注入凭据（source 而非子进程，否则导出的变量进不了本 shell）
source "$HERE/dev-env.sh" >/dev/null

if [ "$DRY" = "1" ]; then
  echo "[run-dev] 将执行： (cd $MODULE && mvn -q spring-boot:run $*)"
  echo "[run-dev] 注入自检：以下凭据键已在环境中（只报键名与长度）"
  for k in MYSQL_PASSWORD MYSQL_ROOT_PASSWORD REDIS_PASSWORD RABBITMQ_PASSWORD RABBITMQ_MGMT_PASSWORD NACOS_PASSWORD MINIO_ACCESS_KEY MINIO_SECRET_KEY; do
    v="${!k:-}"
    [ -n "$v" ] && echo "  · $k 已注入（长度 ${#v}）" || echo "  · $k ✘ 未注入"
  done
  exit 0
fi

echo "[run-dev] 启动 $MODULE（凭据来自 $ROOT/.env）" >&2
cd "$ROOT/$MODULE" || exit 1
exec mvn -q spring-boot:run "$@"
