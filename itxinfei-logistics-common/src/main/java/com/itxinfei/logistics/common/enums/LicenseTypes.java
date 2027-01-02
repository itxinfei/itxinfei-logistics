package com.itxinfei.logistics.common.enums;

/**
 * 证照类型常量（CMP-01 唯一真源）。
 *
 * <p>{@code base_license_reminder.license_type} 的取值集合，同时是派车侧「换证在途」豁免判定的匹配键
 * （2026-12-26 拍板 Q-X40）。扫描侧（{@code XfLicenseReminderServiceImpl}）与装配侧
 * （{@code LoadCandidateAssembler}）必须共用本类，禁止各处再写字面量造成两套口径。</p>
 *
 * <p>来源 3/4（维保、保险，CMP-03）只做到期提醒与登记新到期日，<b>不参与</b>派车换证在途豁免：
 * 豁免口径仍只有来源 1/2 的 6 类证照。来源 5（承运商道路运输许可证，CAP-01）同属只提醒不豁免。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
public final class LicenseTypes {

    /** 来源：车辆 */
    public static final int SOURCE_VEHICLE = 1;

    /** 来源：司机 */
    public static final int SOURCE_DRIVER = 2;

    /** 来源：车辆维保（CMP-03，来自 base_truck_maintenance.type=1 的下次保养日） */
    public static final int SOURCE_MAINTENANCE = 3;

    /** 来源：车辆保险（CMP-03，来自 base_truck_maintenance.type=2 的保险到期日） */
    public static final int SOURCE_INSURANCE = 4;

    /** 来源：承运商（CAP-01，来自 base_carrier.license_expiry 道路运输许可证有效期） */
    public static final int SOURCE_CARRIER = 5;

    /** 行驶证（车辆） */
    public static final String VEHICLE_LICENSE = "行驶证";

    /** 检验有效期（车辆） */
    public static final String INSPECTION_VALIDITY = "检验有效期";

    /** 强制报废（车辆） */
    public static final String MANDATORY_SCRAP = "强制报废";

    /** 道路运输证（车辆） */
    public static final String TRANSPORT_CERTIFICATE = "道路运输证";

    /** 驾驶证（司机） */
    public static final String DRIVER_LICENSE = "驾驶证";

    /** 从业资格证（司机） */
    public static final String QUALIFICATION_CERTIFICATE = "从业资格证";

    /** 维保到期（车辆，CMP-03） */
    public static final String MAINTENANCE_DUE = "维保到期";

    /** 保险到期（车辆，CMP-03） */
    public static final String INSURANCE_DUE = "保险到期";

    /** 道路运输许可证（承运商，CAP-01） */
    public static final String CARRIER_LICENSE = "道路运输许可证";

    private LicenseTypes() {
    }
}
