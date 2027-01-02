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
 * 趟成本按订单分摊结果明细（C26 精细分摊引擎，《96》§SPEC-4）。
 *
 * <p>一次「按趟重算」共用一个 {@code batchNo}；重算时旧批次软删（deleted=1）后插入新批次，
 * 有效明细（deleted=0）对该趟每个订单至多一条。分摊源＝{@code work_task_cost} 趟成本合计，
 * 消费端＝{@code ProfitServiceImpl.orderProfit}。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Data
@TableName("work_cost_allocation")
public class WorkCostAllocation implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 策略：均摊（兜底） */
    public static final String STRATEGY_EQUAL = "EQUAL";
    /** 策略：人工比例 */
    public static final String STRATEGY_RATIO = "RATIO";
    /** 策略：里程 */
    public static final String STRATEGY_MILEAGE = "MILEAGE";
    /** 策略：时长 */
    public static final String STRATEGY_DURATION = "DURATION";
    /** 策略：重量 */
    public static final String STRATEGY_WEIGHT = "WEIGHT";
    /** 策略：体积 */
    public static final String STRATEGY_VOLUME = "VOLUME";
    /** 策略：件数（POD-07 零担拼车运费按件拆分复用同一套权重与尾差算法） */
    public static final String STRATEGY_QUANTITY = "QUANTITY";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 趟次ID work_task_transport.id */
    private Long taskTransportId;

    /** 运单ID work_transport_order.id（同订单多运单时取代表值，可空） */
    private Long transportOrderId;

    /** 订单ID（经运单反查，分摊粒度） */
    private Long orderId;

    /** 来源成本行ID；按趟汇总分摊时为空 */
    private Long taskCostId;

    /** 实际使用策略 EQUAL/RATIO/MILEAGE/DURATION/WEIGHT/VOLUME（降级后为 EQUAL） */
    private String strategy;

    /** 分摊比例 0~1 */
    private BigDecimal shareRatio;

    /** 分摊金额（元，末单/最大余数法吸收尾差，同趟合计精确等于趟成本） */
    private BigDecimal shareAmount;

    /** 本单权重原始值快照（里程 km / 时长 min / 重量 kg / 体积 m³） */
    private BigDecimal basisValue;

    /** 权重分母快照（趟合计） */
    private BigDecimal basisTotal;

    /** 是否因缺数据降级为 EQUAL：0 否 1 是 */
    private Integer degraded;

    /** 降级原因 */
    private String degradeReason;

    /** 重算批次号（同趟一次重算一致） */
    private String batchNo;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
