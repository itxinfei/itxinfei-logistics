# 轨迹接入服务（netty）

心飞物流 TMS 的轨迹/定位接入服务，通过 Netty 长连接承接车载终端上报，负责 GPS 轨迹采集、告警与回放数据支撑。

- **端口**：8192（HTTP，经网关 `/api/netty-service/**` 接入）
- **设备 TCP 接入端口**：8194（不经网关，见 `application.yml` 的 `netty.port`）
- **服务名**：itxinfei-logistics-netty

实际路由见仓库根 `deploy/apps/route-inventory.md`。