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
 * 成本分摊策略与人工比例配置（C26，《96》§SPEC-4.3 {@code cost_share_config}）。
 *
 * <p>两种行：</p>
 * <ul>
 *   <li>策略头：{@code orderId} 为空，{@code taskTransportId} 非空＝趟级策略，为空＝租户默认策略；
 *       {@code strategy} 取 EQUAL/RATIO/MILEAGE/DURATION/WEIGHT/VOLUME。</li>
 *   <li>RATIO 明细：{@code orderId} 非空，{@code shareRatio} 为该趟该单人工比例，同趟合计应为 1。</li>
 * </ul>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Data
@TableName("cost_share_config")
public class CostShareConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 趟次ID；空＝租户默认策略头 */
    private Long taskTransportId;

    /** 策略 EQUAL/RATIO/MILEAGE/DURATION/WEIGHT/VOLUME */
    private String strategy;

    /** RATIO 明细目标订单；策略头行为空 */
    private Long orderId;

    /** RATIO 人工比例 0~1；同趟明细合计应为 1 */
    private BigDecimal shareRatio;

    /** 优先级（预留） */
    private Integer priority;

    /** 是否启用 0 否 1 是 */
    private Integer enabled;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
