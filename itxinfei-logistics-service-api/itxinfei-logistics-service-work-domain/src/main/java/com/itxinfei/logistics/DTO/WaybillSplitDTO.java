package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 运单拆件入参（ORD-05，《82》§PRD-4.2：POST /api/manager/transport-order/{id}/split）。
 *
 * <p>一张待调度运单拆成 N 张子运单：每张子单落件数/重量，子单合计须与订单申报值一致
 * （校验模式由 {@code waybill.split.quantity.check} 控制）。</p>
 */
@Data
public class WaybillSplitDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 拆件原因（默认必填，受 {@code waybill.split.reason.required} 控制）
     */
    private String reason;

    /**
     * 子单明细（至少 2 张，最多 {@code waybill.split.max.children} 张）
     */
    private List<SplitChild> children;

    /**
     * 子单明细项
     */
    @Data
    public static class SplitChild implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * 子单件数
         */
        private Integer quantity;

        /**
         * 子单重量（kg）
         */
        private BigDecimal weight;
    }
}
