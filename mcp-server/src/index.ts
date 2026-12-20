#!/usr/bin/env node
/**
 * 心飞物流 TMS 只读 MCP server。
 *
 * 把 itxinfei-logistics 的订单 / 运单 / 运输轨迹 / 人工排线查询能力暴露成 MCP 工具，
 * 供 Claude Desktop、Cursor、妙手等 MCP 客户端调用。
 *
 * 鉴权：调用方需提供登录 token（Sa-Token uuid，有效期 7200 秒），见 README.md。
 * 所有工具均为只读查询，不开放任何写操作。
 */

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";

const BASE_URL = (process.env.XINFEI_BASE_URL ?? "http://localhost:8760/api").replace(/\/+$/, "");
const TOKEN = (process.env.XINFEI_TOKEN ?? "").trim();
const TIMEOUT_MS = Number(process.env.XINFEI_TIMEOUT ?? "15") * 1000;

function requireToken(): void {
  if (!TOKEN) {
    throw new Error(
      "未配置 XINFEI_TOKEN。登录管理端后从浏览器请求头/接口响应里复制 token，" +
        "或在启动前设置环境变量 XINFEI_TOKEN。详见 mcp-server/README.md。",
    );
  }
}

function headers(): Record<string, string> {
  return { token: TOKEN, Accept: "application/json" };
}

async function request(path: string, init?: RequestInit): Promise<unknown> {
  requireToken();
  let resp: Response;
  try {
    resp = await fetch(`${BASE_URL}${path}`, {
      ...init,
      headers: { ...headers(), ...(init?.headers as Record<string, string> | undefined) },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (err) {
    throw new Error(`请求 ${path} 失败：${err instanceof Error ? err.message : String(err)}`);
  }

  const text = await resp.text();
  let body: unknown = text;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    /* 非 JSON 原文返回 */
  }

  if (!resp.ok) {
    const detail = typeof body === "string" ? body : JSON.stringify(body);
    throw new Error(`接口返回 HTTP ${resp.status}：${String(detail).slice(0, 500)}`);
  }

  // 后端统一响应包装 R{code,data}：成功取 data，业务失败抛错
  if (body && typeof body === "object" && "code" in body && "data" in body) {
    const wrapped = body as { code: number; data?: unknown; message?: string; msg?: string };
    if (wrapped.code !== 0 && wrapped.code !== 200) {
      const msg = wrapped.message ?? wrapped.msg ?? JSON.stringify(body);
      throw new Error(`业务失败 code=${wrapped.code}：${String(msg).slice(0, 500)}`);
    }
    return wrapped.data ?? body;
  }
  return body;
}

function textResult(value: unknown) {
  return { content: [{ type: "text" as const, text: JSON.stringify(value, null, 2) }] };
}

const server = new McpServer({
  name: "心飞物流 TMS（只读）",
  version: "0.1.0",
});

server.registerTool(
  "get_order",
  {
    description: "按订单号查询订单详情（收发货人、货物、金额、状态、关联运单）。",
    inputSchema: {
      order_id: z.string().describe("订单号"),
    },
  },
  async ({ order_id }) => textResult(await request(`/manager/order-manager/order/${encodeURIComponent(order_id.trim())}`)),
);

server.registerTool(
  "page_orders",
  {
    description: "分页查询订单列表。status 为订单状态码；phone 为发/收货人手机号。",
    inputSchema: {
      page: z.number().int().default(1).describe("页码，从 1 开始"),
      page_size: z.number().int().default(10).describe("每页条数"),
      status: z.number().int().optional().describe("订单状态码"),
      sender_phone: z.string().optional().describe("发货人手机号"),
      receiver_phone: z.string().optional().describe("收货人手机号"),
    },
  },
  async ({ page, page_size, status, sender_phone, receiver_phone }) => {
    const payload: Record<string, unknown> = { page, pageSize: page_size };
    if (status !== undefined) payload.status = status;
    if (sender_phone) payload.senderPhone = sender_phone.trim();
    if (receiver_phone) payload.receiverPhone = receiver_phone.trim();
    return textResult(
      await request("/manager/order-manager/order/page", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      }),
    );
  },
);

server.registerTool(
  "get_transport_order",
  {
    description: "按运单 ID 查询运单详情（状态、调度状态、取派任务、运输段）。",
    inputSchema: {
      transport_order_id: z.string().describe("运单 ID"),
    },
  },
  async ({ transport_order_id }) =>
    textResult(await request(`/manager/transport-order-manager/${encodeURIComponent(transport_order_id.trim())}`)),
);

server.registerTool(
  "page_transport_orders",
  {
    description: "分页查询运单列表。status 为运单状态码，scheduling_status 为调度状态码。",
    inputSchema: {
      page: z.number().int().default(1).describe("页码，从 1 开始"),
      page_size: z.number().int().default(10).describe("每页条数"),
      status: z.number().int().optional().describe("运单状态码"),
      scheduling_status: z.number().int().optional().describe("调度状态码"),
    },
  },
  async ({ page, page_size, status, scheduling_status }) => {
    const payload: Record<string, unknown> = { page, pageSize: page_size };
    if (status !== undefined) payload.status = status;
    if (scheduling_status !== undefined) payload.schedulingStatus = scheduling_status;
    return textResult(
      await request("/manager/transport-order-manager/page", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      }),
    );
  },
);

server.registerTool(
  "trace_order",
  {
    description: "按订单号查询运输轨迹（GPS 节点序列，含经纬度与上报时间）。",
    inputSchema: {
      order_id: z.string().describe("订单号"),
    },
  },
  async ({ order_id }) =>
    textResult(await request(`/web-customer/orderTrace/trace?orderId=${encodeURIComponent(order_id.trim())}`)),
);

server.registerTool(
  "page_route_plans",
  {
    description: "分页查询人工排线计划（FEAT-006：顺序 + 预计里程）。",
    inputSchema: {
      page: z.number().int().default(1).describe("页码，从 1 开始"),
      page_size: z.number().int().default(10).describe("每页条数"),
      status: z.number().int().optional().describe("排线状态码"),
      line_id: z.number().int().optional().describe("线路 ID"),
    },
  },
  async ({ page, page_size, status, line_id }) => {
    const params = new URLSearchParams({ page: String(page), pageSize: String(page_size) });
    if (status !== undefined) params.set("status", String(status));
    if (line_id !== undefined) params.set("lineId", String(line_id));
    return textResult(await request(`/manager/route-plan/page?${params.toString()}`));
  },
);

server.registerTool(
  "get_route_plan",
  {
    description: "查询单条人工排线计划详情（orders 按执行顺序 seq 升序）。",
    inputSchema: {
      plan_id: z.number().int().describe("排线计划 ID"),
    },
  },
  async ({ plan_id }) => textResult(await request(`/manager/route-plan/${plan_id}`)),
);

async function main(): Promise<void> {
  const transport = new StdioServerTransport();
  await server.connect(transport);
}

main().catch((err) => {
  console.error("MCP server 启动失败：", err);
  process.exit(1);
});
