package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 容量与装载率计算（《77》§5.2 / §5.5）
 *
 * <p>纯函数、无状态，全部可被单元测试直接断言。</p>
 *
 * @author itxinfei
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
        if (vehicle.getOnlineStatus() == null || vehicle.getOnlineStatus() != 1) {
            return Optional.of(LoadPlanIssueType.OFFLINE_TRUCK);
        }
        if (vehicle.getDriverId() == null || vehicle.getDriverStatus() == null || vehicle.getDriverStatus() != 1) {
            return Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE);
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
     * 证照是否已过期：任一权威到期日早于今日即为过期（CMP-02 禁派口径）。
     *
     * <p>未登记（null）的证照不参与判定，避免历史数据缺失把全部车辆误判为禁派。</p>
     *
     * @param vehicle 候选车辆
     * @param today   基准日期（由调用方传入）
     * @return 存在已过期证照返回 true
     */
    public static boolean isAnyLicenseExpired(LoadVehicleCandidate vehicle, LocalDate today) {
        if (today == null) {
            return false;
        }
        return earliestLicenseDue(vehicle)
                .filter(due -> due.isBefore(today))
                .isPresent();
    }

    /**
     * 取所有已登记证照中最早的到期日。
     */
    private static Optional<LocalDate> earliestLicenseDue(LoadVehicleCandidate vehicle) {
        return Stream.of(
                        vehicle.getValidityPeriod(),
                        vehicle.getExpirationDate(),
                        vehicle.getMandatoryScrap(),
                        vehicle.getTransportCertificateValidUntil(),
                        vehicle.getLicenseValidUntil(),
                        vehicle.getQualificationValidUntil(),
                        // FEAT-007：外协承运商的道路运输许可证同样参与过期禁派（CMP-02）
                        vehicle.getCarrierLicenseExpiry())
                .filter(Objects::nonNull)
                .min(LocalDate::compareTo);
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
