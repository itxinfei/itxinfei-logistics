# 心飞物流 TMS · 未来功能与技术栈路线图

> 版本：v1.0（2026-12-16）
> 基线：`origin/master` = `421f77d`
> 来源：`README.en.md` §6.4.4（14 项技术引入计划）+ `CHANGELOG.md`、`optimizer/README.md`、`docs/wiki/项目功能说明书.md`、`README.md` 未完成清单、代码内计划类注释、`docs/badges/*.svg` 状态标签
> 性质：**汇总与裁决建议**，不是承诺。仓库内不存在独立的“未来功能规划”文档，本文是第一份把散落规划收成一张表的文档
> 约束：只做汇总与排期建议，不改代码、不提交

---

## 一、结论

**25 项规划里，真正能在本轮（M1–M2）落的只有 2 项，M3 有 2 项，其余 21 项要么等数据量、要么等客户需求、要么已被否决；其中 3 项是“已经实现却仍标规划中”的口径错误，属于文档欠账而非研发任务。**

- **近期能落（M1–M2，2 项）**：`Zipkin` 链路追踪（搭 I2.3 的 traceId 顺风车，但需先裁决 Zipkin 还是 OTel）、`Resilience4j` 观测收口（代码已生效，只缺看板与注册表登记）。`MapStruct` 已在用，无需排期。
- **要先裁决（4 项）**：`Zipkin vs OTel`、`RustFS 是否替换 MinIO`、`五档数据权限要不要做（缺《62》原文 + D5）`、`Kafka 是否重启评估`。这四项不裁决，M3 的部署与权限两个迭代会带着不确定性开工。
- **只是长期愿景（21 项）**：Kafka / TDengine / Debezium / ES / Doris / 百度鹰眼 / 快递100 / Flowable / 积木报表 / Spring AI / AI 客服 / 回单 OCR / 动态 ETA / Timefold / CVRP / 排班 / 回放 / 3D 车厢。共同特征是**没有依赖数据、没有客户需求、或已被决策否决**，现在排期等于给自己造范围。
- **三项口径必须立刻修**：`MinIO`、`Resilience4j`、`MapStruct` 在代码里已可用，徽章与英文 README 仍写“规划中”；`Kafka` 在徽章写规划中、在 CHANGELOG 写后续计划、在部署编排里已被 BA-09 显式移除。对外材料继续这样写，等于把“已实现”说成“没做”、把“已否决”说成“要做”。

**一句话**：路线图不缺愿景，缺的是“已实现 / 骨架 / 纯规划 / 已否决”四态口径和一次裁决。

---

## 二、路线图总表（25 项）

> 现状四态：**已实现**＝代码可用；**骨架**＝有字段/接口/配置但不可用或缺关键分支；**纯规划**＝无代码无依赖；**已否决**＝有明确决策记录不再做。
> 目标阶段沿用《开发推进计划》：M1＝I1.1–I1.3，M2＝I2.1–I2.3，M3＝I3.1–I3.3，M4＝I3.4。

### 2.1 来自 `README.en.md` §6.4.4 的 14 项技术引入

