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
 * 承运商应付（《79》卡 D ①应付侧归集）
 *
 * <p>一行 = 一张干线运输任务（work_task_transport）对外协承运商的应付；
 * 由任务交付完成触发生成，幂等键 uk_tenant_tran(tenant_id, tran_order_id)。</p>
 *
 * <p>状态枚举沿用《07》§11.3：0待确认 → 1已确认 → 2已核销（单向，不回头）。</p>
 */
@Data
@TableName("oms_carrier_payable")
public class CarrierPayable implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待确认（任务完成自动生成后的落地态） */
    public static final int STATUS_PENDING = 0;
    /** 已确认（财务专员核对金额后确认） */
    public static final int STATUS_CONFIRMED = 1;
    /** 已核销（进入承运商对账单并完成核销） */
    public static final int STATUS_WRITTEN_OFF = 2;

    /** 金额口径：配置固定价（POD-06 费率卡未建前的过渡态） */
    public static final String PRICE_SOURCE_CONFIG_FIXED = "CONFIG_FIXED";
    /** 金额口径：协议价费率卡（POD-06 落地后启用） */
    public static final String PRICE_SOURCE_RATE_CARD = "RATE_CARD";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private String payableNo;

    /** 干线运输任务 id（work_task_transport.id） */
    private Long tranOrderId;

    /** 承运商 base_carrier.id */
    private Long carrierId;

    /** 承运车辆 base_truck.id，仅追溯用 */
    private Long truckId;

    /** 应付金额（元） */
    private BigDecimal amount;

    /** 金额口径，见 PRICE_SOURCE_* */
    private String priceSource;

    /** 0待确认 1已确认 2已核销 */
    private Integer status;

    /** 承运商对账单 id（卡 D④ 月结归集） */
    private Long billId;

    private Long confirmBy;
    private LocalDateTime confirmTime;
    private Long writeOffBy;
    private LocalDateTime writeOffTime;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
