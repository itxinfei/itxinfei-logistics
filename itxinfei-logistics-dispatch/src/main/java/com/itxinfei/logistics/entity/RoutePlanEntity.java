package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 人工排线 / 波次（disp_route_plan，FEAT-006）
 *
 * <p>一张排线即一波：调度把同区域多单排成一条线路并定顺序，整批指派给一辆车执行。
 * 状态机 1草稿 → 2已指派 → 3已取消；整批指派/撤回复用配载确认链路（见 IRoutePlanService）。</p>
 *
 * <p>主键雪花 Long；tenant_id 由 TenantLineInnerInterceptor 自动填充，实体不声明。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@TableName("disp_route_plan")
public class RoutePlanEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：草稿 */
    public static final int STATUS_DRAFT = 1;
    /** 状态：已指派 */
    public static final int STATUS_ASSIGNED = 2;
    /** 状态：已取消 */
    public static final int STATUS_CANCELLED = 3;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 排线编号（RP+yyyyMMddHHmmss+4位随机）
     */
    private String planNo;

    /**
     * 运输线路id（base_transport_line.id；空=按起始网点自动匹配）
     */
    private Long lineId;

    /**
     * 起始机构id（订单当前入库网点）
     */
    private Long startOrgId;

    /**
     * 目的机构id（线路终点）
     */
    private Long endOrgId;

    /**
     * 状态 1草稿 2已指派 3已取消
     */
    private Integer status;

    /**
     * 排线订单数
     */
    private Integer orderCount;

    /**
     * 预计总里程(km)；未匹配到线路时为空
     */
    private BigDecimal totalDistance;

    /**
     * 整批指派车辆id（base_truck.id；未指派为空）
     */
    private Long assignTruckId;

    /**
     * 整批指派时间
     */
    private Date assignTime;

    /**
     * 整批指派产出的配载方案id（work_load_plan.id；撤回时定位用）
     */
    private Long workPlanId;

    /**
     * 整批指派产出的运输任务id（task_transport.id；撤回时定位司机作业单用）
     */
    private Long workTaskId;

    /**
     * 备注
     */
    private String remark;

    /**
     * 创建人
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新人
     */
    private Long updateBy;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除 0：未删 1：已删
     */
    @TableLogic
    private Integer deleted;
}
