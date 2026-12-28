package com.itxinfei.logistics.common.enums;

/**
 * 证照类型常量（CMP-01 唯一真源）。
 *
 * <p>{@code base_license_reminder.license_type} 的取值集合，同时是派车侧「换证在途」豁免判定的匹配键
 * （2026-12-26 拍板 Q-X40）。扫描侧（{@code XfLicenseReminderServiceImpl}）与装配侧
 * （{@code LoadCandidateAssembler}）必须共用本类，禁止各处再写字面量造成两套口径。</p>
 *
 * @author itxinfei
 * @since 2026-12-26
 */
public final class LicenseTypes {

    /** 来源：车辆 */
    public static final int SOURCE_VEHICLE = 1;

    /** 来源：司机 */
    public static final int SOURCE_DRIVER = 2;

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

    private LicenseTypes() {
    }
}