| 编号 | 项 | 类型 | 优先级 | 现状 | 证据（文件:行号） | 目标阶段/迭代 | 依赖 | 验收标准 | 待裁决 |
|---|---|---|---|---|---|---|---|---|---|
| RM-01 | RustFS 对象存储 | 技术栈 | P1 | 骨架 | `README.en.md:378`；`docs/badges/rustfs.svg`（aria-label“规划中”）；`itxinfei-logistics-file-server/src/main/resources/application.yml:93-100`（S3 兼容 minio 段，`public-base-url` 注释点名 rustfs） | M3 / I3.2 | MinIO 现状迁移；S3 兼容性验证；POD 照片留存合规 | 上传/下载/预授权 URL 全部走 RustFS；旧附件可读；回退 MinIO ≤30 分钟 | 替换 MinIO 还是并存双写 |
| RM-02 | Zipkin 链路追踪 | 技术栈 | P1 | 纯规划 | `README.en.md:379`；全仓 `pom.xml` 无 zipkin 命中 | M2 / I2.3（搭 traceId） | 2.6 traceId 贯穿；采样率与留存策略 | 一次请求可在 Zipkin 串起网关→BFF→服务；P0 链路可强制采样 | Zipkin 还是 OTel Collector |
| RM-03 | Resilience4j 熔断降级 | 技术栈 | P1 | **已实现** | `README.en.md:380`（标 planned 与实际不符）；`pom.xml`；`itxinfei-logistics-dispatch/src/main/resources/application.yml:36-61`；四个 BFF 同类配置 | 已落地，M2 / I2.3 补观测 | 熔断指标接入 Prometheus 看板 | 熔断/降级命中率可查；Fallback 有日志与指标；配置项登记键注册表 | 无（改口径即可） |
| RM-04 | MapStruct 映射 | 技术栈 | P1 | **已实现** | `README.en.md:381`；`itxinfei-logistics-common/pom.xml`；根 `pom.xml` 注解处理器 | 已落地，不排期 | 无 | 编译期生成 mapper，构建通过；禁止新增运行期反射拷贝 | 无（改口径即可） |
| RM-05 | Kafka 消息管线 | 技术栈 | P2 | **已否决（当前）** | `deploy/middleware/docker-compose.infra.yml:9`（BA-09 定案：RabbitMQ 单总线，从编排移除）；`docs/badges/kafka.svg`（规划中）；`CHANGELOG.md:35`（后续计划） | 不进本轮；M4 后按量复核 | 轨迹写入压测基准（I3.2）；RabbitMQ 承载上限 | 若重启：轨迹峰值超 RabbitMQ 承载 2 倍以上且有可复现压测 | Kafka 是否重启评估（需 AR 提案） |
| RM-06 | Debezium CDC | 技术栈 | P2 | 纯规划 | `README.en.md:383`；`pom.xml` 0 命中 | 不进本轮 | Kafka +（ES 或 Doris）至少一个落地 | CDC 延迟 ≤5s；断点续传；只读从库 | 引入 CDC 还是定时同步 |
| RM-07 | Elasticsearch 检索 | 技术栈 | P2 | 纯规划 | `README.en.md:384`；`README.md:310`（ES 检索列为未完成）；`pom.xml` 0 命中 | 不进本轮（M3 后按检索需求） | 运单检索量与模糊查询需求；数据同步通道 | 万级运单多条件检索 P95 ≤500ms；与 MySQL 一致性 ≤1 分钟 | 是否以 ES 替代 SQL 检索 |
| RM-08 | OR-Tools VRP | 技术栈 | P2 | 骨架 | `README.en.md:385`；`itxinfei-logistics-optimizer/README.md:10-12`（MIP 配载已接入默认关闭；CVRP 返回 501） | 不进本轮（D4 已裁：仅独立试点） | 基准证明优于 BFD；超时/降级/可解释 | 装载率提升可量化；p95 满足调度时限；失败自动降级 RULE | D4 已裁，不接主链 |
| RM-09 | Apache Doris OLAP | 技术栈 | P2 | 纯规划 | `README.en.md:386`；`docs/badges/doris.svg`；`docs/brand/banner.html`（“Doris 做经营分析”当现状写） | 不进本轮 | Debezium/Kafka 或定时同步；经营分析需求 | 报表延迟 ≤1 天；与业务库对账一致 | 是否引入 OLAP |
| RM-10 | 百度鹰眼 | 技术栈 | P2 | 纯规划 | `README.en.md:387`；现用百度驾车规划：`admin-ui-vue3/src/views/dispatch/index.vue:997`、`src/utils/geo.ts:19` | 不进本轮 | 轨迹纠偏/围栏精度需求 | 纠偏前后偏差 ≤50m；围栏误报率下降 | 是否采购鹰眼（现有自研围栏） |
| RM-11 | Spring AI 2.0 | 技术栈 | P3 | 纯规划 | `README.en.md:388`；`pom.xml` 0 命中 | 不进本轮（长期） | AI 客服需求与数据合规 | 问答命中率/转人工率达标；PII 不出域 | 是否做 AI（成本/合规） |
| RM-12 | 快递100 | 技术栈 | P3 | 纯规划 | `README.en.md:389`；`pom.xml` 0 命中 | 不进本轮 | 多承运商接入需求 | 多承运商轨迹可查；面单打印成功率达标 | 是否采购 |
| RM-13 | Flowable 工作流 | 技术栈 | P3 | 纯规划（前端空壳） | `README.en.md:390`；UI-003/004/005 仅前端；`auth` 无 Controller | 不进本轮（D3 已裁下架） | 客户明确审批需求 | 若立项：审批全链路可用、无 404 | D3 已裁：本轮下架 |
| RM-14 | 积木报表 | 技术栈 | P3 | 纯规划 | `README.en.md:391`；`pom.xml` 0 命中 | 不进本轮 | 报表需求超出 ECharts 看板 | 报表可自助配置；与账单数据一致 | 是否引入（与 ECharts 二选一） |

