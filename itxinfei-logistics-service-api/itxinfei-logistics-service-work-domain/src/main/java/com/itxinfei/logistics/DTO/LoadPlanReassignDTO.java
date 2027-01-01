package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 配载改派入参（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>由调度侧（dispatch）编排后调用：备用车与备用司机由调度按线路/车型门禁选出，
 * work 只负责落库与状态门禁。允许「只换车不换人」（driverId 留空＝沿用方案现值）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "配载改派入参")
public class LoadPlanReassignDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "目标车辆ID（必填，且须与原车不同）", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long truckId;

    @Schema(description = "目标司机ID（选填；为空表示只换车、沿用方案现司机）")
    private Long driverId;

    @Schema(description = "改派原因码（必填，白名单：VEHICLE_FAULT 车辆故障 / DRIVER_OFFLINE 司机离线 / "
            + "CUSTOMER_REQUEST 客户诉求 / SCHEDULE_CONFLICT 计划冲突；与 oms 留痕枚举一致）",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String reasonEnum;

    @Schema(description = "改派原因补充说明（选填，自由文本，随留痕 detail 入库）")
    private String reason;
}
