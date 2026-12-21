package com.itxinfei.logistics.service;

import java.util.Map;

/**
 * 网点库存待发箱服务（K1，《107》§SPEC-3.3；表 oms_outlet_stock_outbox）。
 *
 * <p>跨服务一致性口径：订单状态推进与网点库存变更无法同事务，故订单事务内先落本表
 * （与订单改动同生共死），再由补偿任务把事件投递到 auth 的 {@code /internal/outlet/stock}。
 * 投递幂等由 auth 按 eventId 保证，因此可以安全重投。</p>
 */
public interface IOutletStockOutboxService {

    /**
     * 登记一条库存变更事件（必须与业务改动在同一事务内调用）。
     *
     * @param orgId 网点ID（sys_org.id）
     * @param delta 变化量：入库 +1 / 取件核销 -1 / 退回 -1
     */
    void publish(Long orgId, Integer delta);

    /**
     * 投递所有到期未发送的事件（XXL-Job 触发）。
     *
     * @return 统计：sent / failed / pending 条数
     */
    Map<String, Object> retryPending();
}
