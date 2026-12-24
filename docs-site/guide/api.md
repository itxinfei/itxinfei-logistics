# API 与鉴权

## 统一入口

所有外部请求走网关 `http://<host>:8760/api/**`，由网关做路由与鉴权。

| 前缀 | 转发到 |
| --- | --- |
| `/api/auth/**` | auth(:9000) |
| `/api/v1/**` | auth(:9000) |
| `/api/manager/**` | web-manager(:8161) |
| `/api/web-customer/**` | web-customer(:8164) |
| `/api/web-driver/**` | web-driver(:8162) |
| `/api/web-courier/**` | web-courier(:8163) |
| `/api/netty-service/**` | netty(:8192，HTTP；TCP 设备接入为 :8194) |
| `/api/file/**` | file-server(:8195) |
| `/api/dispatch-service/**` | dispatch(:8190) |
| `/api/share/**` | oms(:8186) |
| `/api/geo/**` | web-manager(:8161)，StripPrefix=**1** |
| `/api/staff/**` | auth(:9000)，StripPrefix=**1** |

网关默认 `StripPrefix=2`（`/api/manager/xxx` → 后端 `/xxx`）；`/api/geo/**`、`/api/staff/**` 为 **1**（→ 后端 `/geo/xxx`、`/staff/xxx`）。

## 统一响应

```json
{
  "code": 0,
  "msg": "success",
  "data": {}
}
```

| code | 含义 |
| --- | --- |
| 0 | 成功 |
| 400 | 参数错误 |
| 401 | 未登录 / token 失效 |
| 403 | 无权限 |
| 500 | 服务端异常（部分接口会返回业务降级信息） |

分页接口额外返回 `page`、`pagesize`、`counts`、`pages`，数据列表在 `items`。

## 鉴权

### 头名是 `token`，不是 Authorization

```http
GET /api/v1/menus/routes HTTP/1.1
Host: localhost:8760
token: 3cafaeac-e4fa-4fba-a457-9e854d41b61e
```

这是最容易踩的坑：用 `Authorization: Bearer xxx` 会直接 401。

### 登录流程

**第一步：取验证码**

```http
GET /api/auth/anno/captcha?key=<随机串>
```

返回图片，答案写入 Redis，TTL 120 秒。`key` 由客户端生成，用于关联。

**第二步：登录**

```http
POST /api/auth/anno/login
Content-Type: application/json

{
  "tenantCode": "xinfei",
  "account": "admin",
  "password": "******",
  "key": "<与取验证码时相同>",
  "code": "<验证码答案>"
}
```

成功后返回 `data.token`，后续请求放在 `token` 头里。

**第三步：取菜单**

```http
GET /api/v1/menus/routes
token: <上一步返回的 token>
```

返回动态路由树，前端据此渲染菜单。

### 登录保护

| 机制 | 说明 |
| --- | --- |
| 验证码 | Redis 键 `xinfei:captcha:<key>`，TTL 120 秒 |
| 失败计数 | `xinfei:captcha:fail:<key>` |
| 登录失败限流 | `xinfei:login:fail:<tenant>:<account>:<ip>` |
| Same-Token | 防绕过网关直连业务服务 |

## 报表接口示例

以下路径均为 `web-manager` 提供，实测可用：

| 报表 | 路径 |
| --- | --- |
| 油耗报表 | `GET /api/manager/truck-fuel/report` |
| 车辆利用率 | `GET /api/manager/report/truck-utilization` |
| 客户价值 | `GET /api/manager/report/customer-credit/page?page=1&pageSize=5` |
| 司机绩效 | `GET /api/manager/kpi/driver/page?page=1&pageSize=5` |
| 承运商绩效 | `GET /api/manager/kpi/carrier/page?page=1&pageSize=5` |
| 应收账龄 | `GET /api/manager/freight-bill/receivable-aging` |

::: tip 参数与响应以实际为准
上表是路径清单。各接口的查询参数（时间范围、租户、网点）与响应字段，以 Swagger 与前端 `src/api/` 目录为准。
:::

## Swagger

后端集成了 springdoc-openapi 3.2.1。服务启动后访问：

```text
http://<host>:<服务端口>/swagger-ui/index.html
```

生产环境建议关闭 Swagger 或加访问控制。

## 调试建议

```bash
# 1. 取验证码（同时会写 Redis）
curl "http://localhost:8760/api/auth/anno/captcha?key=test123"

# 2. 从 Redis 取答案（仅本地调试）
docker exec redis redis-cli -a <密码> GET "xinfei:captcha:test123"

# 3. 登录拿 token
curl -X POST http://localhost:8760/api/auth/anno/login \
  -H "Content-Type: application/json" \
  -d '{"tenantCode":"xinfei","account":"admin","password":"******","key":"test123","code":"<上一步的值>"}'

# 4. 带 token 调业务接口
curl http://localhost:8760/api/v1/menus/routes -H "token: <token>"
```

前端开发时 API 基址应指向网关，并保留 `/api` 前缀；如果是 nginx 反代（例如 `/prod-api`），前缀由 nginx 重写，前端不要重复拼 `/api`。
