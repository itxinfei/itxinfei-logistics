package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 改派受影响任务视图（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>work 侧内部端点 {@code GET /load-plan/internal/reassign-tasks} 的出参：把「车辆/司机名下
 * 仍可改派的方案 + 其运输任务 + 货单」一次性给到 dispatch 编排层，避免 dispatch 多次 Feign 拼装。</p>
 *
 * <p>只包含方案状态在 DRAFT/CONFIRMED/LOADING、且运输任务处于 PENDING/PROCESSING/CONFIRM 的记录
 * （与 work 挂起口径同源）；SEALED 起不进本列表——货已离手，自动链路不该再碰。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "改派受影响任务视图")
public class ReassignTaskView implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "配载方案ID")
    private Long planId;

    @Schema(description = "运输任务ID")
    private Long taskId;

    @Schema(description = "运输线路ID（选备用车的装配键）")
    private Long transportLineId;

    @Schema(description = "车次ID（方案原车次）")
    private Long tripsId;

    @Schema(description = "原车型ID（优先同车型替换）")
    private Long truckTypeId;

    @Schema(description = "原车辆ID")
    private Long truckId;

    @Schema(description = "原司机ID")
    private Long driverId;

    @Schema(description = "起始机构ID（登记异常单用）")
    private Long startOrgId;

    @Schema(description = "目的机构ID")
    private Long endOrgId;

    @Schema(description = "方案状态：1待人工/2已确认/3装车中")
    private Integer planStatus;

    @Schema(description = "任务状态：1待执行/2进行中/3待确认")
    private Integer taskStatus;

    @Schema(description = "任务是否已被挂起（reassign_pending）")
    private Integer taskReassignPending;

    @Schema(description = "名下货单ID（oms 订单ID，转人工时按单登记异常单）")
    private List<Long> orderIds;
}
