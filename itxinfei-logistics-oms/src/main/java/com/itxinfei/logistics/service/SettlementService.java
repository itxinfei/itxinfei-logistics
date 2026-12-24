package com.itxinfei.logistics.service;

/**
 * 结算服务
 *
 * <p>订单签收后生成运费明细与结算单，打通"运费算出 → 入账 → 对账"环节。
 * 事件处理幂等：同一订单重复触发不会重复生成。</p>
 */
public interface SettlementService {

    /**
     * 订单签收结算：生成运费明细与应收结算单（状态=待对账）。
     *
     * <p>返回成败供调用方兜底：失败时由调用方登记结算待发箱（B-1），
     * 避免异常被吞后无人知晓、应收单永久缺失。幂等跳过（已存在/无需结算）视为成功。</p>
     *
     * @param orderId           订单id
     * @param transportOrderId  运单id（可为空）
     * @return true=结算已就绪或无需结算；false=处理异常，本事务已回滚
     */
    boolean settle(String orderId, String transportOrderId);
}