### 2.2 散落在 CHANGELOG / 模块 README / 代码注释里的 11 项

| 编号 | 项 | 类型 | 优先级 | 现状 | 证据（文件:行号） | 目标阶段/迭代 | 依赖 | 验收标准 | 待裁决 |
|---|---|---|---|---|---|---|---|---|---|
| RM-15 | TDengine 时序库 | 技术栈 | P2 | 纯规划 | `CHANGELOG.md:35`；`README.md:143`（“再上时序库”）；`README.en.md:100` | 不进本轮 | 轨迹写入量；与 Kafka 取舍 | 2000 点/秒写入；历史查询 P95 达标 | 是否上时序库 |
| RM-16 | 回单 OCR | 功能 | P2 | 纯规划 | `CHANGELOG.md:35`；`docs/wiki/项目功能说明书.md:294`；`README.md:310` | 不进本轮（M4 后评估） | 回单影像量；OCR 服务选型 | 单张识别 ≤3s；字段准确率 ≥95%；可人工复核 | 自建还是三方 |
| RM-17 | 动态 ETA | 功能 | P2 | 骨架 | `docs/wiki/项目功能说明书.md:294`；现有静态 ETA 告警 `itxinfei-logistics-dispatch/.../task/EtaDeviationScanTask.java:61`（TRK-008 已实现） | 不进本轮 | 路况数据源；历史时效样本 | ETA 误差 ≤30 分钟的占比 ≥80%；异常自动告警 | ETA 口径与数据源 |
| RM-18 | Timefold Solver | 技术栈 | P2 | 纯规划（评估中） | `itxinfei-logistics-optimizer/README.md:11`（P2 评估，不打包，仅 Community） | 不进本轮 | 排班需求；许可边界 | 仅 Community 坐标；POC 可解排班 | 是否替换 OR-Tools |
| RM-19 | CVRP 路径规划接口 | 功能 | P2 | 骨架（501） | `itxinfei-logistics-optimizer/README.md:12` | 不进本轮 | RM-08 基准 | `/routes/solve` 返回可行解；无解给原因 | 同 D4 |
| RM-20 | 司机/月台/波次排班 | 功能 | P2 | 骨架（501） | `itxinfei-logistics-optimizer/README.md:13` | 不进本轮 | 排班业务规则原文 | `/schedules/solve` 返回排班；冲突可解释 | 是否纳入产品范围 |
| RM-21 | 配载方案回放 | 功能 | P3 | 骨架（501） | `itxinfei-logistics-optimizer/README.md:14` | 不进本轮 | 方案版本存储 | `/replay` 可按版本回放方案 | 是否必要 |
| RM-22 | 3D 车厢可视化 | 功能 | P3 | 骨架（字段预留） | `itxinfei-logistics-common/.../loadplan/model/LoadVehicleCandidate.java:82`（“P0 展示预留，P1 做 3D”） | 不进本轮 | 车厢三维尺寸数据；前端 3D 库 | 3D 视图与配载结果一致；低端机可降级 2D | 是否做（投入产出） |
| RM-23 | 五档数据权限 | 功能 | P2 | 纯规划 | `admin-ui-vue3/src/views/system/role/index.vue:318`（“按《62》P2 再放开”）；SEC-004/006 | M3 / I3.1 | D5 拍板；《62》原文 | 部门/本人/自定义三档用例通过；越权 403 | 需《62》原文 + D5 |
| RM-24 | 个人中心与 Excel 导入导出 | 功能 | P1 | 纯规划 | `itxinfei-logistics-auth/.../controller/v1/UserController.java:41`（“P1 补充；Excel 导入导出单独步骤”） | 可插队（M2 前小快赢），不在 M1 关键路径 | 无强依赖 | `/me`、profile、手机邮箱绑定可用；导入失败行有原因 | 是否纳入首版 |
| RM-25 | AI 客服 | 功能 | P3 | 纯规划 | `docs/wiki/项目功能说明书.md:294`；`README.md:310`；`docs/demo/app/customer/.../pages-customer-profile-index.js`（“客服热线即将开放”） | 不进本轮（长期） | RM-11；知识库与工单数据 | 首响 ≤3s；转人工率与满意度达标 | 与 RM-11 同批裁决 |

