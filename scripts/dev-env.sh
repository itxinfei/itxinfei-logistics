#!/usr/bin/env bash
# dev-env.sh —— 把仓库根 .env 注入当前 shell，供 dev 裸跑（mvn spring-boot:run / java -jar / IDE 终端）使用。
#
# 为什么需要它（修《142》Q-Z23）：
#   「本地 .env 作为凭据源」是 CLAUDE.md 硬事实 9 与 Q-Y13 的既定口径，但实测 Spring Boot
#   **不会原生读取 .env**（全仓无 dotenv 依赖、compose 无 env_file），且原先 .env 连
#   MYSQL_PASSWORD / REDIS_PASSWORD / RABBITMQ_PASSWORD / NACOS_PASSWORD 等 7 个键都没有——
#   所以当时能起服务靠的只是各 yml 里的内联默认值。本脚本把注入这一环真正接上。
#
# 用法：
#   source scripts/dev-env.sh          # 注入到当前 shell（必须 source，子进程执行无效）
#   bash scripts/dev-env.sh --check     # 只自检：列出会注入哪些键（不显示取值）
#
# 安全：只做 KEY=VALUE 赋值，绝不 eval / source 用户文件内容，避免 .env 里的意外代码被执行。

set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
ENV_FILE="$ROOT/.env"

if [ ! -f "$ENV_FILE" ]; then
  echo "[dev-env] ✘ 找不到 $ENV_FILE —— 注入未执行，请勿视为已生效。" >&2
  echo "[dev-env]   请先：cp $ROOT/.env.example $ENV_FILE 并填入本机真实值。" >&2
  return 1 2>/dev/null || exit 1
fi

loaded=0
skipped=0
while IFS= read -r line || [ -n "$line" ]; do
  case "$line" in
    ''|\#*) continue ;;
  esac
  key="${line%%=*}"
  val="${line#*=}"
  # 键名必须是合法环境变量名，否则整行跳过（不猜、不执行）
  if ! printf '%s' "$key" | grep -qE '^[A-Za-z_][A-Za-z0-9_]*$'; then
    skipped=$((skipped + 1))
    continue
  fi
  key="$(printf '%s' "$key" | tr -d '[:space:]')"
  # 去掉值两端可能存在的引号
  val="${val%\"}"; val="${val#\"}"; val="${val%\'}"; val="${val#\'}"
  val="${val%$'\r'}"
  if [ "${1:-}" = "--check" ]; then
    if [ -n "$val" ]; then
      echo "  · $key = <已设置，长度 ${#val}>"
    else
      echo "  · $key = <空>"
    fi
    loaded=$((loaded + 1))
    continue
  fi
  export "$key=$val"
  loaded=$((loaded + 1))
done < "$ENV_FILE"

if [ "${1:-}" = "--check" ]; then
  echo "[dev-env] $ENV_FILE 可读键 $loaded 个，跳过畸形行 $skipped 个（上面的 <已设置/空> 不含真实值）"
else
  echo "[dev-env] 已注入 $loaded 个变量（来自 $ENV_FILE，跳过 $skipped 行）" >&2
fi
return 0 2>/dev/null || exit 0
