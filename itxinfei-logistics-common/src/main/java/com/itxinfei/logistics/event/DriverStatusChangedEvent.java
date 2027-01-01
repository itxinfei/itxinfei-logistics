package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 司机状态变更事件（《85》批 15/16 · CAP-02 车辆司机状态联动）
 *
 * <p>触发时机：司机端上下班打卡、或车管端停用/启用司机。发布方 itxinfei-logistics-base
 * （DriverController 的状态变更端点）。</p>
 *
 * <p>事件标识：DRIVER_STATUS_CHANGED，routingKey 同名。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DriverStatusChangedEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /** 下班/离线（当前任务需改派） */
    public static final String OFF_DUTY = "OFF_DUTY";

    /** 上班/在线（可恢复派单） */
    public static final String ON_DUTY = "ON_DUTY";

    /** 停用（不可再派单） */
    public static final String DISABLED = "DISABLED";

    /** 启用（恢复可派单） */
    public static final String ENABLED = "ENABLED";

    /**
     * 司机ID
     */
    private Long driverId;

    /**
     * 当前绑定车辆ID（选填：发布方从司机档案取，便于 work 直接定位任务；缺失时按作业单反查）
     */
    private Long truckId;

    /**
     * 状态变更类型：OFF_DUTY / ON_DUTY / DISABLED / ENABLED
     */
    private String changeType;

    /**
     * 变更原因（自由文本）
     */
    private String reason;

    /**
     * 操作人ID（选填，留痕用）
     */
    private Long operatorId;

    public DriverStatusChangedEvent() {
        super("DRIVER_STATUS_CHANGED");
    }

    public DriverStatusChangedEvent(Long driverId, Long truckId, String changeType,
                                    String reason, Long operatorId) {
        super("DRIVER_STATUS_CHANGED");
        this.driverId = driverId;
        this.truckId = truckId;
        this.changeType = changeType;
        this.reason = reason;
        this.operatorId = operatorId;
    }

    /**
     * 是否需要触发改派/挂起：下班或停用。
     */
    public boolean isNeedReassign() {
        return OFF_DUTY.equals(changeType) || DISABLED.equals(changeType);
    }

    /**
     * 是否为恢复类变更（上班/启用）。
     */
    public boolean isResume() {
        return ON_DUTY.equals(changeType) || ENABLED.equals(changeType);
    }
}
