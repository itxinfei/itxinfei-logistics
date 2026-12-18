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
 * 承运商对账单（月结，FEAT-015）
 *
 * <p>一张 = 一个承运商一个自然月的应付归集，归集范围为该月 {@code status=已确认} 且
 * {@code bill_id IS NULL} 的 {@link CarrierPayable} 行；生成时把 bill_id 回写到这些行，
 * 后续重复生成不再纳入。</p>
 *
 * <p>总额口径：{@code total_amount = Σ归集应付金额 + Σ差异行金额}（差异可正可负，
 * 用于单价口径调整、补录未归集应付等）。幂等键 uk_tenant_carrier_period。</p>
 */
@Data
@TableName("oms_carrier_payable_bill")
public class CarrierPayableBill implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待确认（生成后落地态） */
    public static final int STATUS_PENDING = 0;
    /** 已确认（财务核对无误） */
    public static final int STATUS_CONFIRMED = 1;
    /** 已付款（关联付款单完成线下打款登记） */
    public static final int STATUS_PAID = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 对账单号（PB+雪花） */
    private String billNo;

    /** 承运商 base_carrier.id */
    private Long carrierId;

    /** 账期 yyyy-MM（归月依据为应付行 create_time，即运输任务交付月＝成本发生月） */
    private String periodMonth;

    /** 账单总额（元）＝Σ归集应付金额＋Σ差异行金额 */
    private BigDecimal totalAmount;

    /** 差异合计（冗余，便于列表展示） */
    private BigDecimal diffAmount;

    /** 0待确认 1已确认 2已付款 */
    private Integer status;

    private Long confirmBy;
    private LocalDateTime confirmTime;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
