# 二次开发指南

## 先搞清楚边界

改动之前先确认你要动的是哪一层：

| 要改的东西 | 动哪里 | 注意 |
| --- | --- | --- |
| 页面样式、交互 | `admin-ui-vue3` / `mobile` | 先读 `DESIGN.md`，只用 token |
| 新增一个接口 | 对应服务的 Controller + BFF | 契约放 `service-api` |
| 业务规则（分类、计费） | Drools `.drl` | 改规则不改代码 |
| 状态流转 | `service-state` | 禁止裸 `setStatus()` |
| 表结构 | 对应域 | 按前缀归属，不要跨域建表 |

## 场景一：新增一个管理端页面

```text
1. 在 src/views/<模块>/ 下建页面
2. 在 src/api/ 下加接口定义
3. 菜单：管理端菜单是动态路由，由后端 sys_menu 下发
   - 开发期可在 router 里临时注册
   - 上线前必须落到 sys_menu + 角色授权，否则登录后看不到
4. 检查：只用了 token 变量，没有裸色值/裸间距
5. 跑 pnpm ui:check 与 pnpm type-check
```

常见坑：

- **菜单不显示**：菜单没绑到当前角色，或 `sys_role_menu` 没数据
- **按钮权限失效**：`@SaCheckPermission` 要求接口绑到已授权菜单

## 场景二：新增一个后端接口

```text
1. 领域服务里写 Controller + Service（业务逻辑）
2. 需要给端用的，在 service-api 定义 Feign 契约
3. BFF（web-manager 等）聚合后暴露给前端
4. 网关不需要改：/api/manager/** 已统一转发
```

约定：

- 返回值统一 `{code, msg, data}`
- 异常抛 `BizException`，由 `GlobalExceptionHandler` 兜底
- 需要权限的加 `@SaCheckPermission("xxx:yyy")`，并把标识加到菜单按钮
- 跨服务只走 Feign，**不要直接查对方的表**

## 场景三：新增一个业务域

只有确实需要新进程时才做，多数需求在现有域里加表加接口就够了。

```text
1. 根 pom.xml 加 <module>
2. 建模块，依赖 common + service-api
3. 申请端口（现有：8760（gateway）/9000（auth）/8185/8186/8187/8189/8190/8191/8192/8193/**8194**（netty TCP）/8195，别撞；📌 8192=netty HTTP、**8194=netty TCP**，2026-12-24 订正补入）
4. 表前缀按域新开，不要混用别人的前缀
5. Nacos 里加配置（application.yaml + 服务名.yaml）
6. 启动顺序插到合适位置，网关最后
7. 单体版仓库同步实现（两边只允许差部署形态）
```

## 场景四：改计费 / 调度规则

1. 找到对应 `.drl`（计费在 `itxinfei-logistics-oms`）
2. 改规则条件或动作
3. 用测试数据跑一遍试算，确认命中规则与金额
4. 规则里的回调方法（如 `calcFee`）**不要当死代码删**

::: warning
`.drl` 文件里的 Java 回调在 IDE 里可能显示"未使用"，那是 Drools 运行时反射调用的，删了会直接报错。
:::

## 调试技巧

| 场景 | 做法 |
| --- | --- |
| 看服务有没有注册上 | Nacos 控制台服务列表 |
| 看配置拉没拉到 | Nacos 配置管理，对比 dataId 与分组 |
| 接口 401 | 先确认头名是 `token`，再看会话是否过期 |
| 接口 500 | 看服务日志的 traceId，按 traceId 串起整条调用 |
| 前端请求打不到后端 | 浏览器 Network 看实际 URL，确认是否带 `/api` |
| 数据库连不上 | 确认服务拿的是哪个数据源配置（可能是 Nacos 里的旧值） |

## 改完要跑的门禁

```bash
# 后端
mvn -DskipTests package
mvn test                                    # 至少跑改动的模块

# 前端
pnpm ui:check
pnpm type-check
pnpm lint
```

## 同步单体版

本仓库（微服务）每新增一个功能，单体版 `itxinfei-logistics-monolith` 必须同步具备。

两边只允许差部署形态，不允许差功能。同步后按单体仓的验收清单逐项跑，缺一项算没做完。

> 📌 **2026-12-24 订正**：单体版已于 2026-12-16 独立成仓（`D:\MyCode\itxinfei-logistics-monolith`）。本同步要求与验收清单**以单体仓为准**；本仓库只保留接口契约（`service-api`）一致性要求。

## 不要做的事

- 不要为了迁就 UI 基座新建第二套后端服务或第二张业务表
- 不要在业务代码里裸 `setStatus()`
- 不要跨服务直接查表
- 不要顺手升级 Spring Boot / JDK / Spring Cloud 版本
- 不要提交真实密码、密钥、内网地址
- 不要把内部任务卡、测试报告这类工作文档搬进对外文档站
