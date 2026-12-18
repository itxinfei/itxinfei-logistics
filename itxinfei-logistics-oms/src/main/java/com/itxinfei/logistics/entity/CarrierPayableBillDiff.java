package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 对账单差异行（FEAT-015）
 *
 * <p>对账单金额的调整留痕，金额可正可负：正数＝账单少算需补付，负数＝多算需扣回。
 * 满足《79》卡 D 「差异进差异表」要求，不直接改账单主表口径。</p>
 */
@Data
@TableName("oms_carrier_payable_bill_diff")
public class CarrierPayableBillDiff implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 原因：单价口径差异 */
    public static final String REASON_PRICE_DIFF = "PRICE_DIFF";
    /** 原因：应付未归集（事后补录，如任务完成后漏触发） */
    public static final String REASON_PAYABLE_MISSING = "PAYABLE_MISSING";
    /** 原因：理赔未结案扣款 */
    public static final String REASON_CLAIM_OPEN = "CLAIM_OPEN";
    /** 原因：其他（需在 remark 说明） */
    public static final String REASON_OTHER = "OTHER";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 对账单 id */
    private Long billId;

    /** 关联应付行 id（整单级调整可为空） */
    private Long payableId;

    /** 差异金额（元，可正可负） */
    private BigDecimal amount;

    /** 原因，见 REASON_* */
    private String reason;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
}
