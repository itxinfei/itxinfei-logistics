package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 容量与装载率计算（《77》§5.2 / §5.5）
 *
 * <p>纯函数、无状态，全部可被单元测试直接断言。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public final class LoadCapacityCalculator {

    private LoadCapacityCalculator() {
    }

    /**
     * 有效可装重量 = 准载重量 × 重量安全系数；准载为空时返回 0（视为不可装）
     */
    public static BigDecimal effectiveWeight(LoadVehicleCandidate vehicle, LoadPlanRuleConfig config) {
        if (vehicle.getAllowableLoad() == null) {
            return BigDecimal.ZERO;
        }
        return vehicle.getAllowableLoad().multiply(config.getWeightSafetyFactor());
    }

    /**
     * 有效可装体积 = 准载体积 × 体积填充系数；准载为空时返回 0（视为不可装）
     */
    public static BigDecimal effectiveVolume(LoadVehicleCandidate vehicle, LoadPlanRuleConfig config) {
        if (vehicle.getAllowableVolume() == null) {
            return BigDecimal.ZERO;
        }
        return vehicle.getAllowableVolume().multiply(config.getVolumeFillFactor());
    }

    /**
     * 单车能否装下该货量项（硬约束，不含资格判定）
     *
     * <p>P2-⑤ 新增货物类别混装检查：车辆 {@code allowedCategories} 为空时跳过；
     * 货物类别为 GENERAL 或 null 视为通用货、所有车都能装；
     * 特殊类别（REFRIGERATED/HAZARDOUS/FRESH/FRAGILE）必须在车辆 allowedCategories 里。</p>
     */
    public static boolean canFitItem(LoadVehicleCandidate vehicle, LoadCargoItem item, LoadPlanRuleConfig config) {
        if (effectiveWeight(vehicle, config).compareTo(item.getWeight()) < 0
                || effectiveVolume(vehicle, config).compareTo(item.getVolume()) < 0) {
            return false;
        }
        // P2-⑤ 货物类别混装检查
        if (!isCategoryAllowed(vehicle, item)) {
            return false;
        }
        return true;
    }

    /**
     * 货物类别是否被车辆允许（委托 {@link com.itxinfei.logistics.common.loadplan.constant.CategoryRule} 真源）。
     *
     * @see com.itxinfei.logistics.common.loadplan.constant.CategoryRule#isAllowed
     */
    public static boolean isCategoryAllowed(LoadVehicleCandidate vehicle, LoadCargoItem item) {
        return com.itxinfei.logistics.common.loadplan.constant.CategoryRule.isAllowed(
                vehicle.getAllowedCategories(), item.getCategoryCode());
    }

    /**
     * 车辆维度资格检查，返回首个不合格原因（《77》§5.2 硬约束 3~8）
     */
    public static Optional<LoadPlanIssueType> checkVehicleEligibility(LoadVehicleCandidate vehicle,
                                                                     LocalDateTime now,
                                                                     LoadPlanRuleConfig config) {
        if (vehicle.getTruckId() == null) {
            return Optional.of(LoadPlanIssueType.NO_TRIP_BINDING);
        }
        if (vehicle.getTruckStatus() == null || vehicle.getTruckStatus() != 1) {
            return Optional.of(LoadPlanIssueType.TRUCK_DISABLED);
        }
        // CAP-02 / C14b：故障车禁派（fault=1）；null=未登记不拦截，与证照缺失同一口径
        if (vehicle.getFault() != null && vehicle.getFault() == 1) {
            return Optional.of(LoadPlanIssueType.TRUCK_FAULT);
        }
        if (vehicle.getOnlineStatus() == null || vehicle.getOnlineStatus() != 1) {
            return Optional.of(LoadPlanIssueType.OFFLINE_TRUCK);
        }
        if (vehicle.getDriverId() == null || vehicle.getDriverStatus() == null || vehicle.getDriverStatus() != 1) {
            return Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE);
        }
        // CAP-02 / C14b：司机离岗禁派（duty_status=0）；与「账号不可用」是两个维度
        if (vehicle.getDutyStatus() != null && vehicle.getDutyStatus() == 0) {
            return Optional.of(LoadPlanIssueType.DRIVER_OFF_DUTY);
        }
        if (Boolean.TRUE.equals(vehicle.getOccupied())) {
            return Optional.of(LoadPlanIssueType.TRUCK_OCCUPIED);
        }
        if (isAnyLicenseExpired(vehicle, now.toLocalDate())) {
            return Optional.of(LoadPlanIssueType.LICENSE_EXPIRED);
        }
        if (vehicle.getDepartureTime() == null) {
            return Optional.of(LoadPlanIssueType.NO_TRIP_BINDING);
        }
        long leadMinutes = java.time.Duration.between(now, vehicle.getDepartureTime()).toMinutes();
        if (leadMinutes < config.getMinDepartureLeadMinutes()) {
            return Optional.of(LoadPlanIssueType.DEPARTURE_TOO_SOON);
        }
        return Optional.empty();
    }

    /**
     * 证照是否已过期：任一权威到期日<strong>不晚于今日</strong>即为过期（CMP-02 禁派口径）。
     *
     * <p>2026-12-26 拍板 Q-X37：口径由「早于今日」收紧为「当日即过期」，与扫描侧
     * {@link com.itxinfei.logistics.common.license.LicenseDueCalculator#levelOf} 的 {@code d≤0 → EXPIRED} 对齐，
     * 避免「提醒侧判过期、派车侧仍放行」的两套口径。</p>
     *
     * <p>未登记（null）的证照不参与判定，避免历史数据缺失把全部车辆误判为禁派。</p>
     *
     * <p>📌 2026-12-26 拍板 Q-X40（换证在途）：证照类型命中
     * {@link LoadVehicleCandidate#getRenewingLicenseTypes()} 且<strong>原到期日尚未过去</strong>时豁免该项，
     * 只保留临期/超期提醒、不禁派；一旦超过原到期日仍未补录新证，该项回退按过期处理、恢复禁派。
     * 豁免只作用于车辆/司机证照，外协承运商许可证（carrierLicenseExpiry）不参与。</p>
     *
     * @param vehicle 候选车辆
     * @param today   基准日期（由调用方传入）
     * @return 存在已过期证照返回 true
     */
    public static boolean isAnyLicenseExpired(LoadVehicleCandidate vehicle, LocalDate today) {
        if (today == null) {
            return false;
        }
        Set<String> renewing = vehicle.getRenewingLicenseTypes() == null
                ? Set.of() : vehicle.getRenewingLicenseTypes();
        for (LicenseDue due : licenseDues(vehicle)) {
            if (due.date() == null) {
                continue;
            }
            // 在途豁免只在「原到期日尚未过去」时生效（含到期当日）；
            // 一旦 today 超过原到期日仍未补录新证 → 不豁免，按过期禁派（Q-X40）
            if (due.type() != null && renewing.contains(due.type()) && !due.date().isBefore(today)) {
                continue;
            }
            if (!due.date().isAfter(today)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 人工确认（confirm）禁派闸口：<strong>只判「禁派/不可用」类硬项</strong>（Q-X43 拍板，2026-12-26）。
     *
     * <p>与 {@link #checkVehicleEligibility} 的差异：本方法服务于人工调度确认场景，
     * <b>不校验</b>「无车次绑定 / 无发车时间 / 距发车不足最短提前量」——后两项属自动装配的配载优化规则，
     * 而人工确认恰恰常用于临近发车的临场决策，照搬会把正常业务拦死（用户拍板选①：拦五项、不拦配载优化项）。</p>
     *
     * <p>判定顺序与自动装配保持一致：车辆停用 → 车辆故障 → 车辆离线 → 司机不可用 → 司机离岗 → 车辆被占用 → 证件过期。
     * 证件过期复用 {@link #isAnyLicenseExpired}（Q-X37「当日即过期」），保证全站同一口径。</p>
     *
     * @param vehicle 候选车辆（由调用方反查车/司机/证照后组装）
     * @param now     当前时间（决定证件基准日）
     * @return 首个禁派原因；无则 empty
     */
    public static Optional<LoadPlanIssueType> checkManualConfirmBan(LoadVehicleCandidate vehicle,
                                                                    LocalDateTime now) {
        if (vehicle.getTruckStatus() == null || vehicle.getTruckStatus() != 1) {
            return Optional.of(LoadPlanIssueType.TRUCK_DISABLED);
        }
        // CAP-02 / C14b：故障车禁派口径与自动装配完全一致（两处同口径，勿只改一处）
        if (vehicle.getFault() != null && vehicle.getFault() == 1) {
            return Optional.of(LoadPlanIssueType.TRUCK_FAULT);
        }
        if (vehicle.getOnlineStatus() == null || vehicle.getOnlineStatus() != 1) {
            return Optional.of(LoadPlanIssueType.OFFLINE_TRUCK);
        }
        if (vehicle.getDriverId() == null || vehicle.getDriverStatus() == null
                || vehicle.getDriverStatus() != 1) {
            return Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE);
        }
        // CAP-02 / C14b：司机离岗禁派（duty_status=0），与自动装配同口径
        if (vehicle.getDutyStatus() != null && vehicle.getDutyStatus() == 0) {
            return Optional.of(LoadPlanIssueType.DRIVER_OFF_DUTY);
        }
        if (Boolean.TRUE.equals(vehicle.getOccupied())) {
            return Optional.of(LoadPlanIssueType.TRUCK_OCCUPIED);
        }
        if (now != null && isAnyLicenseExpired(vehicle, now.toLocalDate())) {
            return Optional.of(LoadPlanIssueType.LICENSE_EXPIRED);
        }
        return Optional.empty();
    }

    /**
     * 已登记证照的（类型, 到期日）清单；未登记（null）的条目由调用方跳过。
     *
     * <p>类型取 {@link LicenseTypes} 常量，供 Q-X40「换证在途」按类型豁免匹配；
     * 外协承运商许可证无提醒来源（{@code base_license_reminder} 只覆盖车辆/司机证照），
     * 类型记为 {@code null}、不参与在途豁免，但仍计入过期禁派（FEAT-007 / CMP-02）。</p>
     */
    private static List<LicenseDue> licenseDues(LoadVehicleCandidate vehicle) {
        return List.of(
                new LicenseDue(LicenseTypes.VEHICLE_LICENSE, vehicle.getValidityPeriod()),
                new LicenseDue(LicenseTypes.INSPECTION_VALIDITY, vehicle.getExpirationDate()),
                new LicenseDue(LicenseTypes.MANDATORY_SCRAP, vehicle.getMandatoryScrap()),
                new LicenseDue(LicenseTypes.TRANSPORT_CERTIFICATE, vehicle.getTransportCertificateValidUntil()),
                new LicenseDue(LicenseTypes.DRIVER_LICENSE, vehicle.getLicenseValidUntil()),
                new LicenseDue(LicenseTypes.QUALIFICATION_CERTIFICATE, vehicle.getQualificationValidUntil()),
                // CMP-03③：维保/保险过期禁派（漏保/过期维保是运输企业主要合规风险）。
                // 保险/维保登记在 base_license_reminder 同样可产生「换证在途」（续保申请），
                // 与证照同一机制：原到期日未过豁免、超期未补录恢复禁派（Q-X40）
                new LicenseDue(LicenseTypes.MAINTENANCE_DUE, vehicle.getMaintenanceDue()),
                new LicenseDue(LicenseTypes.INSURANCE_DUE, vehicle.getInsuranceExpire()),
                new LicenseDue(null, vehicle.getCarrierLicenseExpiry()));
    }

    /** 证照到期日条目：类型（null＝无提醒来源，不参与在途豁免）+ 到期日 */
    private record LicenseDue(String type, LocalDate date) {
    }

    /**
     * 利用率(%) = 已用 / 容量 × 100，容量非正时返回 0；保留两位小数四舍五入
     */
    public static BigDecimal utilizationPercent(BigDecimal used, BigDecimal capacity) {
        if (used == null || capacity == null || capacity.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return used.multiply(BigDecimal.valueOf(100))
                .divide(capacity, 2, RoundingMode.HALF_UP);
    }

    /**
     * 按最大利用率与阈值推导装载状态：0=空载(1)，小于阈值=半载(2)，达到阈值=满载(3)
     *
     * <p>口径与 {@code TransportTaskLoadingStatus} 枚举一致（1 空载 2 半载 3 满载）。</p>
     */
    public static Integer resolveLoadingStatus(BigDecimal maxUtilizationPercent, Integer fullThresholdPercent) {
        int threshold = fullThresholdPercent == null ? 90 : fullThresholdPercent;
        if (maxUtilizationPercent == null || maxUtilizationPercent.signum() <= 0) {
            return 1;
        }
        if (maxUtilizationPercent.compareTo(BigDecimal.valueOf(threshold)) >= 0) {
            return 3;
        }
        return 2;
    }
}
