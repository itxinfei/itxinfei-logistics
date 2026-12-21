#!/usr/bin/env bash
# =====================================================================
# R3 数据面治理 · Redis 登录态/验证码/限流键卫生脚本
# 目标：清理共享 dev/现网 Redis 中「无 TTL 的历史残留键」（login:fail:*、captcha:*、限流计数）。
#       应用层（CaptchaService / AuthLoginService / RateLimitFilter）写这些键时已带 TTL，
#       本脚本只处理早于该修复遗留下来的 TTL=-1（永久）键——它们是 maxmemory-policy=volatile-lru
#       下「唯一不会被淘汰」的一类，会拖满 200mb 上限。
# 仅内网环境执行；生产禁跑（生产空栈本就不应有这些键）。
# 作者：qwenwork  日期：2026-12-21
#
# 用法（在项目根）：
#   set -a; source .env; set +a          # 载入 REDIS_PASSWORD（容器名 redis）
#   bash deploy/ops/r3_redis_ttl_hygiene.sh              # 默认 DRY_RUN，只列不改
#   APPLY=1 bash deploy/ops/r3_redis_ttl_hygiene.sh      # 确认后真删无 TTL 键
#   EXTRA_PREFIXES="ratelimit:" bash deploy/ops/r3_redis_ttl_hygiene.sh   # 追加要巡检的前缀
#
# 安全：默认只读巡检；APPLY=1 才删除。删除仅限下列计数器/验证码前缀，均为可再生键，
#       不碰 sa-token 登录态（login_tokens:*/user-session:*/role-session:*）与业务缓存。
# =====================================================================
set -euo pipefail

CONTAINER="${REDIS_CONTAINER:-redis}"
APPLY="${APPLY:-0}"
# 内置巡检前缀：登录失败计数、图形验证码、验证码失败计数。
# 注意 captcha:fail 必须在 captcha 之前判断，避免被 captcha 前缀重复匹配（两者都要删时无妨，
# 此处按各自 pattern 独立 SCAN，重复删除幂等无害）。
PREFIXES=("xinfei:login:fail:" "xinfei:captcha:fail:" "xinfei:captcha:")
if [[ -n "${EXTRA_PREFIXES:-}" ]]; then
  # 解析逗号分隔的额外前缀
  IFS=',' read -r -a _ex_arr <<< "$EXTRA_PREFIXES"
  for p in "${_ex_arr[@]}"; do
    p_trim="$(echo "$p" | xargs)"
    [[ -n "$p_trim" ]] && PREFIXES+=("${p_trim}")
  done
fi

if [[ -z "${REDIS_PASSWORD:-}" ]]; then
  echo "[!] 未检测到 REDIS_PASSWORD 环境变量。先 'set -a; source .env; set +a' 或显式导出后再跑。" >&2
  exit 1
fi

rc() { docker exec "$CONTAINER" redis-cli --no-auth-warning -a "$REDIS_PASSWORD" "$@"; }

echo "目标容器: $CONTAINER"
echo "模式: $([[ "$APPLY" == "1" ]] && echo 'APPLY（删除无 TTL 键）' || echo 'DRY_RUN（仅巡检）')"
echo "巡检前缀: ${PREFIXES[*]}"
echo "-------------------------------------------------------------------"

total_persistent=0
for prefix in "${PREFIXES[@]}"; do
  persistent_cnt=0
  # --scan 非阻塞遍历，避免 KEYS * 在大库上卡住 redis 单线程
  while IFS= read -r key; do
    [[ -z "$key" ]] && continue
    ttl="$(rc TTL "$key" || echo "ERR")"
    # -1 = 存在但无过期时间；-2 = 键已不存在
    if [[ "$ttl" == "-1" ]]; then
      if [[ "$APPLY" == "1" ]]; then
        rc DEL "$key" >/dev/null
        echo "  [DEL] $key"
      else
        echo "  [PERSISTENT] $key (TTL=-1)"
      fi
      persistent_cnt=$((persistent_cnt + 1))
    fi
  done < <(rc --scan --pattern "${prefix}*" || true)
  echo "前缀 ${prefix}* 命中无 TTL 键: ${persistent_cnt}"
  total_persistent=$((total_persistent + persistent_cnt))
done

echo "-------------------------------------------------------------------"
echo "合计无 TTL 残留键: ${total_persistent}"
if [[ "$APPLY" != "1" && "$total_persistent" -gt 0 ]]; then
  echo "[DRY_RUN] 复核无误后用 'APPLY=1 bash $0' 执行删除。"
elif [[ "$APPLY" == "1" ]]; then
  echo "已删除 ${total_persistent} 个无 TTL 键。验证（应全为 0）："
  for prefix in "${PREFIXES[@]}"; do
    echo -n "  ${prefix}* 剩余无 TTL: "
    c=0
    while IFS= read -r key; do
      [[ -z "$key" ]] && continue
      [[ "$(rc TTL "$key" || echo ERR)" == "-1" ]] && c=$((c+1))
    done < <(rc --scan --pattern "${prefix}*" || true)
    echo "$c"
  done
fi
