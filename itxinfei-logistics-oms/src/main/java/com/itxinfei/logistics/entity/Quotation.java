package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 报价单（FEAT-003 报价单与协议价管理）
 *
 * <p>商务给货主出的一次报价：客户 + 线路/货物 + 重量段 + 计价方式 + 单价/折扣 + 有效期。
 * 报价单本身不参与计费，需经「转协议价」写入 {@code oms_price_agreement} 后，
 * 由 {@code OrderServiceImpl#calculateAmount} 的协议分支命中（FIN-1.1 口径）。</p>
 *
 * <p>状态机：1草稿 → 2已转协议（不可逆，agreementId 回写）；1草稿 → 3已作废。
 * 「过期自动失效」由协议的 effective_to + 匹配时按业务日期判定实现，报价单不再存独立过期状态。</p>
 */
@Data
@TableName("oms_quotation")
@Schema
public class Quotation implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：草稿（可编辑/可转协议/可作废） */
    public static final int STATUS_DRAFT = 1;
    /** 状态：已转协议（不可再转，agreementId 非空） */
    public static final int STATUS_CONVERTED = 2;
    /** 状态：已作废 */
    public static final int STATUS_VOID = 3;

    /** 计价方式与 PriceAgreement 保持一致：1按票 2按吨 3按方 */
    public static final int PRICE_TYPE_PER_WAYBILL = 1;
    public static final int PRICE_TYPE_PER_TON = 2;
    public static final int PRICE_TYPE_PER_CUBIC = 3;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 报价单号（展示用，同租户唯一） */
    private String quotationNo;

    /** 客户id（对齐 order.member_id / oms_price_agreement.member_id，散客 GUEST 不适用） */
    private String memberId;

    /** 客户名称（冗余自客户档案，仅用于列表与报表展示） */
    private String memberName;

    /** 线路id（空=不限） */
    private Long lineId;

    /** 货物类型id（空=不限） */
    private Long goodsTypeId;

    /** 计价方式：1按票 2按吨 3按方 */
    private Integer priceType;

    /** 重量段下限 kg（含；空=不限下限） */
    private BigDecimal weightMin;

    /** 重量段上限 kg（含；空=不封顶） */
    private BigDecimal weightMax;

    /** 单价（按票=元/票，按吨=元/吨，按方=元/方） */
    private BigDecimal price;

    /** 月结折扣（0.90=9折，1.00=无折扣） */
    private BigDecimal discount;

    /** 生效日期（含） */
    private LocalDate effectiveFrom;

    /** 失效日期（含，空=长期有效） */
    private LocalDate effectiveTo;

    /** 报价总额（明细合计，仅用于报价单打印/导出展示） */
    private BigDecimal totalAmount;

    /** 状态：1草稿 2已转协议 3已作废 */
    private Integer status;

    /** 转协议价后回写的协议ID */
    private Long agreementId;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    /** 报价明细（仅详情返回，非表字段） */
    @TableField(exist = false)
    private List<QuotationItem> items;
}
