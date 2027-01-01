package com.itxinfei.logistics.entity.loadplan;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 配载方案运费按订单分摊结果明细（POD-07 零担拼车按件/按重拆分运费）。
 *
 * <p>背景：客户运费原按订单独立计价（{@code oms_freight_detail} 逐单一条），拼车组整体一口价
 * 场景没有拆分载体。本表把「一个配载方案（＝一辆车/一趟的拼车组）的整车运费总额」按订单
 * 的件数 / 重量 / 体积权重拆到 {@code work_load_plan_order} 的每个订单上。</p>
 *
 * <p>一次「重算」共用一个 {@code batchNo}；重算时旧批次软删（deleted=1）后插入新批次，
 * 有效明细（deleted=0）对该方案每个订单至多一条。金额拆分沿用 C26 同款最大余数法，
 * 保证 Σ{@code shareAmount} 与 {@code totalFreight} 分毫不差。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_load_plan_freight")
public class WorkLoadPlanFreight implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 策略：按件数 */
    public static final String STRATEGY_QUANTITY = "QUANTITY";
    /** 策略：按重量 */
    public static final String STRATEGY_WEIGHT = "WEIGHT";
    /** 策略：按体积 */
    public static final String STRATEGY_VOLUME = "VOLUME";
    /** 策略：均摊（兜底） */
    public static final String STRATEGY_EQUAL = "EQUAL";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 配载方案ID work_load_plan.id（拼车组） */
    private Long planId;

    /** 运单ID work_transport_order.id（可空） */
    private Long transportOrderId;

    /** 订单ID oms_order.id（分摊粒度） */
    private Long orderId;

    /** 实际使用策略 QUANTITY/WEIGHT/VOLUME/EQUAL（降级后为 EQUAL） */
    private String strategy;

    /** 分摊比例 0~1 */
    private BigDecimal shareRatio;

    /** 分摊运费（元，最大余数法吸收尾差，同方案合计精确等于整车运费） */
    private BigDecimal shareAmount;

    /** 本单权重原始值快照（件数 / 重量 kg / 体积 m³） */
    private BigDecimal basisValue;

    /** 权重分母快照（方案合计） */
    private BigDecimal basisTotal;

    /** 整车运费总额快照（元） */
    private BigDecimal totalFreight;

    /** 是否因缺数据降级为 EQUAL：0 否 1 是 */
    private Integer degraded;

    /** 降级原因 */
    private String degradeReason;

    /** 重算批次号（同方案一次重算一致） */
    private String batchNo;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删（重算软删旧批次） */
    @TableLogic
    private Integer deleted;
}
