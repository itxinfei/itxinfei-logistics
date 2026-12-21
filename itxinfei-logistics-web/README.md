# Web BFF 父模块

心飞物流 TMS 的 BFF（Backend For Frontend）聚合层父模块，按四个端拆分为四个可独立部署的子服务，统一经网关接入。

- **职责**：父模块（pom 聚合），本身不含业务代码；四个子端负责聚合/裁剪后端服务数据，供对应前端调用。
- **端口**：无（父模块自身不运行）；四个子端端口 8161-8164。

| 子端 | 服务 | 端口 | 网关前缀 |
| --- | --- | --- | --- |
| 管理端 | itxinfei-logistics-web-manager | 8161 | `/api/manager/**` |
| 司机端 | itxinfei-logistics-web-driver | 8162 | `/api/web-driver/**` |
| 快递员端 | itxinfei-logistics-web-courier | 8163 | `/api/web-courier/**` |
| 客户端 | itxinfei-logistics-web-customer | 8164 | `/api/web-customer/**` |

网关前缀与实际路由见仓库根 `deploy/apps/route-inventory.md`；各子端端口取自其 `src/main/resources/application.yml`。
