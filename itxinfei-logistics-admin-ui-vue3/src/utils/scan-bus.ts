/**
 * PC 全局扫码分发总线（S7）。
 *
 * 全站只在 App.vue 挂载一个 ScanGunMonitor，避免页面级与全局级双监听重复触发。
 * 页面处理器后注册优先；返回 true 表示已接管，否则走「按订单号查询并展示概要」默认行为。
 */
import { ElMessage, ElMessageBox } from "element-plus";
import OrderAPI from "@/api/order";

export type ScanHandler = (code: string) => boolean | void;

const handlers: ScanHandler[] = [];

/** 注册页面级扫码处理器，返回注销函数 */
export function registerScanHandler(handler: ScanHandler): () => void {
  handlers.push(handler);
  return () => {
    const index = handlers.lastIndexOf(handler);
    if (index >= 0) handlers.splice(index, 1);
  };
}

/** 按订单号查询并展示概要；零新增后端接口 */
async function showOrderByCode(code: string): Promise<void> {
  if (/^1\d{10}$/.test(code)) {
    ElMessage.info("请输入订单号，手机号请在新建订单弹窗内使用");
    return;
  }
  try {
    const res = await OrderAPI.page({ id: code, page: 1, pageSize: 10 } as any);
    const items = res?.items ?? [];
    if (items.length === 0) {
      ElMessage.warning("未找到该订单");
      return;
    }
    if (items.length > 1) {
      ElMessage.info(`匹配到 ${res?.counts ?? items.length} 条订单，请在订单管理页筛选查看`);
      return;
    }
    const order = items[0];
    await ElMessageBox.alert(
      [
        `订单号：${order.id ?? "—"}`,
        `发件人：${order.senderName ?? "—"} ${order.senderPhone ?? ""}`,
        `收件人：${order.receiverName ?? "—"} ${order.receiverPhone ?? ""}`,
        `订单状态：${order.status ?? "—"}`,
      ].join("\n"),
      "扫码定位订单",
      { confirmButtonText: "知道了" }
    );
  } catch (error: any) {
    if (error === "cancel" || error === "close") return;
    ElMessage.error("订单查询失败，请稍后重试");
  }
}

/** 分发扫码内容：页面优先、全局兜底 */
export function dispatchGlobalScan(code: string): void {
  for (let i = handlers.length - 1; i >= 0; i -= 1) {
    if (handlers[i](code) === true) return;
  }
  void showOrderByCode(code);
}
