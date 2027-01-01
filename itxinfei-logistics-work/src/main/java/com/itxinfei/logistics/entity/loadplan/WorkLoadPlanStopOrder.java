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
 * 停靠点装卸明细（FTL-01 整车多点装卸）：某停靠点上对某订单执行装货或卸货。
 *
 * <p>一行＝一个订单在一个停靠点的一次装卸动作；同一订单正常有两条记录（装点装、卸点卸），
 * 装点 seq 必须小于卸点 seq（由服务层校验）。件重体为空时服务层回落
 * {@code work_load_plan_order} 的计划量，保证停靠点汇总可直接用于现场点数。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_load_plan_stop_order")
public class WorkLoadPlanStopOrder implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 动作：装货 */
    public static final int ACTION_LOAD = 1;
    /** 动作：卸货 */
    public static final int ACTION_UNLOAD = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 配载方案ID work_load_plan.id */
    private Long planId;

    /** 停靠点ID work_load_plan_stop.id */
    private Long stopId;

    /** 订单ID oms_order.id */
    private Long orderId;

    /** 运单ID work_transport_order.id（可空） */
    private Long transportOrderId;

    /** 动作 1装货 2卸货 */
    private Integer action;

    /** 件数 */
    private Integer quantity;

    /** 重量 kg */
    private BigDecimal weight;

    /** 体积 m³ */
    private BigDecimal volume;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
