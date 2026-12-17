# 05 · AI 执行协议（Claude Code / Cursor / Codex 通用）

> 版本 1.1.0｜2026-12-17｜**本文件优先级高于任何提示词**；与用户临时指令冲突时，先问，不猜。
> 适用：本仓库 `itxinfei-logistics`（Java 25 / Spring Boot 4 / pnpm 前端）+ `物流项目/` 文档

---

## 一、铁律（违反即停）

| # | 规则 | 说明 |
|---|---|---|
| R1 | **一个 ID 一个 session** | 开工声明 `ID=SEC-007, card=C4`；结束输出改动文件+验收结果；不跨卡连续改 |
| R2 | **读前复核行号** | 用 `grep -n "<锚点>"` 重新定位；行号漂移以锚点为准并记录；**禁止**按文档行号盲改 |
| R3 | **先写断言再实现** | 把 `acceptance` 转成命令，先跑确认“红”，改完再跑确认“绿” |
| R4 | **文件白名单** | 只改该条 `files` 列出的文件；新增文件需在 session 开头声明；**禁止**改 `pom.xml` 版本、`DESIGN.md`、`service-state`、`service-api` 契约（除该条明确要求） |
| R5 | **禁止越权决策** | D1/D3/D5 已签，**只许按 C/A/C+B 实现**；`needs-decision` 5 项（PAY-006/007、FIN-009、MEM-006/007）**禁止自行判定**，遇到即停 |
| R6 | **停手条件** | 断言红 / 构建红 / DDL 失败 / 发现与 R5 冲突 / 同一 session 连续 2 次失败 → **立即停**并上报，不“顺手改点别的” |
| R7 | **不提交、不推送** | 除非用户明确授权；禁 `git add -A`、禁 `git reset --hard`、禁 force push |
| R8 | **产出三件套** | 每次必须交付：`diff`（或改动清单）+ `测试/断言输出` + `回滚方式` |
| **R10** | **已有补丁的 ID 只做 review** | **C1（PAY-004/005）与 C2（SIG-006）已出补丁**（`c1-payment-gate.zip`、`c2-sign-compensation.zip`，基线 `a1472f5`，`review_status=pending`）：**不得重新实现**，只允许按 `acceptance` 验证、补测试、提 review 意见；开关 `pay.gate.enabled`、`sign.compensation.enabled` 均默认 false |
| **R9** | **灰度项单独立项，禁止合并** | **C1 先灰度**（`pay.gate.enabled` 默认 false）；**R1=PAY-008 单独立项**（M2/G2，开关 `pay.gate.dispatch-enabled` 默认 false）。**禁止把 dispatch 拉单过滤塞进 C1 的 diff**；两开关必须同步灰度，但代码与提交必须分开 |

---

## 二、session 模板（复制即用）

```text
目标：<ID> <标题>（card <Cx>）
范围：只改 <文件1>、<文件2>；新增 <文件3>
前置：D1=C / D3=A / D5=C+B 已签；授信 5 万/30 天；无 COD
复核：grep -n "<锚点>" <文件>  → 命中 <行号>，与 02 一致 / 漂移 <说明>
断言（改前）：
  1) <命令> → 期望 <值>，实测 <值>（红）
  2) <命令> → 期望 <值>，实测 <值>（红）
步骤：1..n（每步可独立回滚）
断言（改后）：同上 → 全绿
回归：<相邻域命令>
回滚：<开关/迁移/分支>
状态：DONE / BLOCKED（原因） / NEEDS-DECISION（编号）
```

---

## 三、任务选取（机器可跑）

```bash
# 1) 看某条
python3 -c "import json;d=json.load(open('03-issues.json'));print(json.dumps([x for x in d if x['id']=='SEC-007'][0],ensure_ascii=False,indent=1))"

# 2) 取一批 ready（按优先级+迭代）
python3 -c "
import json;d=json.load(open('03-issues.json'))
for x in sorted([i for i in d if i['status']=='ready'],key=lambda i:(i['priority'],i['id'])):
    print(x['id'],x['priority'],x['iteration'],x['effort'],x['title'])"

# 3) 禁止认领清单（needs-source / needs-decision / not-recommended）
python3 -c "
import json;d=json.load(open('03-issues.json'))+json.load(open('04-features.json'))
print([i['id'] for i in d if i['status'] in ('needs-source','needs-decision','not-recommended')])"
```

