# R3 数据面治理 · 操作说明（2026-12-21）

> 范围：R3 数据面治理（原《TMS修复计划_20261220》已清理，验收清单见本文件） /《71》T-SEC-11 D1。
> 本环境无 shell（不能直连 mysql8/redis），以下为**交由你在内网 dev/现网环境执行**的脚本与清单。
> 唯一真源：测试账号清单＝《57》§2；口令/凭据落点＝《57》。**生产环境禁用本目录的清理脚本**——生产走「全新库」。

## 一、生产初始化（推荐路径，零删除、零风险）

生产/对客环境**不要复用 dev 库再删账号**，直接空库重建，天然不含测试号与造数数据：

1. 建空库 `xinfei_tms`（utf8mb4）。
2. 基线 DDL 已于 2026-12-23 收编为全量 dump（sql/README 口径）；新环境初始化直接导入 `sql/xinfei_tms_full_20261223.sql`（一条命令，见 `sql/README.md`）。
3. 种子数据同上（sql/ 已收编，按《57》§7 容器内通道）。
4. 建立生产管理员（或复用 `admin`），**首次登录强制改密**：用管理端改密或更新 BCrypt 后 `UPDATE sys_user SET password=<新BCrypt> WHERE account='admin'`（必须带 WHERE）。弱默认口令 `123456` 不得进生产。
5. 生产 `deploy/apps/.env` 注入 `XF_SECURITY_WEAKCREDENTIALCHECK=strict`（见批1 R0 收尾）+ 全部凭据 `${ENV:?必填}` 外置（《71》T-SEC-07）。
6. 造数入口（`/mock/*`）在生产默认关闭（`XINFEI_MOCK_ENABLED` 缺省 false + 三把锁，见《71》R0-1）。

验收：
```sql
SELECT id, tenant_id, account FROM xinfei_tms.sys_user;   -- 预期：仅生产管理员，无 9xxx 测试号
SELECT COUNT(DISTINCT password) FROM xinfei_tms.sys_user; -- 与 dev 的「全同 123456 哈希」不同
```

## 二、复用 dev 实例的清理（仅当确要清现网/演示库时）

测试账号（《57》§2，20 个，保留 `admin`1000 / `xinfei`1001）：
`admin01/02`、`driver01~03`、`customer01~03`、`demo01~demo12`（id 见脚本）。

**步骤**（严格按 `create-migration` 纪律，先备份、先核对、再删）：
1. 备份：脚本头部已给 `mysqldump sys_user sys_user_role` 命令，生成 `sql/backup_V20261221_1500_test_accounts.sql`，确认非空。
2. 先只跑迁移文件的「步骤A 快照核对」三段 SELECT：删除集合恰为 20 行、不含 1000/1001；数量不符立即停止。
3. 核对通过后跑「步骤B 删除」：脚本用 **id 白名单 ∧ account 白名单双保险**，只删 `sys_user` + `sys_user_role` 两表。
   ```bash
   bash .claude/skills/create-migration/scripts/migrate.sh up \
     sql/auth/V20261221_1500_r3_purge_test_accounts.sql（⚠️ 已归档，勿再查找）
   ```
4. 回滚（如需）：物理删除不可逆，从步骤1 备份恢复两表（文件 Down 段有命令）。

**只删两张表的原因**：`member_info` / `base_courier_scope` / 订单 / 地址簿 等业务关联行与 `demo11/12` 的快递员端归属，《57》明示**未核验**——盲删风险高于收益。这些归属请在审计后单独处置。

## 三、造数业务数据清理（优先走应用端点，非裸 SQL）

mock 生成数据带 `AUTO-MOCK` 前缀 + 只认该前缀 + count 限幅，比裸 SQL 安全：
- oms：`DELETE /mock/orders`
- work / netty：`DELETE /mock/all`（清理顺序 work → oms）

需在能连内网且 mock 开关开启的环境调用（生产 mock 默认关）。详见台账 2026-10-19「dev/test 测试数据一键生成」行。

## 四、Redis 登录态/验证码/限流键卫生

应用写 `xinfei:login:fail:*` / `xinfei:captcha:*` / `xinfei:captcha:fail:*` 时**已带 TTL**（代码已核：`CaptchaService`、`AuthLoginService:177`；gateway 限流键 2026-10-23 修复）。
本脚本只清早于该修复遗留的 **TTL=-1 永久键**（`volatile-lru` 下唯一不会被淘汰、会拖满 200mb 的一类）：
```bash
set -a; source .env; set +a
bash deploy/ops/r3_redis_ttl_hygiene.sh              # 默认 DRY_RUN，仅列无 TTL 键
APPLY=1 bash deploy/ops/r3_redis_ttl_hygiene.sh      # 复核后真删
# 如还要巡检限流前缀：EXTRA_PREFIXES="<限流key前缀>:" bash ...
```
脚本只 SCAN 上述前缀（可再生键），不碰 sa-token 登录态与业务缓存。

## 交付物
- `sql/auth/V20261221_1500_r3_purge_test_accounts.sql`（⚠️ 已归档，2026-12-23 sql 收口；复用 dev 清理迁移，含备份/核对/删除/验证/回滚）
- `deploy/ops/r3_redis_ttl_hygiene.sh`（Redis 卫生脚本，默认 dry-run）
- 本文档 `deploy/ops/README-r3-数据面治理.md`

## 通用验收清单（本批）
- [ ] 生产：空库 init 后 `sys_user` 无 9xxx 测试号；管理员已改强口令
- [ ] dev 复用：备份非空 → 快照核对 20 行 → 删除 → 验证 `remain=0` → `schema_migrations` 落版本
- [ ] Redis：APPLY 后三前缀无 TTL 键剩余=0
- [ ] 《57》§2 与《71》D1 回写「已执行」
- [ ] git：`sql/` 不入库（gitignore），本文档与脚本按用户确认提交
