#!/usr/bin/env bash
# ============================================================================
# 待落库迁移一键执行（2026-12-22 整理，qwenwork 会话产出）
# 用法：在 192.168.20.88 服务器上登录后执行：  bash execute_pending_migrations_20261222.sh
#       （脚本自行 docker exec 进 mysql8 容器，不在 shell 历史留口令，同《57》§7 手法）
# 内容：按序执行 6 个待落库迁移（1000/1810/1820/1720/1700/1900） + 备份 + 验证 + schema_migrations 记录
#   ① V20261221_1810_org_level_nullable.sql   （sys_org.level 改可空，先执行）
#   ② V20261221_1820_org_level_backfill.sql   （level 结构派生回填，含备份表）
#   ③ V20261221_1720_outlet_menu.sql          （sys:outlet:* 权限码 26304/26305，幂等可重跑）
#   ④ V20261221_1700_outlet_stock_menu.sql    （网点库存看板菜单 26306，幂等；执行前脚本自动核对 id 未占用）
# 前置：4 个 .sql 已随本脚本拷贝到服务器（scp 或由 git 仓库带入，sql/ 为本地产物不入库）
# ============================================================================
set -euo pipefail

SQL_DIR="${SQL_DIR:-/data/deploy/sql-pending}"          # 4 个迁移文件所在目录（可 SQL_DIR=... 覆盖）
BK="/data/backup/$(date +%Y%m%d_%H%M%S)_pending_migrations"
mkdir -p "$BK"

mysql_exec() { docker exec -i mysql8 sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 xinfei_tms'; }

echo "== 0. 备份 sys_menu / sys_role_menu / sys_org =="
docker exec mysql8 sh -c "mysqldump -uroot -p\"\$MYSQL_ROOT_PASSWORD\" --single-transaction --default-character-set=utf8mb4 xinfei_tms sys_menu sys_role_menu sys_org" > "$BK/backup.sql"
echo "   备份: $BK/backup.sql ($(wc -c < "$BK/backup.sql") bytes)"

echo "== 1. 执行 1810 level 改可空 =="
mysql_exec < "$SQL_DIR/V20261221_1810_org_level_nullable.sql"

echo "== 1b. 执行 V20261223_1000 forms 两表建表（《116》动态表单forms后端实现规格——原误引 113） =="
mysql_exec < "$SQL_DIR/V20261223_1000_forms_engine.sql"

echo "== 2. 执行 1820 level 结构回填 =="
mysql_exec < "$SQL_DIR/V20261221_1820_org_level_backfill.sql"

echo "== 3. 执行 1720 outlet 权限码 =="
mysql_exec < "$SQL_DIR/V20261221_1720_outlet_menu.sql"

echo "== 4. 1700 前置核对（26306 必须未占用） =="
OCCUPIED=$(mysql_exec <<'SQL'
SELECT COUNT(*) FROM sys_menu WHERE id = 26306 AND deleted = 0;
SQL
)
if [ "$OCCUPIED" != "0" ]; then
  echo "   ⚠️ sys_menu 26306 已被占用（$OCCUPIED 行），跳过 1700，请人工换 id 后执行"
else
  echo "== 5. 执行 1700 看板菜单 =="
  mysql_exec < "$SQL_DIR/V20261221_1700_outlet_stock_menu.sql"
fi

echo "== 6. 执行 1900 权限码补登记（基础资料簇 + EMS，幂等） =="
mysql_exec < "$SQL_DIR/V20261222_1900_perm_backfill.sql"

echo "== 7. 验证段（期望均为 0） =="
mysql_exec <<'SQL'
-- V1 漏回填的县/镇网点被错置 3
SELECT COUNT(*) AS v1_bad
  FROM sys_org o LEFT JOIN sys_org p ON p.id = o.parent_id AND p.deleted = 0
 WHERE o.deleted = 0 AND o.org_type IN (4,5) AND o.level = 3
   AND (o.parent_id IS NULL OR o.parent_id = 0 OR p.id IS NULL OR p.org_type NOT IN (4,5));
-- V2 网点父子层级倒挂
SELECT COUNT(*) AS v2_bad
  FROM sys_org c JOIN sys_org p ON p.id = c.parent_id
 WHERE c.deleted = 0 AND p.deleted = 0 AND c.org_type IN (4,5) AND p.org_type IN (4,5) AND c.level <= p.level;
-- V3 非网点仍有 level
SELECT COUNT(*) AS v3_bad FROM sys_org WHERE deleted = 0 AND org_type NOT IN (4,5) AND level IS NOT NULL;
-- 菜单落点核对
SELECT id, name, perm, type FROM sys_menu WHERE id IN (26304, 26305, 26306) AND deleted = 0;
-- level 分布抽样
SELECT org_type, level, COUNT(*) FROM sys_org WHERE deleted = 0 GROUP BY org_type, level ORDER BY org_type, level;
-- placeholder 存量占位菜单（四端审查遗留核实点）
SELECT id, name, path, component FROM sys_menu WHERE component LIKE 'placeholder%' AND deleted = 0;
SQL

echo "== 7. 记录 schema_migrations =="
mysql_exec <<'SQL'
INSERT INTO schema_migrations (version, applied_at)
SELECT v.version, NOW() FROM (
  SELECT 'V20261221_1810_org_level_nullable' AS version
  UNION ALL SELECT 'V20261221_1820_org_level_backfill'
  UNION ALL SELECT 'V20261221_1720_outlet_menu'
  UNION ALL SELECT 'V20261221_1700_outlet_stock_menu'
  UNION ALL SELECT 'V20261223_1000_forms_engine'
  UNION ALL SELECT 'V20261222_1900_perm_backfill'
) v
WHERE NOT EXISTS (SELECT 1 FROM schema_migrations m WHERE m.version = v.version);
SELECT version, applied_at FROM schema_migrations ORDER BY version DESC LIMIT 6;
SQL

echo "== 完成。回滚：sys_menu/sys_role_menu/sys_org 从 $BK/backup.sql 恢复；level 亦可从 _bak_sys_org_level_20261221 还原（见 1820 Down 段） =="
