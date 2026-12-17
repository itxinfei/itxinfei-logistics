# Claude 执行交接（一页）

> 2026-12-17｜读完这页就能开工；细节见 `00-需求调研与功能完善详细报告.md` 与 `../06-LLM全栈开发文档包/05-AI-EXECUTION.md`
> 一句话：**C1/C2 只 review 不重写；R1 单独立项；C4 先设计；G1 还有 4 件事；新功能从 FEAT-002 开始。**

---

## 一、当前状态（不要再问）

| 项 | 状态 | 你要做什么 |
|---|---|---|
| C1 支付闸门（PAY-004/005） | `verify`，`review_status=pending`；补丁 `c1-payment-gate.zip`；基线**环境快照 `a1472f5`（非用户提交）** | 跑 4 条验收断言 → 出 review 意见 |
| C2 签收补偿（SIG-006） | `verify`，`review_status=pending`；补丁 `c2-sign-compensation.zip`（相对 `a1472f5`：21 文件 / +1092 / −11；7+40 用例全绿；未提交）；形态 `work_sign_compensation` + 本地消息 + 重试 + 幂等；开关 `sign.compensation.enabled` 默认 false | 跑故障注入 → 出 review 意见 |
| R1（PAY-008） | `ready`，M2 / G2；开关 `pay.gate.dispatch-enabled` 默认 false | **不并入 C1/C2**，单独 session |
| C4 权限与租户 | `ready`，28–44 人日 | **先出设计**（白名单→归属→租户 0 拒绝），再动代码 |
| G1 剩余 | C6 PII、CI 真跑、bootstrap、C5 空壳 | 按 `../04-G1执行清单.md` 逐日 |
| 新功能 | 30 项 `FEAT-001..030`，均未开工 | 第一批：FEAT-002 → FEAT-014 → FEAT-010 |

---

## 二、30 分钟内的动作顺序

1. `grep -n "pay.gate.enabled" -r .` 确认 C1 开关存在且默认 false。
2. 跑 C1 断言：未付不可调度、超授信进 HOLD、放行有审计、六类场景。
3. 跑 C2 故障注入：停 oms 30s → 10 单签收 → 恢复 → 三方一致、无重复。
4. 写 review 意见（通过 / 打回 + `file:line`）。
5. 若 review 通过：取 G1 的 C6（PII）开始做；否则按 `02` 方案修，**不重写**。

---

## 三、红线（违反即停）

| # | 禁止 |
|---|---|
| 1 | 重写 C1/C2（已有 47 个用例） |
| 2 | 把 R1 的 dispatch 过滤并进 C1/C2 |
| 3 | 改 `service-state` 状态机、改 `service-api` 契约不评估调用方 |
| 4 | 跨模块直接写表（`CONTRIBUTING.md` 归属红线） |
| 5 | `git add -A` / 提交 / 推送 |
| 6 | 反悔 D1/D3/D5（D1=C 无 COD、D3=A 下架、D5=C+B） |
| 7 | 做 16 项 not-recommended（Kafka/Doris/Flowable/Spring AI…） |
| 8 | 把开关默认值改成 true（灰度必须从 false 起） |
| 9 | 在 C4 前做货主门户（FEAT-001） |

---

## 四、每 session 产出模板

```text
ID / 卡号：
改动文件：
断言（改前 → 改后）：
回归：
回滚：
结论：DONE / BLOCKED(原因) / REVIEW-PASS / REVIEW-FAIL(行号)
```

## 五、新功能起步建议（第一批 3 项）

| 顺序 | FEAT | 为什么先做 | 前置 |
|---|---|---|---|
| 1 | FEAT-002 批量导入 | 3PL 客户第一周就要，耦合低 | 地址库可用 |
| 2 | FEAT-014 应收账单/对账 | 试点第 2 周要出账 | C7 分项（已 ready） |
| 3 | FEAT-010 POD | 签收凭证是纠纷底线 | C2 补丁通过 review |
