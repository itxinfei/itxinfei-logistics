package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 报价单明细行（FEAT-003）
 *
 * <p>只用于报价单/导出件的展示与合计，<b>不参与计费</b>——计费唯一口径是
 * {@code oms_price_agreement}（由报价单「转协议价」写入）。这样避免出现
 * 「明细价」与「协议价」两套并行口径对同一单各算一套的问题。</p>
 */
@Data
@TableName("oms_quotation_item")
@Schema
public class QuotationItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 费用项类型：1基础运费 2保价费 3上楼/搬运费 4其他固定费用 */
    public static final int FEE_TYPE_FREIGHT = 1;
    public static final int FEE_TYPE_INSURANCE = 2;
    public static final int FEE_TYPE_HANDLING = 3;
    public static final int FEE_TYPE_OTHER = 4;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 报价单id */
    private Long quotationId;

    /** 费用项名称（如：基础运费/保价费/上楼费） */
    private String itemName;

    /** 费用项类型：1基础运费 2保价费 3上楼搬运 4其他 */
    private Integer feeType;

    /** 金额（元；明细展示口径，不含协议折扣计算过程） */
    private BigDecimal amount;

    /** 行序号（打印排序，从 1 开始） */
    private Integer sortNo;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer deleted;
}
