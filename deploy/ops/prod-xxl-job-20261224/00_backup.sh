#!/usr/bin/env bash
# =============================================================================
# 变更前备份 · 2026-12-24 XXL-Job / work_biz_seq 生产变更包
#
# 用法（在生产服务器上，bash）：
#   MYSQL_PASS='生产库密码' bash 00_backup.sh
#   可选覆盖：MYSQL_HOST / MYSQL_PORT / MYSQL_USER
#
# 备份内容：xxl_job.xxl_job_info + xxl_job_group（任务与执行器组定义），
#           xinfei_tms.work_biz_seq（若已存在）。日志表 xxl_job_log 数据量大不备份。
# =============================================================================
set -euo pipefail

MYSQL_HOST="${MYSQL_HOST:-127.0.0.1}"
MYSQL_PORT="${MYSQL_PORT:-3306}"
MYSQL_USER="${MYSQL_USER:-root}"
MYSQL_PASS="${MYSQL_PASS:-}"

if [ -z "$MYSQL_PASS" ]; then
  echo "缺少 MYSQL_PASS，请用 MYSQL_PASS='...' bash 00_backup.sh 方式传入" >&2
  exit 1
fi

OUT_DIR="$(cd "$(dirname "$0")" && pwd)/backup-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT_DIR"

echo "[preflight] $(hostname) -> ${MYSQL_HOST}:${MYSQL_PORT} as ${MYSQL_USER} @ $(date '+%F %T')"
mysql -h"$MYSQL_HOST" -P"$MYSQL_PORT" -u"$MYSQL_USER" -p"$MYSQL_PASS" \
      --default-character-set=utf8mb4 -N -e "SELECT CONCAT('server=',@@hostname,' version=',@@version,' now=',NOW());"

read -r -p "确认这是【生产库】并要继续备份？输入 YES 继续: " ack
if [ "$ack" != "YES" ]; then
  echo "已取消"
  exit 1
fi

echo "[backup] -> $OUT_DIR"
mysqldump -h"$MYSQL_HOST" -P"$MYSQL_PORT" -u"$MYSQL_USER" -p"$MYSQL_PASS" \
  --default-character-set=utf8mb4 --single-transaction --skip-extended-insert \
  xxl_job xxl_job_info xxl_job_group > "$OUT_DIR/xxl_job_core.sql"
echo "[backup] xxl_job_core.sql $(wc -c < "$OUT_DIR/xxl_job_core.sql") bytes"

if mysql -h"$MYSQL_HOST" -P"$MYSQL_PORT" -u"$MYSQL_USER" -p"$MYSQL_PASS" \
      --default-character-set=utf8mb4 -N -e \
      "SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA='xinfei_tms' AND TABLE_NAME='work_biz_seq'" | grep -q 1; then
  mysqldump -h"$MYSQL_HOST" -P"$MYSQL_PORT" -u"$MYSQL_USER" -p"$MYSQL_PASS" \
    --default-character-set=utf8mb4 --single-transaction \
    xinfei_tms work_biz_seq > "$OUT_DIR/work_biz_seq.sql"
  echo "[backup] work_biz_seq.sql $(wc -c < "$OUT_DIR/work_biz_seq.sql") bytes"
else
  echo "[backup] work_biz_seq 尚不存在（本次会新建），跳过该表备份"
fi

echo "[done] 备份目录：$OUT_DIR"
ls -l "$OUT_DIR"
