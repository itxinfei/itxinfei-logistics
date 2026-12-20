package com.itxinfei.logistics.DTO;

import lombok.Data;

/**
 * 车次-车辆-司机组合（调度内部模型）
 *
 * <p>tripsId/truckId 为 itxinfei-logistics-base String 边界；driverId 已 Long 化（itxinfei-logistics-auth 用户ID）。</p>
 */
@Data
public class TripsTruckDriverDTO {
    private String tripsId;
    private String truckId;
    private Long driverId;
    /** FEAT-007：承运商 ID（外协车才有，null=自有车队；用于任务落 carrier_id 打通应付结算） */
    private Long carrierId;

    public TripsTruckDriverDTO(String tripsId, String truckId, Long driverId) {
        this(tripsId, truckId, driverId, null);
    }

    public TripsTruckDriverDTO(String tripsId, String truckId, Long driverId, Long carrierId) {
        this.tripsId = tripsId;
        this.truckId = truckId;
        this.driverId = driverId;
        this.carrierId = carrierId;
    }
}
