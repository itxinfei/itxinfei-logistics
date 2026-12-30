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

    // ===== M3 智能路径重算（《113》）=====
    // 口径：本项目干线路线的载体是 line_id（机构到机构的 base_transport_line），不存轨迹点串，
    // 因此「重算」= 同一对起终点机构下重选一条更优直达线路，而不是几何投影裁剪剩余路径。
    // 版本化沿用 disp_cache_line 的 version/is_current 思路，但落在排线表上：
    // 新方案先写 pending_*（待调度确认），确认/超时后才切 line_id 并递增 route_version。

    /**
     * 当前生效路线版本号（初始 1；每次重算生效 +1）
     */
    private Integer routeVersion;

    /**
     * 最近一次重算生效时间
     */
    private Date recalculatedAt;

    /**
     * 最近一次重算触发原因：DEVIATE_ROUTE / ETA_DEVIATION / MANUAL
     */
    private String recalculateReason;

    /**
     * 累计重算次数（含被驳回的建议，用于频次观测）
     */
    private Integer recalculateCount;

    /**
     * 待确认的新线路id（base_transport_line.id；空=当前无待确认建议）
     */
    private Long pendingLineId;

    /**
     * 待确认的新线路里程(km)
     */
    private BigDecimal pendingDistance;

    /**
     * 待确认的新线路预计时长(分钟)
     */
    private Integer pendingEstimatedTime;

    /**
     * 待确认的触发原因：DEVIATE_ROUTE / ETA_DEVIATION / MANUAL
     */
    private String pendingReason;

    /**
     * 建议产生时间（调度确认窗口起点，默认 3 分钟内可驳回）
     */
    private Date pendingTime;

    /**
     * 重算状态：0=无 1=待调度确认 2=已生效 3=已驳回
     */
    private Integer recalcStatus;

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
