package com.itxinfei.logistics.service.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 费率卡计费结果（FEAT-004）
 *
 * <p>基础运费写入 {@code order.amount}；附加费分项由调用方落 {@code oms_order_fee}
 * （source=1 自动），金额均为元、保留 2 位。</p>
 */
@Data
public class RateCardPriceResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 命中的费率卡ID */
    private Long cardId;

    /** 命中的费率卡编号（写 rule_version=CARD:{cardNo}，账单可追溯） */
    private String cardNo;

    /** 基础运费（元） */
    private BigDecimal amount;

    /** 附加费分项 */
    private List<FeeAmount> fees = new ArrayList<>();

    /**
     * 附加费分项金额
     */
    @Data
    public static class FeeAmount implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 费用项编码 */
        private String feeCode;

        /** 费用项名称快照 */
        private String feeName;

        /** 金额（元） */
        private BigDecimal amount;

        /** 计算依据（如：运费350×燃油5%=17.50 / 固定金额 20.00 元） */
        private String calcBasis;
    }
}
