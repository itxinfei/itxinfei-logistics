package com.itxinfei.logistics.DTO;

import lombok.Data;

/**
 * 网点库存变更事件条目（K1，《107》§SPEC-3.3，《110》§3.2 库存同步批量化）。
 *
 * <p>一条对应 OMS 待发箱 {@code oms_outlet_stock_outbox} 的一行事件；
 * {@code eventId} 是该行唯一键，auth 侧按它做 Redis 幂等，因此批次重投不会重复增减库存。</p>
 *
 * <p>跨服务契约对象：OMS 侧 {@code OutletStockOutboxServiceImpl.retryPending} 打包成列表，
 * 一次调用 auth 内部端点 {@code /internal/outlet/stock/batch}。</p>
 */
@Data
public class OutletStockChangeItemDTO {

    /** 事件ID（OMS 待发箱唯一键，幂等键，重投不变） */
    private String eventId;

    /** 网点ID（sys_org.id） */
    private Long orgId;

    /** 变化量：入库 +1 / 取件核销 -1 / 异常件退回 +1 */
    private Integer delta;
}
