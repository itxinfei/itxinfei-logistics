package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.Date;

/**
 * 人工排线明细 / 执行顺序（disp_route_plan_order，FEAT-006）
 *
 * <p>seq 是同一 plan 内从 1 递增的执行顺序：装车按此序装、派送按此序送；
 * 司机端任务列表按 seq 升序展示（批3）。</p>
 *
 * <p>order_id 落 BIGINT，order_no 冗余订单号字符串快照（与 oms 协议一致）；
 * tenant_id 由 TenantLineInnerInterceptor 自动填充，实体不声明。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@TableName("disp_route_plan_order")
public class RoutePlanOrderEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 排线id（disp_route_plan.id）
     */
    private Long planId;

    /**
     * 执行顺序（从1开始，同plan唯一）
     */
    private Integer seq;

    /**
     * 订单id（oms_order.id）
     */
    private Long orderId;

    /**
     * 订单号快照（oms_order.id 字符串）
     */
    private String orderNo;

    /**
     * 收件人（展示用）
     */
    private String receiverName;

    /**
     * 收件地址（展示用）
     */
    private String receiverAddress;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 逻辑删除 0：未删 1：已删
     */
    @TableLogic
    private Integer deleted;
}
