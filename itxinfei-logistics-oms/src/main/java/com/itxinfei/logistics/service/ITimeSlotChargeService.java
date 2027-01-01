package com.itxinfei.logistics.service;

/**
 * 取件时段费生成（卡 A-2 / C24，用户 2026-12-29 拍板 t1：核销时生成待审记录）。
 *
 * <p>自提点自取订单核销（9→10）事务提交后调用：按订单归一时段查
 * {@code cost_time_slot_rate}，命中即生成 PENDING 的 {@code cost_expense(type=TIME_SLOT)}，
 * bill_no = TS{订单id} 幂等，复用既有成本票据审核链。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
public interface ITimeSlotChargeService {

    /**
     * 取件核销后生成时段费（fail-open：任何异常只记日志，不阻断核销主流程）。
     *
     * @param orderId    订单ID
     * @param verifierId 核销操作人ID（可空，客户自取时为空）
     */
    void chargeOnPickupVerify(Long orderId, Long verifierId);
}
