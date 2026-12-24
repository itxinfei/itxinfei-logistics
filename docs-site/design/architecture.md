# 架构设计

## 全景

![系统架构](/img/system-arch.png)

```text
展示层   管理端 Vue3 + 移动三端 uni-app
网关层   Spring Cloud Gateway（Sa-Token 鉴权）
服务层   11 个业务服务（含 gateway / auth / aggregation）+ 4 个 BFF 端（Nacos 注册与配置）
数据层   MySQL 8.4 单库分域 + Redis 缓存会话 + RabbitMQ 消息
```

## 分层

| 层 | 组成 | 职责 |
| --- | --- | --- |
| 接入层 | `gateway`(:8760)、`auth`(:9000)、`web-*`(:8161~8164) | 统一路由、鉴权、BFF 聚合 |
| 业务服务层 | `aggregation` / `oms` / `dispatch` / `work` / `base` / `netty` / `user` / `file-server` / `optimizer` | 领域服务，各自注册到 Nacos |
| 数据层 | MySQL 8.4.13 / Redis 8.10.3 / RabbitMQ 4.4.1 | 持久化、缓存、消息总线 |
| 支撑层 | `common` / `service-api` / `service-state` | 公共组件、Feign 契约、状态机 |

## 五条架构原则

### 1. 微服务化

业务按域拆分，各自注册到 Nacos、通过 Feign 互相调用。没有共享数据库连接，跨服务只走接口。

### 2. 单库多租户

所有业务模块共用**单一物理库**（默认 `xinfei_tms`），按表前缀划分域边界：

- 跨域写：编排下沉到同一进程的本地事务保证强一致
- 跨域异步：RabbitMQ 事件做最终一致
- **不使用 Seata**：分布式事务复杂度换不来收益，量上去按域拆库时再评估

### 3. 统一入口与鉴权

所有外部请求经 `itxinfei-logistics-gateway`（`:8760/api`）路由，鉴权是 **Sa-Token + Redis 会话**：

- 登录态实时生效，token 头名 `token`（不是 `Authorization: Bearer`）
- 接口鉴权只到登录态 + 菜单权限：`sys_user_role → sys_role` + `sys_role_menu → sys_menu`
- 受 `@SaCheckPermission` 保护的接口必须绑到角色已授权的菜单才可见
- 业务服务不重复写权限判断

### 4. 事件驱动

轨迹数据与调度事件统一经 RabbitMQ 异步解耦：

- 设备 GPS 上报 → Netty 接入 → RabbitMQ → 消费方落库
- 调度任务生成 → 事件通知 → 作业服务创建任务

### 5. 状态机优先

核心业务状态变更走统一状态机与校验器（CAS 防并发），**禁止裸 `setStatus()`**。

状态机定义在 `itxinfei-logistics-service-state`，被 oms / work / dispatch 共同依赖。

## 技术架构图

![技术架构](/img/tech-arch.png)

![微服务架构](/img/microservice-arch.png)

## 端口与入口

| 服务 | 端口 | 入口 |
| --- | --- | --- |
| gateway | 8760 | `/api/**` 统一入口 |
| auth | 9000 | `/api/auth/**`、`/api/v1/**` |
| web-manager | 8161 | `/api/manager/**` |
| web-driver | 8162 | 司机端 BFF |
| web-courier | 8163 | 快递员端 BFF |
| web-customer | 8164 | 客户端 BFF |
| base | 8185 | 基础数据 |
| oms | 8186 | 订单 |
| work | 8187 | 作业 |
| user | 8189 | 用户与会员 |
| dispatch | 8190 | 调度 |
| aggregation | 8191 | 聚合查询 |
| netty | 8192（HTTP）/ **8194（TCP）** | 轨迹 TCP 设备接入走 **8194**；8192 为 HTTP 管理/健康检查（📌 2026-12-24 订正，原写「轨迹 TCP 接入 8192」有误） |
| optimizer | 8193 | 配载求解 |
| file-server | 8195 | 附件上传下载 |

> 网关 StripPrefix=2：`/api/manager/**` → web-manager，`/api/auth/**` 与 `/api/v1/**` → auth。

## 两种部署形态

| 形态 | 仓库 | 说明 |
| --- | --- | --- |
| 微服务版 | 本仓库 | 11 个业务服务 + 4 个 BFF 端，各自独立进程 |
| 单体版 | `itxinfei-logistics-monolith` | 单进程装配，功能与微服务版一致，只差部署形态 |

单体版于 2026-12-16 起独立成仓，本仓库不再包含单体装配层。
