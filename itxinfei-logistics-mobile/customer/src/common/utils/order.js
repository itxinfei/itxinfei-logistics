/* 心飞物流TMS 客户端 · 订单状态/枚举映射（禁硬编码数字）
   状态码 =《07》§一 紧凑口径 1~12（旧 23xxx 已全线作废，勿回填）
   状态色映射（UI规范 §2.1）：待处理=warning / 进行中=primary / 已完成=success / 异常=error

   ⚠ 单一真源：状态表只在 `../constants.ts`（D-48 客户 7 档视图）维护一次，
   本文件仅把视图档派生为 {label,type} 形态，禁止在此重复写状态码表（UI-007 同源）。
   曾因两处各写一份，导致 7=「网点出库」/「运输中」、11=「拒收」/「已拒收」在同一端
   不同页面显示不一致（2026-12-19 收敛）。 */

import { ORDER_STATUS_MAP as ORDER_STATUS_VIEW, orderStatusView } from '../constants';

export const ORDER_STATUS_MAP = Object.fromEntries(
  Object.entries(ORDER_STATUS_VIEW).map(([code, view]) => [
    Number(code),
    { label: view.text, type: view.type, level: view.level },
  ]),
);

export const statusInfo = (status) => {
  const view = orderStatusView(status);
  return { label: view.text, type: view.type, level: view.level };
};

/**
 * 展示档（VLG-03）：后端下发的 customerStatus（如「待自取」）优先于订单状态。
 * 派生口径由后端计算（delivery_mode=2 且已入库且仍停 9），前端不做区间硬编码。
 * customerStatus 只覆盖「文案」，颜色仍跟随底层订单状态：否则已签收等终态会被
 * 一律刷成待处理橙（warning），违反 §2.1 状态—颜色固定映射。
 */
export const displayStatus = (item) =>
  item && item.customerStatus
    ? { label: item.customerStatus, type: statusInfo(item && item.status).type }
    : statusInfo(item && item.status);

/** 付款方式 1预结 2到付 */
export const payMethodLabel = (m) => (m === 1 ? '预结' : m === 2 ? '到付' : '-');
/** 付款状态 1未付 2已付 */
export const payStatusLabel = (s) => (s === 1 ? '未付' : s === 2 ? '已付' : '-');
/** 取件方式 1网点自寄 2上门取件 */
export const pickupTypeLabel = (t) => (t === 1 ? '网点自寄' : t === 2 ? '上门取件' : '-');
/** 订单类型 1同城 2城际 */
export const orderTypeLabel = (t) => (t === 1 ? '同城' : t === 2 ? '城际' : '-');

/** 格式化 LocalDateTime 字符串为 yyyy-MM-dd HH:mm */
export const fmtTime = (t) => {
  if (!t) return '-';
  const s = String(t).replace('T', ' ');
  return s.length > 16 ? s.slice(0, 16) : s;
};