**选取优先级**：`P0 + iteration=M1 + status=ready` → `P1 + M1` → `P0 + M2` → 其余。
**禁止**：一次 session 认领超过 1 条；认领 `blocker` 卡但未读 `02` 对应章节。

---

## 四、文件白名单（默认禁止改动）

| 区域 | 默认 | 例外 |
|---|---|---|
| `service-state`（订单状态机） | **禁改** | 仅当 ID 明确为状态机缺陷且 PM 书面同意 |
| `service-api`（Feign 契约） | **禁改** | 需评估全局影响，session 内声明调用方 |
| `DESIGN.md`（设计令牌真源） | **禁改** | 仅 UI 令牌类 ID |
| `pom.xml` 依赖版本 | **禁改** | 仅技术栈类 RM 且已批准 |
| 网关 Same-Token/userid/tenantId 注入 | **禁改** | 仅 SEC 类，且需安全评审 |
| `deploy/**/*.sql` | 禁新增 dump | 迁移脚本需单独命名 `V*.sql` |
| `docs/`、`需求知识库/` | 只读 | 文档类 ID 例外 |

---

## 五、人类闸门（Human Gates）

| 闸门 | 状态 | AI 可做 | AI 不可做 |
|---|---|---|---|
| D1 支付模式 | ✅ 已签 C（无 COD） | 实现 PREPAID/POSTPAID 两分支 | 实现 COD、改判定为“全量前置” |
| D3 审批流 | ✅ 已签 A（下架） | 删菜单/路由/API、归档 | 接 Flowable、恢复菜单 |
| D5 权限范围 | ✅ 已签 C+B | 三步实现（白名单→归属→租户0） | 做五档数据权限、放开管理端全局 |
| P1–P8 配置默认值 | ✅ 按推荐 | 读配置键、按默认实现 | 改默认值（需 CFG-01～10 验收） |
| P9 授信 | ✅ 5 万/30 天 | 写死默认 + 走配置键 | 自行调额度 |
| N3–N5/N7–N10 | ✅ 按推荐 | 按值实现 KPI 校验 | 改阈值 |
| **R1-DEC-01** | ✅ 已定：灰度 + 单独立项 | 实现 PAY-008 与独立开关 | 并进 C1、跳过灰度直接全量 |
| **C1/C2 补丁** | ✅ 已有实现（review pending） | 跑验收断言、写 review 意见 | 重写实现、改开关默认值 |
| **PAY-006/007、FIN-009、MEM-006/007** | ❌ 未签 | 建表/留钩子/写用例 | 判定业务语义 |
| 《55》《62》《68》《77》《79》 | ❌ 缺失 | 结构/枚举/配置键/用例骨架 | 编造规则内容 |

---

## 六、产出与验收

| 产出 | 要求 |
|---|---|
| diff | 只含白名单文件；无格式化噪音；无注释掉的旧代码残留 |
| 测试 | 新增/修改的用例必须能在 CI 单跑；给出命令与输出摘要 |
| 回滚 | 优先配置开关（`/internal/config/evict` ≤30 秒）；其次迁移回滚；最后代码 revert |
| 报告 | 一句话结论 + 断言结果表 + 未完成项（带原因） |

**完成判定**：`acceptance` 全部绿 + 相邻域回归通过 + 回滚方式已验证（至少 dry-run）。**不满足任一项，不许说“完成”。**

---

## 七、常见误用（反面清单）

| 误用 | 后果 | 正确做法 |
|---|---|---|
| 按 `02` 的行号直接改 | 行号漂移，改错位置 | `grep -n` 锚点复核 |
| 一次改 C1+C2+C7 | DDL 冲突、无法归因 | 一卡一 session，DDL 合并批次单独提交 |
| 看到 `needs-source` 就“合理补全” | 编造业务规则，返工 | 只做结构，规则留空并标 TBD |
| 用 `git add -A` | 提交 PII/临时文件 | 点名 add |
| 测试红了先注释掉用例 | 掩盖缺陷 | 停手上报 |
| 认为“文档写了就是需求” | 与代码冲突 | 以 `03-issues` + 代码为准 |
