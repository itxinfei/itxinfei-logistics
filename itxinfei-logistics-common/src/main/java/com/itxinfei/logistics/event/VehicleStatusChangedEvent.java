package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 车辆状态变更事件（《85》批 15/16 · CAP-02 车辆司机状态联动）
 *
 * <p>触发时机：车管端标记故障 / 解除故障、启用 / 停用车辆。发布方 itxinfei-logistics-base
 * （TruckController 的状态变更端点），消费方 dispatch（自动改派编排）与 work（批量挂起标志）。</p>
 *
 * <p>事件标识：VEHICLE_STATUS_CHANGED，routingKey 同名。changeType 取值见各常量。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class VehicleStatusChangedEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /** 标记故障（需改派/停驶） */
    public static final String FAULT_MARK = "FAULT_MARK";

    /** 解除故障（可恢复调度） */
    public static final String FAULT_CLEAR = "FAULT_CLEAR";

    /** 停用（不可再派单） */
    public static final String DISABLED = "DISABLED";

    /** 启用（恢复可派单） */
    public static final String ENABLED = "ENABLED";

    /**
     * 车辆ID
     */
    private Long truckId;

    /**
     * 状态变更类型：FAULT_MARK / FAULT_CLEAR / DISABLED / ENABLED
     */
    private String changeType;

    /**
     * 变更原因（自由文本，落 pause_reason 时截断到列宽）
     */
    private String reason;

    /**
     * 操作人ID（选填，留痕用）
     */
    private Long operatorId;

    public VehicleStatusChangedEvent() {
        super("VEHICLE_STATUS_CHANGED");
    }

    public VehicleStatusChangedEvent(Long truckId, String changeType, String reason, Long operatorId) {
        super("VEHICLE_STATUS_CHANGED");
        this.truckId = truckId;
        this.changeType = changeType;
        this.reason = reason;
        this.operatorId = operatorId;
    }

    /**
     * 是否需要触发改派/挂起：故障标记或停用。
     */
    public boolean isNeedReassign() {
        return FAULT_MARK.equals(changeType) || DISABLED.equals(changeType);
    }

    /**
     * 是否为恢复类变更（解除故障/启用）。
     */
    public boolean isResume() {
        return FAULT_CLEAR.equals(changeType) || ENABLED.equals(changeType);
    }
}
