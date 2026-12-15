package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 应急处置登记入参（《79》卡 H-7 / MON-01，FR-91/95）
 *
 * <p>由管理端调度工作台发起：选中"突发车辆"后带出任务/车牌/司机/定位，
 * 再让调度选异常类型、写情况描述。<b>货物清单不由前端传</b>——
 * 由服务端按 orderIds 从 oms_order_cargo 现取并做快照，
 * 避免前端漏传/篡改成"对不上账"的清单。</p>
 */
@Data
@Schema(description = "应急处置登记入参")
public class EmergencyDisposalCreateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关联运输任务ID（可空） */
    @Schema(description = "关联运输任务ID")
    private Long transportTaskId;

    /** 关联运单ID集合（用于取货物清单快照） */
    @Schema(description = "关联运单ID集合")
    private List<Long> transportOrderIds;

    /** 车辆ID */
    @Schema(description = "车辆ID")
    private Long truckId;

    /** 车牌号（快照，前端带出即可） */
    @Schema(description = "车牌号")
    private String truckPlate;

    /** 司机ID（可空） */
    @Schema(description = "司机ID")
    private Long driverId;

    /** 司机姓名（可空） */
    @Schema(description = "司机姓名")
    private String driverName;

    /** 突发定位经度（BD09，可空：定位失败时只填位置描述） */
    @Schema(description = "突发定位经度（BD09）")
    private BigDecimal longitude;

    /** 突发定位纬度（BD09，可空） */
    @Schema(description = "突发定位纬度（BD09）")
    private BigDecimal latitude;

    /** 位置描述（如"G4 京港澳高速 K1234 附近"） */
    @Schema(description = "位置描述")
    private String locationDesc;

    /** 异常类型：BREAKDOWN / ACCIDENT / CARGO_DAMAGE / CARGO_LOST / OTHER */
    @Schema(description = "异常类型")
    private String emergencyType;

    /** 情况描述（必填） */
    @Schema(description = "情况描述")
    private String description;

    /** 操作人ID（BFF 从登录态取，前端传的值不被采信） */
    @Schema(description = "操作人ID")
    private Long operatorId;

    /** 操作人姓名 */
    @Schema(description = "操作人姓名")
    private String operatorName;
}
