package com.itxinfei.logistics.optimizer.engine;

import com.itxinfei.logistics.optimizer.api.dto.LoadOrderInput;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;

import java.util.Set;

/**
 * 归一化后的订单。单票订单默认原子分配，不允许在没有拆票授权时拆到多车。
 *
 * <p>P2-⑤ 货物混装约束：categoryCode 优先取 Input.categoryCode（调用方直接传了最严格者），
 * 否则 fallback 为 GENERAL（通配所有车辆）。goodsTypeIds 透传供下游 enrich。</p>
 */
public record PreparedLoadOrder(
        LoadOrderInput source,
        int priority
) {
    public String orderId() {
        return source.orderId();
    }

    public String transportOrderId() {
        return source.transportOrderId();
    }

    public int pieceCount() {
        return source.pieceCount();
    }

    public double weightKg() {
        return source.weightKg();
    }

    public double volumeM3() {
        return source.volumeM3();
    }

    /**
     * 预计到达时间（分钟）。null 表示未知，排序时归入最后，
     * 与 common 引擎的 {@code LoadCargoItem.estimatedArrivalTime} 语义等价。
     */
    public Integer estimatedArrivalMinutes() {
        return source.estimatedArrivalMinutes();
    }

    /**
     * P2-⑤ 货物类别。优先使用 Input.categoryCode（调用方已按最严格者填充），
     * null 或空白 fallback 为 GENERAL（通用货，通配所有车辆）。
     */
    public String categoryCode() {
        String c = source.categoryCode();
        if (c == null || c.isBlank()) return GoodsCategoryCode.GENERAL;
        return c;
    }

    /** P2-⑤ 订单涉及的货物类型 ID 集合，供后续 enrich 使用。 */
    public Set<String> goodsTypeIds() {
        return source.goodsTypeIds();
    }
}