---

## 三、口径冲突（必须修，不是研发任务）

| # | 冲突 | 三处原文 | 事实 | 建议处置 | 责任 |
|---|---|---|---|---|---|
| C1 | **Kafka 三处矛盾** | 徽章 `docs/badges/kafka.svg`＝“规划中”；`CHANGELOG.md:35`＝“后续计划”；`deploy/middleware/docker-compose.infra.yml:9`＝“已按 BA-09 定案（RabbitMQ 单总线）移除” | 当前无 Kafka 依赖、无编排、无配置 | 统一为“已否决（当前），M4 后按量复核”，同步改徽章标签与 CHANGELOG | AR + 文档 |
| C2 | **三项已实现却标规划中** | `README.en.md:380-381`（Resilience4j、MapStruct）与 29 个徽章中的 `minio/resilience4j/mapstruct.svg` | MinIO 有 `MinioAttachmentService`；Resilience4j 在 dispatch 与四 BFF 生效；MapStruct 在 common 生成 mapper | 徽章改“已用/已接入”，英文 README 从 Planned 移到 Landed；`README.md:144` 去掉“（规划中）” | 文档 + AR |
| C3 | **中英 README 不对等** | `README.en.md:100` 与 `:372-391` 有完整 14 项路线图；`README.md` 无对应章节，只有 `:310` 的 8 项“未完成”清单 | 中文读者拿不到优先级与取舍 | 中文 README 增“技术路线图”一节，与英文同源；或统一指向本文 | 文档 |
| C4 | **CHANGELOG 引用失效** | `CHANGELOG.md:35`“排序和取舍见 README「十二、里程碑」” | `README.md:343` 的「里程碑」只列 2026-09/10/11 已发生事件，无排序取舍；且该节是第 13 个二级标题 | 引用改为指向本文（`心飞物流TMS-未来功能与技术栈路线图.md` §2） | 文档 |
| C5 | **《53-全量重构总体规划》缺失** | `itxinfei-logistics-service-api/.../feign/OrderFeign.java:26`、`.../DTO/OrderDTO.java:27` 以《53》为强制约束 | 仓库无此文；知识库 24 份缺失清单里也没有《53》 | 补登记到缺失文档清单，落实回收或豁免；否则 Feign 契约改动无据可依 | PM + AR |

> 附带一条（不计入五项）：`docs/brand/banner.html` 把 Doris 写成现状（“Doris 做经营分析”），`README.md:43-51` 在首屏展示 29 个徽章但不显示状态，两者叠加会让读者把 13 个“规划中”全当成在用。建议首屏徽章分组：已用 / 规划中。

