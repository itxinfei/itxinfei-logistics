# 服务划分

根 `pom.xml` 实测 **15 个 Maven 模块**：11 个可部署服务 + 1 个 BFF 聚合模块 `web`（内含 4 个端）+ 3 个支撑库。

下表模块名省略统一前缀 `itxinfei-logistics-`，例如 `gateway` 即 `itxinfei-logistics-gateway`。

## 可部署服务

| 模块 | 端口 | 职责 | 表前缀 |
| --- | --- | --- | --- |
| `gateway` | 8760 | 统一网关：路由、Sa-Token 校验、跨域、限流 | — |
| `auth` | 9000 | 认证中心：登录、验证码、多租户、菜单权限 | `sys_` / `dict_` |
| `base` | 8185 | 基础数据：车辆、司机、线路、车队、作业范围、机构 | `base_`（机构在 `sys_`） |
| `oms` | 8186 | 订单：生命周期状态机、Drools 计费、地图解析 | `oms_`，另有 `ems_` / `payment_order` / `customer_credit` |
| `work` | 8187 | 作业：运单、运输任务、司机作业、取派件、签收 | `work_` |
| `user` | 8189 | 用户与会员：C 端会员、地址簿 | `member_` |
| `dispatch` | 8190 | 智能调度：五阶段任务生成、路径规划 | `disp_` |
| `aggregation` | 8191 | 聚合查询：跨域只读、报表取数 | 各前缀只读 |
| `netty` | 8192（HTTP）/ **8194（TCP）** | 轨迹接入：Netty 长连接（TCP 设备接入走 **8194**，📌 2026-12-24 订正）、GPS 上报、轨迹查询 | `iot_` |
| `optimizer` | 8193 | 智能配载：OR-Tools 求解，缺失时降级规则引擎 | — |
| `file-server` | 8195 | 附件服务：POD 照片、回单上传下载 | 无业务表 |

## BFF 层（一个模块，四个端）

`web` 作为面向端的接口聚合层，**无自身数据源**，全部走 Feign：

| 子模块 | 端口 | 面向 |
| --- | --- | --- |
| `web-manager` | 8161 | 管理端 |
| `web-driver` | 8162 | 司机端 |
| `web-courier` | 8163 | 快递员端 |
| `web-customer` | 8164 | 客户端 |

## 支撑库（不单独部署）

| 模块 | 内容 |
| --- | --- |
| `common` | 全局异常处理、统一响应、工具类、常量、切面 |
| `service-api` | Feign 接口契约与 DTO，服务间调用的唯一约定 |
| `service-state` | 状态机定义与校验器，被 oms / work / dispatch 共用 |

## 依赖关系

```text
gateway
  └─ auth（校验 token）
       └─ sys_ / dict_

web-*（BFF）
  └─ Feign → oms / work / base / user / dispatch / aggregation / file-server

dispatch ──Feign──▶ oms（取订单）、base（取车辆司机线路）
work     ──Feign──▶ oms（回写订单状态）、base（取资源）
netty    ──MQ────▶ work / aggregation（轨迹事件）
optimizer ─Feign──▶ base（车型载重）
```

跨服务只走 `service-api` 里的 Feign 契约，不允许直接查对方的表。

## 表前缀与拆库边界

单库 `xinfei_tms` 内按前缀分域，量上去时**表前缀就是垂直拆库的边界**：

| 前缀 | 域 | 归属服务 |
| --- | --- | --- |
| `sys_` | 系统与权限 | auth |
| `dict_` | 公共字典 | auth |
| `oms_` | 订单 | oms |
| `work_` | 作业与运单 | work |
| `base_` | 基础数据 | base |
| `disp_` | 调度 | dispatch |
| `iot_` | IoT 与轨迹 | netty / oms |
| `member_` | 会员 | user |
