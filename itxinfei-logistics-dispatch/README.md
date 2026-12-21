# 调度服务

心飞物流 TMS 的调度/通知服务，负责定时调度（XXL-Job）、通知与短信网关、消息模板管理及 ETA 时效偏离扫描。

- **端口**：8190（HTTP，经网关 `/api/dispatch-service/**` 接入）
- **服务名**：itxinfei-logistics-dispatch

实际路由见仓库根 `deploy/apps/route-inventory.md`；端口取自 `src/main/resources/application.yml`。