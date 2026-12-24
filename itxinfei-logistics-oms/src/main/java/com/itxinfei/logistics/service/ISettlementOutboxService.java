package com.itxinfei.logistics.service;

import java.util.Map;

/**
 * 签收结算待发箱服务（B-1，2026-12-24）。
 *
 * <p>结算失败的兜底：{@code settle} 返回 false 时由调用方登记一条待发行，
 * 之后由 XXL-Job 扫描重试；超限置「失败」待人工，不再静默丢应收单。</p>
 */
public interface ISettlementOutboxService {

    /**
     * 登记一条待结算补偿（与调用方同事务，失败一起回滚）。
     *
     * @param orderId          订单id（必填）
     * @param transportOrderId 运单id（可空）
     */
    void publish(Long orderId, String transportOrderId);

    /**
     * 投递一次到期的待结算补偿。
     *
     * @return 统计：sent / failed / scanned
     */
    Map<String, Object> retryPending();
}
