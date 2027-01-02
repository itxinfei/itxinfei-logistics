package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 订单状态流转历史（《112》§3.2 末端节点 OUTLETS_WAREHOUSE 的数据源）。
 *
 * <p>oms_order 只存 status 现值，无法回答「这单几点进的村级仓」。本表由
 * {@code OrderServiceImpl.updateById} 在状态真正变化时落一行（唯一收口），
 * 之后全链路聚合器据此画出「网点入库」节点，也用于订单状态溯源与客诉取证。</p>
 *
 * <p>多租户：表含 tenant_id，由 oms 的 TenantLineInnerInterceptor 自动注入与过滤；
 * Job / MQ 线程无请求上下文时会回落 0，与其它 oms 表同口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@Data
@TableName("oms_order_status_history")
public class OrderStatusHistory implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 触发来源：统一在 OrderServiceImpl.updateById 埋点（首个版本唯一值） */
    public static final String SOURCE_UPDATE_BY_ID = "UPDATE_BY_ID";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID（拦截器注入） */
    private Long tenantId;

    /** 订单ID（oms_order.id） */
    private Long orderId;

    /** 变更前状态（OrderStatus.code；首态可能为空） */
    private Integer fromStatus;

    /** 变更后状态（OrderStatus.code） */
    private Integer toStatus;

    /** 状态变更时间（业务时间） */
    private LocalDateTime changeTime;

    /** 操作人（sys_user.id；暂无上下文时为空） */
    private Long operatorId;

    /** 触发来源标识 */
    private String source;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
