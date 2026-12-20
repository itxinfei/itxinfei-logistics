package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 费率卡明细（FEAT-004）
 *
 * <p>一张卡可含多条基础运费重量段（item_type=1）与多条附加费分项（item_type=2）：
 * 基础运费按「重量段命中 → 按票/按吨 × 折扣」计费；附加费按费用项配置的
 * 固定金额或运费比例计费，最终落 {@code oms_order_fee}。</p>
 */
@Data
@TableName("oms_rate_card_item")
public class RateCardItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 明细类型：基础运费（重量段） */
    public static final int TYPE_BASE = 1;
    /** 明细类型：附加费 */
    public static final int TYPE_FEE = 2;

    /** 计价方式：按票（一口价） */
    public static final int PRICE_TYPE_PER_WAYBILL = 1;
    /** 计价方式：按吨 */
    public static final int PRICE_TYPE_PER_TON = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 费率卡ID */
    private Long cardId;

    /** 明细类型：1基础运费 2附加费 */
    private Integer itemType;

    /** 展示顺序 */
    private Integer seq;

    // ---------- 基础运费（itemType=1） ----------

    /** 重量段下限 kg（含） */
    private BigDecimal weightMin;

    /** 重量段上限 kg（含，空=不封顶） */
    private BigDecimal weightMax;

    /** 计价方式：1按票 2按吨 */
    private Integer priceType;

    /** 单价（按票=元/票，按吨=元/吨） */
    private BigDecimal price;

    /** 折扣（0.9000=9折，1.0000=无折扣） */
    private BigDecimal discount;

    // ---------- 附加费（itemType=2） ----------

    /** 费用项编码（oms_fee_item.fee_code） */
    private String feeCode;

    /** 计费方式：1固定金额 2按运费比例 */
    private Integer calcType;

    /** 固定金额（元，calcType=1） */
    private BigDecimal fixedAmount;

    /** 运费比例（0.0500=5%，calcType=2） */
    private BigDecimal ratio;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
