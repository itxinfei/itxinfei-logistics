# 更新日志

按时间倒序。这里只记对人有用的事：能力变化、破坏性改动、依赖和安全升级。逐条提交流水看 `git log`。

## 2026-12

- 新增 MCP server：只读订单 / 运单 / 运输轨迹 / 人工排线查询，附 `mcp-server/server.json` 服务清单与环境变量约定
- 新增 `PersistenceExceptionAdvice`：严格模式下租户缺失不再落进兜底 500，前端可直接看到「缺租户被拒」
- 新增平台费率卡：协议价 > 费率卡 > 默认规则的计费优先级，附加费自动落库
- 修复：报价单打印区裸色值收口为设计令牌
- 文档：新增《TMS 功能现状与待办（2026-12-20）》代码实测完成度报告

## 2026-11

- 文档：README 补齐常见问题、贡献指南、安全策略与 Issue 模板；中英双版顶部加 star/fork 徽章
- 文档：Nacos 命名空间更正为 `xinfei-tms`
- 新增 `.gitattributes`，Markdown 统一 LF 行尾

## 2026-10

- 技术栈：JDK 25 + Spring Boot 4.0.10 + Vue 3 + Sa-Token 多租户 + XXL-Job
- 依赖对齐 Boot 4：MyBatis-Plus boot4 starter 3.5.18.1、springdoc-openapi 3.1.1、Sa-Token boot4 1.46.0、Druid boot4 1.2.28
- 安全升级：commons-io 2.17.0、httpclient 4.5.14
- 业务：签收凭证持久化，三端回单展示
- 业务：租户启停开关接线，禁止停用或删除平台内置租户
- 业务：车辆与司机档案在线状态、车辆证照编辑
- 修复：未登录时授权状态探测误报 401、附件上传返回值形态导致照片凭证丢失
- 修复：移动三端可访问性断点（异常上报、路线、绩效入口）

## 2026-09

- 项目立项：四端骨架、13 个微服务、全链路业务闭环

## 2023-12

- 仓库建立

---

## 后续计划

轨迹链路（RabbitMQ 事件流 + TDengine；Kafka 已按 BA-09 定案废弃）、智能排线（OR-Tools）、回单 OCR、动态 ETA，排序和取舍见 README「里程碑」。
