package com.itxinfei.logistics.vo;

import java.util.List;

/**
 * 客户全链路轨迹聚合出参（《112》§SPEC-3.2「客户全链路轨迹（新）」，v1）。
 *
 * <p>聚合来源：订单当前状态与时间字段（oms_order）+ GPS 轨迹点（netty byTasks）
 * + 停留点（netty staysByOrder，M7 §SPEC-3.7 联动）。为什么是「实时算」而不是读事件表：
 * 现网无订单状态变更历史表，event_outbox 只覆盖 CONFIRMED / PICKUP_COMPLETED /
 * ORDER_DELIVERED / ROUTE_RECALCULATED 四类事件且 ORDER_PICKUP_ARRIVED 漏在箱外，
 * 直接建事件表属独立批次，不在本批范围（方案 A 实时算，见《112》§SPEC-3.3 DDL 指针）。</p>
 *
 * <p>v1 边界（如实登记）：业务节点无坐标、无「干线网点入库/出库」节点、无批量接口、
 * 无管理端 full 接口；去噪（GPS &lt;500ms 压缩、&gt;2h 间隔插「运输中」）留待完整版。</p>
 *
 * @param orderId          订单ID（字符串，避 JS 精度丢失）
 * @param orderNo          订单号
 * @param orderStatus      订单状态码（1~12，见 OrderStatus）
 * @param orderStatusLabel 订单状态中文名（取 OrderStatus.labelOf，前端不硬编码）
 * @param nodes            时间升序完整链路（GPS 点 + 停留点 + 业务节点）
 * @param currentNodeIndex 当前最新节点下标（nodes 为空时 -1）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public record TrackFullVO(String orderId,
                          String orderNo,
                          Integer orderStatus,
                          String orderStatusLabel,
                          List<TrackNodeVO> nodes,
                          int currentNodeIndex) {
}
