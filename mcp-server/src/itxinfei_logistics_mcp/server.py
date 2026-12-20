"""心飞物流 TMS 只读 MCP server。

把 itxinfei-logistics 的订单 / 运单 / 轨迹 / 人工排线查询能力暴露成 MCP 工具，
供 Claude Desktop、Cursor、妙手等 MCP 客户端调用。

鉴权：调用方需在环境变量里提供登录 token（Sa-Token uuid，有效期 7200 秒）。
获取方式见 README.md；本 server 不做自动登录（登录接口有图形验证码）。

所有工具均为只读查询，不开放任何写操作。
"""

from __future__ import annotations

import os
from typing import Any

try:
    import httpx
except ImportError:  # fastmcp 4.2+ 起默认携带 pydantic httpx2（httpx 的官方继任者）
    import httpx2 as httpx

from fastmcp import FastMCP

BASE_URL = os.getenv("XINFEI_BASE_URL", "http://localhost:8760/api").rstrip("/")
TOKEN = os.getenv("XINFEI_TOKEN", "").strip()
TIMEOUT = float(os.getenv("XINFEI_TIMEOUT", "15"))

mcp = FastMCP(
    "心飞物流 TMS（只读）",
    instructions=(
        "心飞物流 TMS 只读查询工具集。可查订单、运单、运输轨迹、人工排线。"
        "所有工具只读，不修改任何数据。若提示 token 缺失或失效，"
        "请用户按 mcp-server/README.md 重新获取并配置 XINFEI_TOKEN。"
    ),
)


def _headers() -> dict[str, str]:
    return {"token": TOKEN, "Accept": "application/json"}


def _require_token() -> None:
    if not TOKEN:
        raise RuntimeError(
            "未配置 XINFEI_TOKEN。登录管理端后从浏览器请求头/接口响应里复制 token，"
            "或在启动前设置环境变量 XINFEI_TOKEN。详见 mcp-server/README.md。"
        )


def _unwrap(body: Any, status_code: int) -> Any:
    """统一响应解包：R{code,data} 包装取 data；HTTP 非 2xx 抛错并附服务端原文。"""
    if status_code >= 400:
        text = body if isinstance(body, str) else _dumps(body)
        raise RuntimeError(f"接口返回 HTTP {status_code}：{text[:500]}")
    if isinstance(body, dict) and "code" in body and "data" in body:
        code = body.get("code")
        if code not in (0, 200):
            msg = body.get("message") or body.get("msg") or _dumps(body)
            raise RuntimeError(f"业务失败 code={code}：{str(msg)[:500]}")
        return body.get("data")
    return body


def _dumps(obj: Any) -> str:
    import json

    return json.dumps(obj, ensure_ascii=False, default=str)


async def _get(path: str, params: dict[str, Any] | None = None) -> Any:
    _require_token()
    async with httpx.AsyncClient(timeout=TIMEOUT, base_url=BASE_URL) as client:
        resp = await client.get(path, headers=_headers(), params=params)
        try:
            body = resp.json()
        except ValueError:
            body = resp.text
        return _unwrap(body, resp.status_code)


async def _post(path: str, payload: dict[str, Any]) -> Any:
    _require_token()
    async with httpx.AsyncClient(timeout=TIMEOUT, base_url=BASE_URL) as client:
        resp = await client.post(path, headers=_headers(), json=payload)
        try:
            body = resp.json()
        except ValueError:
            body = resp.text
        return _unwrap(body, resp.status_code)


@mcp.tool
async def get_order(order_id: str) -> Any:
    """按订单号查询订单详情（收发货人、货物、金额、状态、关联运单）。"""
    return await _get("/manager/order-manager/order/" + order_id.strip())


@mcp.tool
async def page_orders(
    page: int = 1,
    page_size: int = 10,
    status: int | None = None,
    sender_phone: str | None = None,
    receiver_phone: str | None = None,
) -> Any:
    """分页查询订单列表。status 为订单状态码；phone 为发/收货人手机号。"""
    payload: dict[str, Any] = {"page": page, "pageSize": page_size}
    if status is not None:
        payload["status"] = status
    if sender_phone:
        payload["senderPhone"] = sender_phone.strip()
    if receiver_phone:
        payload["receiverPhone"] = receiver_phone.strip()
    return await _post("/manager/order-manager/order/page", payload)


@mcp.tool
async def get_transport_order(transport_order_id: str) -> Any:
    """按运单 ID 查询运单详情（状态、调度状态、取货/派送任务、运输段）。"""
    return await _get("/manager/transport-order-manager/" + transport_order_id.strip())


@mcp.tool
async def page_transport_orders(
    page: int = 1,
    page_size: int = 10,
    status: int | None = None,
    scheduling_status: int | None = None,
) -> Any:
    """分页查询运单列表。status 为运单状态码，scheduling_status 为调度状态码。"""
    payload: dict[str, Any] = {"page": page, "pageSize": page_size}
    if status is not None:
        payload["status"] = status
    if scheduling_status is not None:
        payload["schedulingStatus"] = scheduling_status
    return await _post("/manager/transport-order-manager/page", payload)


@mcp.tool
async def trace_order(order_id: str) -> Any:
    """按订单号查询运输轨迹（GPS 节点序列，含经纬度与上报时间）。"""
    return await _get("/web-customer/orderTrace/trace", {"orderId": order_id.strip()})


@mcp.tool
async def page_route_plans(
    page: int = 1,
    page_size: int = 10,
    status: int | None = None,
    line_id: int | None = None,
) -> Any:
    """分页查询人工排线计划（FEAT-006：顺序 + 预计里程）。"""
    params: dict[str, Any] = {"page": page, "pageSize": page_size}
    if status is not None:
        params["status"] = status
    if line_id is not None:
        params["lineId"] = line_id
    return await _get("/manager/route-plan/page", params)


@mcp.tool
async def get_route_plan(plan_id: int) -> Any:
    """查询单条人工排线计划详情（orders 按执行顺序 seq 升序）。"""
    return await _get("/manager/route-plan/" + str(plan_id))


def main() -> None:
    mcp.run()


if __name__ == "__main__":
    main()
