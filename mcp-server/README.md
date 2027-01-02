# 心飞物流 MCP Server（只读）

把心飞物流 TMS 的订单、运单、运输轨迹、人工排线查询能力暴露成 [MCP](https://modelcontextprotocol.io/) 工具，
让 Claude Desktop、Cursor、妙手等 AI 客户端用自然语言直接查业务数据。

**只读**：所有工具都是查询，不开放任何新增 / 修改 / 删除操作，不写库、不改单。

## 工具清单

| 工具 | 作用 | 后端接口 |
| --- | --- | --- |
| `get_order(order_id)` | 订单详情（收发货人、货物、金额、状态、关联运单） | `GET /api/manager/order-manager/order/{id}` |
| `page_orders(page, page_size, status?, sender_phone?, receiver_phone?)` | 订单分页列表 | `POST /api/manager/order-manager/order/page` |
| `get_transport_order(transport_order_id)` | 运单详情（状态、调度状态、取派任务、运输段） | `GET /api/manager/transport-order-manager/{id}` |
| `page_transport_orders(page, page_size, status?, scheduling_status?)` | 运单分页列表 | `POST /api/manager/transport-order-manager/page` |
| `trace_order(order_id)` | 运输轨迹（GPS 节点序列：经纬度 + 上报时间） | `GET /api/web-customer/orderTrace/trace?orderId=` |
| `page_route_plans(page, page_size, status?, line_id?)` | 人工排线计划分页（FEAT-006） | `GET /api/manager/route-plan/page` |
| `get_route_plan(plan_id)` | 排线详情（orders 按执行顺序 seq 升序） | `GET /api/manager/route-plan/{id}` |

接口契约来自仓库内 Controller（见仓内 `itxinfei-logistics-web/*/controller/`），字段随版本演进时以代码为准。

## 前置条件

1. 后端跑起来：本地最小全栈用 `deploy/docker-compose.min.yml`；网关入口默认 `http://localhost:8760/api`。
2. 一个已登录的账号，且具备订单 / 运单 / 排线的查看权限（演示环境 `admin / 123456`，租户编码以你库里 `sys_tenant.code` 为准）。
3. 拿到该账号的 **token**（Sa-Token uuid，有效期 7200 秒）。

### 获取 token

登录接口有图形验证码，server 不做自动登录，需要你手动拿一次 token：

- 浏览器登录管理端后，F12 → Network → 任一 `/api/**` 请求 → 请求头里的 `token` 字段；
- 或在登录页响应里取（`/api/auth/anno/login` 成功返回体的 `data.token`）。

token 过期后重新取一次即可，不需要重启服务。

## 安装

Node.js ≥ 18。

**当前尚未发布到 npm Registry**（`itxinfei-logistics-mcp` 在 registry 上还查不到），请从源码安装：

```bash
cd mcp-server
npm install && npm run build
node dist/index.js            # 或 npm start
```

发布到 npm 之后，可以改用免安装方式：

```bash
npm install -g itxinfei-logistics-mcp      # 全局
# 或免安装直接跑
npx itxinfei-logistics-mcp
```

## 配置

环境变量（可写进 `.env`，参考 `.env.example`）：

| 变量 | 必填 | 说明 |
| --- | --- | --- |
| `XINFEI_TOKEN` | 是 | 上一步拿到的 Sa-Token |
| `XINFEI_BASE_URL` | 否 | 默认 `http://localhost:8760/api` |
| `XINFEI_TIMEOUT` | 否 | 请求超时秒数，默认 15 |

## MCP 客户端接入

Claude Desktop / Cursor 的 MCP 配置（stdio）：

```json
{
  "mcpServers": {
    "itxinfei-logistics": {
      "command": "npx",
      "args": ["-y", "itxinfei-logistics-mcp"],
      "env": { "XINFEI_TOKEN": "粘贴你的token" }
    }
  }
}
```

全局安装后也可以直接用命令 `itxinfei-logistics-mcp`。

## 维护者发版

前提：本机 `mcp-publisher` 已登录（`mcp-publisher login github`，GitHub 账号需是 `itxinfei`）。

```bash
# 安装发布工具（Windows）
$arch = "amd64"; Invoke-WebRequest -Uri "https://github.com/modelcontextprotocol/registry/releases/latest/download/mcp-publisher_windows_$arch.tar.gz" -OutFile "$env:TEMP\pub.tar.gz"
tar -xzf "$env:TEMP\pub.tar.gz" -C "$HOME\.local\bin" mcp-publisher.exe
```

一键发布（构建 → npm → 官方 Registry）：

```pwsh
pwsh -File .\publish.ps1 -Otp <npm 两步验证动态口令>
```

包发出去之后，AI 客户端就能用 `npx itxinfei-logistics-mcp` 装到；Registry 条目可用下面的命令复核：

```bash
curl "https://registry.modelcontextprotocol.io/v0.1/servers?search=itxinfei-logistics-mcp"
```

## 安全边界

- 仅只读接口；无写操作工具。
- token 只发给 `XINFEI_BASE_URL` 指向的后端，不外传第三方。
- 生产环境请把后端放在内网 / VPN 之后，不要把网关暴露到公网再配 token。
