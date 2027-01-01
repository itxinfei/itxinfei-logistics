package com.itxinfei.logistics.loadplan;

import com.itxinfei.logistics.common.loadplan.engine.LoadCapacityCalculator;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CMP-02 过期禁派守卫单测：证照到期日不晚于今日（含当日，Q-X37）即拒绝派车（《77》§5.4 LICENSE_EXPIRED）。
 *
 * <p>纯 POJO，不依赖 Spring / 数据库。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
class LicenseExpiredGuardTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 12, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final LoadPlanRuleConfig CONFIG = LoadPlanRuleConfig.defaults();

    private static LoadVehicleCandidate base() {
        return LoadVehicleCandidate.builder()
                .tripsId(1L)
                .truckId(1L)
                .driverId(2L)
                .departureTime(NOW.plusHours(2))
                .allowableLoad(new BigDecimal("1000"))
                .allowableVolume(new BigDecimal("5"))
                .truckStatus(1)
                .onlineStatus(1)
                .driverStatus(1)
                .occupied(false)
                .build();
    }

    /** 行驶证昨天到期 → LICENSE_EXPIRED */
    @Test
    void expiredDrivingLicenseRejected() {
        LoadVehicleCandidate vehicle = base();
        vehicle.setValidityPeriod(TODAY.minusDays(1));

        Optional<LoadPlanIssueType> issue =
                LoadCapacityCalculator.checkVehicleEligibility(vehicle, NOW, CONFIG);

        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED), issue);
    }

    /** 到期日当天即拒绝（Q-X37：口径由「早于今日」收紧为「不晚于今日」） */
    @Test
    void dueTodayRejected() {
        LoadVehicleCandidate vehicle = base();
        vehicle.setValidityPeriod(TODAY);

        Optional<LoadPlanIssueType> issue =
                LoadCapacityCalculator.checkVehicleEligibility(vehicle, NOW, CONFIG);

        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED), issue);
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(vehicle, TODAY));
    }

    /** 其余证照字段任一过期同样命中 */
    @Test
    void anyExpiredFieldRejected() {
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(withDue(base(), "expirationDate"), TODAY));
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(withDue(base(), "mandatoryScrap"), TODAY));
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(withDue(base(), "transportCertificateValidUntil"), TODAY));
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(withDue(base(), "licenseValidUntil"), TODAY));
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(withDue(base(), "qualificationValidUntil"), TODAY));
    }

    /** 5 天后到期不算过期，且不因证照原因被拒 */
    @Test
    void notExpiredNotBlocked() {
        LoadVehicleCandidate vehicle = base();
        vehicle.setValidityPeriod(TODAY.plusDays(5));
        vehicle.setExpirationDate(TODAY.plusDays(30));
        vehicle.setLicenseValidUntil(TODAY.plusDays(10));

        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(vehicle, TODAY));
        assertEquals(Optional.empty(),
                LoadCapacityCalculator.checkVehicleEligibility(vehicle, NOW, CONFIG));
    }

    /** 证照未登记（null）不拦截，避免历史缺失把全部车辆误判禁派 */
    @Test
    void missingLicenseNotBlocked() {
        LoadVehicleCandidate vehicle = base();

        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(vehicle, TODAY));
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(vehicle, null));
        assertEquals(Optional.empty(),
                LoadCapacityCalculator.checkVehicleEligibility(vehicle, NOW, CONFIG));
    }

    private static LoadVehicleCandidate withDue(LoadVehicleCandidate vehicle, String field) {
        LocalDate yesterday = TODAY.minusDays(1);
        switch (field) {
            case "validityPeriod":
                vehicle.setValidityPeriod(yesterday);
                break;
            case "expirationDate":
                vehicle.setExpirationDate(yesterday);
                break;
            case "mandatoryScrap":
                vehicle.setMandatoryScrap(yesterday);
                break;
            case "transportCertificateValidUntil":
                vehicle.setTransportCertificateValidUntil(yesterday);
                break;
            case "licenseValidUntil":
                vehicle.setLicenseValidUntil(yesterday);
                break;
            case "qualificationValidUntil":
                vehicle.setQualificationValidUntil(yesterday);
                break;
            default:
                throw new IllegalArgumentException(field);
        }
        return vehicle;
    }
}
