#!/usr/bin/env bash
# 心飞物流TMS 每日备份：MySQL 全量 + Redis RDB + Nacos 配置导出
# 用法：MYSQL_ROOT_PASSWORD=xxx REDIS_PASSWORD=xxx bash backup_daily.sh [备份根目录]
# 依赖：与本机 docker 中的 mysql / redis 容器同机执行
set -euo pipefail

BACKUP_ROOT="${1:-$HOME/backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"
DATE=$(date +%Y%m%d_%H%M%S)
DEST="$BACKUP_ROOT/$DATE"
MYSQL_CONT="${MYSQL_CONT:-mysql}"
REDIS_CONT="${REDIS_CONT:-redis}"
NACOS_URL="${NACOS_URL:-http://127.0.0.1:8848/nacos}"

: "${MYSQL_ROOT_PASSWORD:?需要 MYSQL_ROOT_PASSWORD 环境变量}"
: "${REDIS_PASSWORD:?需要 REDIS_PASSWORD 环境变量}"

mkdir -p "$DEST"

echo "[1/4] MySQL 全量 dump（排除系统库）"
DBS=$(docker exec "$MYSQL_CONT" mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -e "SHOW DATABASES" 2>/dev/null \
  | grep -v -E "^(information_schema|performance_schema|mysql|sys)$" | tr '\n' ' ')
echo "  库：$DBS"
docker exec "$MYSQL_CONT" mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" \
  --single-transaction --quick --routines --triggers --events \
  --databases $DBS 2>"$DEST/mysql.err" | gzip -6 > "$DEST/mysql_all.sql.gz"
ls -lh "$DEST/mysql_all.sql.gz"

echo "[2/4] Redis BGSAVE + 拷出 RDB"
docker exec "$REDIS_CONT" redis-cli -a "$REDIS_PASSWORD" --no-auth-warning BGSAVE >/dev/null 2>&1
for i in $(seq 1 30); do
  ST=$(docker exec "$REDIS_CONT" redis-cli -a "$REDIS_PASSWORD" --no-auth-warning INFO persistence 2>/dev/null | grep -c "rdb_bgsave_in_progress:0" || true)
  [ "$ST" = "1" ] && break
  sleep 1
done
docker cp "$REDIS_CONT:/data/dump.rdb" "$DEST/redis_dump.rdb"
ls -lh "$DEST/redis_dump.rdb"

echo "[3/4] Nacos 配置导出"
if curl -sf "$NACOS_URL/v1/cs/configs?export=true&tenant=&group=&appName=&ids=" -o "$DEST/nacos_config.zip"; then
  ls -lh "$DEST/nacos_config.zip"
else
  echo "  Nacos 导出跳过（接口不可用或需登录）"
fi

echo "[4/4] 清理 > ${KEEP_DAYS} 天的备份"
find "$BACKUP_ROOT" -maxdepth 1 -type d -name '20*' -mtime +"$KEEP_DAYS" -exec rm -rf {} + 2>/dev/null || true

echo "=== 完成：$DEST ==="
du -sh "$DEST"
