package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.Order;

/**
 * C1 支付闸门（3PL 口径，D1=C，不实现 COD）
 *
 * <p>在订单状态推进前判定「能否进入调度 / 取件 / 签收」：</p>
 * <ul>
 *   <li>散客（无会员或未配置月结账户）：按 PREPAID 处理，paymentStatus 非已支付一律拒绝；</li>
 *   <li>签约客户（账户 settle_type=POSTPAID）：按 credit_limit / credit_used / credit_term 校验，
 *       超授信或超账期拒绝；</li>
 *   <li>{@code pay.gate.enabled=false}（默认）时直接放行，保持历史行为便于灰度。</li>
 * </ul>
 *
 * <p>只读订单与信用账户，不改订单状态机流转图（OrderStatusTransitions 不变），不跨模块写表。</p>
 */
public interface IOrderPaymentGateService {

    /**
     * 校验订单能否从当前状态推进到目标状态（仅做支付维度判定，流转合法性仍由状态机负责）。
     *
     * @param current      库中当前订单（必须带 paymentStatus / memberId / amount）
     * @param targetStatus 目标订单状态 code
     * @throws com.itxinfei.logistics.common.exception.XfException 闸门拦截时抛出，message 即拦截原因
     */
    void assertTransitionAllowed(Order current, Integer targetStatus);

    /**
     * 解析订单当前的结算方式快照（C2 签收事件用）。
     *
     * <p>与 {@link #assertTransitionAllowed} 同一口径，但不受 {@code pay.gate.enabled} 影响：
     * 快照是事实记录，不是门禁。查询异常回落 {@code UNKNOWN}，不抛异常、不阻断签收。</p>
     *
     * @param order 订单（需带 memberId）
     * @return 结算方式，永不为 null
     */
    com.itxinfei.logistics.enums.SettlementMode resolveSettlementMode(Order order);
}