---

## 四、映射到 M1–M4 的迭代

| 阶段/迭代 | 纳入的路线图项 | 理由 | 交付物 |
|---|---|---|---|
| **M1**（I1.1–I1.3） | 无新增能力；仅 C1–C4 的口径修正（并入文档校准） | M1 的目标是 P0 清零，任何新技术都会挤占资源 | 口径修正后的 README/徽章/CHANGELOG |
| **M2 / I2.3**（质量与可观测） | RM-02 Zipkin（裁决后）、RM-03 Resilience4j 观测收口 | traceId 与看板本来就在做，顺路接一个 trace 后端成本最低 | 调用链可查、熔断指标上板、键注册表登记 |
| **M3 / I3.2**（性能/备份/部署） | RM-01 RustFS（裁决后） | 与部署、存储、POD 留存改造同批做，避免两次动文件服务 | 存储切换与回退演练报告 |
| **M3 / I3.1**（多租户与权限） | RM-23 五档数据权限 | 与权限矩阵同一批改，单独做会二次改 BFF | 数据权限用例 + 例外清单 |
| **M4 / I3.4**（试点） | 无新增；作为 4 个“按量复核点” | 试点才拿得到真实轨迹量与检索量 | 量级结论，决定 RM-05/07/15/17 是否启动 |
| **不进本轮**（18 项） | RM-05、06、07、08、09、10、11、12、13、14、15、16、17、18、19、20、21、22、25 | 无数据、无客户需求或已被否决 | 列入本文，按季度复核 |
| **可插队** | RM-24 个人中心与 Excel 导入导出 | 工作量小、无强依赖、商用体验直接相关 | 可插在 M2 之后任一边界 |

**四个“量级触发器”**（试点后复核，不提前立项）：

| 触发器 | 阈值（建议，需压测校准） | 触发项 |
|---|---|---|
| 轨迹写入 | 峰值 >2000 点/秒或 RabbitMQ 积压持续 >5 分钟 | RM-05 Kafka、RM-15 TDengine |
| 运单检索 | 单租户运单 >100 万且多条件查询 P95 >1s | RM-07 ES |
| 报表需求 | 客户要求自助配置报表 ≥3 次 | RM-09 Doris、RM-14 积木报表 |
| 排线收益 | BFD 装载率低于行业基准 ≥5 个百分点 | RM-08 / RM-18 / RM-19 / RM-20 |

---

## 五、待裁决清单（4 项，按截止时间排序）

| # | 裁决项 | 选项 | 建议 | 谁定 | 截止 |
|---|---|---|---|---|---|
| 1 | Zipkin 还是 OTel Collector | A Zipkin（README 原计划）；B OTel + 任一后端；C 只做 traceId 不接后端 | **B**（OTel 是事实标准，Zipkin 可作为后端之一，避免二次改造） | AR + PM | I2.3 开工前 |
| 2 | RustFS 是否替换 MinIO | A 替换；B 并存双写；C 维持 MinIO 不引入 RustFS | **A**（单存储更省运维；MinIO 保留只读回退窗口） | AR + 运维 | I3.2 开工前 |
| 3 | 五档数据权限是否本轮做 | A 本轮做（I3.1）；B 只做“本人/全部”两档；C 不做 | **B**（先两档收口风险，五档等《62》原文） | PM + AR | I3.1 开工前 |
| 4 | Kafka 是否重启评估 | A 不评估（维持 BA-09）；B 试点后按量评估 | **B**（保留触发器，不提前投入） | AR | M4 复盘时 |

---

**文档结束**。25 项分布：已实现 2（RM-03 Resilience4j、RM-04 MapStruct）、骨架 7（RM-01、08、17、19、20、21、22）、纯规划 15（RM-02、06、07、09、10、11、12、13、14、15、16、18、23、24、25）、已否决 1（RM-05 Kafka）。本轮纳入 4 项（RM-01、02、03、23），可插队 1 项（RM-24），不进本轮 20 项。
