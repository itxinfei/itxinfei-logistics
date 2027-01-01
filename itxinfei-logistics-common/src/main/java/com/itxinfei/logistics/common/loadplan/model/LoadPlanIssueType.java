package com.itxinfei.logistics.common.loadplan.model;

/**
 * 配载异常原因码（《07-数据字典与枚举口径》§15.6）
 *
 * <p>与调度侧人工提示一一对应；新增原因码须同步《07-数据字典与枚举口径》§15.6 表格，禁止前端自造。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public enum LoadPlanIssueType {

    /**
     * 货物件数/重量/体积缺失
     */
    MISSING_CARGO_MEASURE("补录货量后重新配载"),

    /**
     * 超重
     */
    OVERLOAD_WEIGHT("换大车或拆车"),

    /**
     * 超容
     */
    OVERLOAD_VOLUME("换大车或拆车"),

    /**
     * 单票超过任何车辆
     */
    OVERSIZE_SINGLE_ORDER("人工安排整车/异形车"),

    /**
     * 车辆停用（档案禁用）
     */
    TRUCK_DISABLED("更换车辆"),

    /**
     * 车辆故障中（CAP-02 / C14b：base_truck.fault=1）
     */
    TRUCK_FAULT("维修完成后恢复或更换车辆"),

    /**
     * GPS 离线
     */
    OFFLINE_TRUCK("检查设备或更换车辆"),

    /**
     * 无可用司机（账号不可用）
     */
    DRIVER_UNAVAILABLE("调整司机排班"),

    /**
     * 司机离岗（CAP-02 / C14b：base_truck_driver.duty_status=0，人今天不当班）
     */
    DRIVER_OFF_DUTY("司机离岗中，调整排班或改派"),

    /**
     * 车辆已有未完成任务/本批次预留
     */
    TRUCK_OCCUPIED("更换车辆或调整发车时间"),

    /**
     * 证照已过期（行驶证/检验/强制报废/道路运输证/驾驶证/从业资格证任一过期，CMP-02）
     */
    LICENSE_EXPIRED("证件过期，禁止派单"),

    /**
     * 车次未绑定车辆/司机
     */
    NO_TRIP_BINDING("维护车次资源"),

    /**
     * 距发车时间不足
     */
    DEPARTURE_TOO_SOON("更换车次或人工加急"),

    /**
     * 无可行车辆
     */
    NO_FEASIBLE_VEHICLE("待人工配载");

    private final String guidance;

    LoadPlanIssueType(String guidance) {
        this.guidance = guidance;
    }

    public String getGuidance() {
        return guidance;
    }
}
