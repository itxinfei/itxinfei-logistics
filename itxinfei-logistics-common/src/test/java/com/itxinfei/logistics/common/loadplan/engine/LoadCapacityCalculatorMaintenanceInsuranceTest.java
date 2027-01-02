package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CMP-03③：保险/维保过期禁派单测。
 *
 * <p>口径（《55》§6.22 CMP-03③）：保险过期或维保过期禁止派单（漏保/过期维保是运输企业
 * 主要合规风险）；保险/维保无「换证在途」概念，不参与 Q-X40 豁免；未登记（null）不拦截。</p>
 */
@DisplayName("CMP-03 保险/维保过期禁派")
class LoadCapacityCalculatorMaintenanceInsuranceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 10, 0);

    /** 全字段合格的候选车（与 LoadCapacityCalculatorTest 同基准）。 */
    private LoadVehicleCandidate eligibleVehicle() {
        return LoadVehicleCandidate.builder()
                .truckId(1L)
                .truckStatus(1)
                .onlineStatus(1)
                .driverId(10L)
                .driverStatus(1)
                .occupied(false)
                .allowableLoad(new BigDecimal("1000"))
                .allowableVolume(new BigDecimal("10"))
                .departureTime(NOW.plusHours(2))
                .build();
    }

    private LoadVehicleCandidate modifiedVehicle(Consumer<LoadVehicleCandidate> modifier) {
        LoadVehicleCandidate v = eligibleVehicle();
        modifier.accept(v);
        return v;
    }

    @Test
    @DisplayName("保险过期 → LICENSE_EXPIRED")
    void insuranceExpired() {
        LoadVehicleCandidate v = modifiedVehicle(c -> c.setInsuranceExpire(NOW.toLocalDate().minusDays(1)));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("维保过期 → LICENSE_EXPIRED")
    void maintenanceExpired() {
        LoadVehicleCandidate v = modifiedVehicle(c -> c.setMaintenanceDue(NOW.toLocalDate().minusDays(30)));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("到期当日即禁派（Q-X37 同口径）")
    void expiredOnDueDate() {
        LoadVehicleCandidate v = modifiedVehicle(c -> c.setInsuranceExpire(NOW.toLocalDate()));
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(v, NOW.toLocalDate()));
    }

    @Test
    @DisplayName("未登记（null）不拦截")
    void notRegisteredNotBlocked() {
        LoadVehicleCandidate v = eligibleVehicle();
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(v, NOW.toLocalDate()));
        assertEquals(Optional.empty(),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("保险未过期不拦截")
    void insuranceNotExpiredNotBlocked() {
        LoadVehicleCandidate v = modifiedVehicle(c -> c.setInsuranceExpire(NOW.toLocalDate().plusDays(90)));
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(v, NOW.toLocalDate()));
    }

    @Test
    @DisplayName("保险续保在途（RENEWING）且原到期日未过 → 豁免；超期未补录 → 恢复禁派（Q-X40 同机制）")
    void insuranceRenewingExemption() {
        // 保险登记在 base_license_reminder 同样可产生「换证在途」（applyRenewal 提交续保申请）：
        // 原到期日未过 → 只保留提醒不禁派；一旦超期仍未续保 → 恢复禁派（与证照同一机制）
        LoadVehicleCandidate v = modifiedVehicle(c -> {
            c.setInsuranceExpire(NOW.toLocalDate().plusDays(5));
            c.setRenewingLicenseTypes(Set.of(LicenseTypes.INSURANCE_DUE));
        });
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(v, NOW.toLocalDate()),
                "续保在途且原到期日未过应豁免禁派");
        // 超期：today > 原到期日 → 不豁免，恢复禁派
        LocalDate afterExpiry = NOW.toLocalDate().plusDays(6);
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(v, afterExpiry),
                "超期未补录新保单应恢复禁派");
    }

    @Test
    @DisplayName("人工确认闸口同样拦截（checkManualConfirmBan 同口径）")
    void manualConfirmBanBlocked() {
        LoadVehicleCandidate v = modifiedVehicle(c -> c.setMaintenanceDue(NOW.toLocalDate().minusDays(1)));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkManualConfirmBan(v, NOW));
    }
}
