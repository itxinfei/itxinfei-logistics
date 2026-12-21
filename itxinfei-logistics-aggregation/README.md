# 数据聚合服务

心飞物流 TMS 的数据聚合服务，将多源业务数据聚合后落库，便于统一查询与看板/大屏消费。

- **端口**：8191（HTTP，经网关接入）
- **服务名**：itxinfei-logistics-aggregation

本服务未在网关单独暴露路由；端口取自 `src/main/resources/application.yml`。

