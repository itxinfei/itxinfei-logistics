package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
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
 * 容量与装载率计算纯函数单测（《77》§5.2 / §5.5）：有效载重/容积折算、三重硬约束判定、
 * 车辆资格检查顺序、证照过期、利用率舍入、装载状态三态。
 */
@DisplayName("配载容量与装载率计算")
class LoadCapacityCalculatorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 13, 10, 0);

    /** 全字段合格的候选车（基准，各用例按需覆盖个别字段）。 */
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

    /** 在合格基准车上做单点修改（@Builder 未开 toBuilder，故用 setter）。 */
    private LoadVehicleCandidate modifiedVehicle(Consumer<LoadVehicleCandidate> modifier) {
        LoadVehicleCandidate v = eligibleVehicle();
        modifier.accept(v);
        return v;
    }

    private LoadCargoItem cargo(BigDecimal weight, BigDecimal volume, String category) {
        return LoadCargoItem.builder()
                .orderId("O1").weight(weight).volume(volume).quantity(1)
                .categoryCode(category)
                .build();
    }

    @Test
    @DisplayName("effectiveWeight = 准载 × 重量安全系数；准载为空 → 0")
    void testEffectiveWeight() {
        LoadPlanRuleConfig cfg = LoadPlanRuleConfig.defaults();
        assertEquals(0, new BigDecimal("980").compareTo(
                LoadCapacityCalculator.effectiveWeight(eligibleVehicle(), cfg)));
        // 系数改 0.5 后跟着变
        LoadPlanRuleConfig half = LoadPlanRuleConfig.builder()
                .weightSafetyFactor(new BigDecimal("0.5")).build();
        assertEquals(0, new BigDecimal("500").compareTo(
                LoadCapacityCalculator.effectiveWeight(eligibleVehicle(), half)));
        // 准载 null → 0
        LoadVehicleCandidate noLoad = modifiedVehicle(v -> v.setAllowableLoad(null));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                LoadCapacityCalculator.effectiveWeight(noLoad, cfg)));
    }

    @Test
    @DisplayName("effectiveVolume = 准载体积 × 填充系数；准载为空 → 0")
    void testEffectiveVolume() {
        LoadPlanRuleConfig cfg = LoadPlanRuleConfig.defaults();
        assertEquals(0, new BigDecimal("8.5").compareTo(
                LoadCapacityCalculator.effectiveVolume(eligibleVehicle(), cfg)));
        LoadVehicleCandidate noVol = modifiedVehicle(v -> v.setAllowableVolume(null));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                LoadCapacityCalculator.effectiveVolume(noVol, cfg)));
    }

    @Test
    @DisplayName("canFitItem：容量+类别同时满足才装得下")
    void testCanFitItem() {
        LoadPlanRuleConfig cfg = LoadPlanRuleConfig.defaults();
        LoadVehicleCandidate v = eligibleVehicle();

        assertTrue(LoadCapacityCalculator.canFitItem(v, cargo(new BigDecimal("900"), new BigDecimal("8"), GoodsCategoryCode.GENERAL), cfg));

        // 重量超有效载重（980）
        assertFalse(LoadCapacityCalculator.canFitItem(v, cargo(new BigDecimal("990"), new BigDecimal("1"), GoodsCategoryCode.GENERAL), cfg));
        // 体积超有效容积（8.5）
        assertFalse(LoadCapacityCalculator.canFitItem(v, cargo(new BigDecimal("1"), new BigDecimal("9"), GoodsCategoryCode.GENERAL), cfg));
        // 类别不在允许集合
        LoadVehicleCandidate freshOnly = modifiedVehicle(v2 -> v2.setAllowedCategories(Set.of(GoodsCategoryCode.FRESH)));
        assertFalse(LoadCapacityCalculator.canFitItem(freshOnly,
                cargo(new BigDecimal("10"), new BigDecimal("1"), GoodsCategoryCode.HAZARDOUS), cfg));
        // 允许集合为 null → 放行
        LoadVehicleCandidate noCat = modifiedVehicle(v2 -> v2.setAllowedCategories(null));
        assertTrue(LoadCapacityCalculator.canFitItem(noCat,
                cargo(new BigDecimal("10"), new BigDecimal("1"), GoodsCategoryCode.HAZARDOUS), cfg));
    }

    @Test
    @DisplayName("isCategoryAllowed：未配置/GENERAL 通配，其余按集合包含判定")
    void testIsCategoryAllowed() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setAllowedCategories(Set.of(GoodsCategoryCode.REFRIGERATED)));
        assertTrue(LoadCapacityCalculator.isCategoryAllowed(v, cargo(BigDecimal.ONE, BigDecimal.ONE, GoodsCategoryCode.GENERAL)));
        assertTrue(LoadCapacityCalculator.isCategoryAllowed(v, cargo(BigDecimal.ONE, BigDecimal.ONE, null)));
        assertTrue(LoadCapacityCalculator.isCategoryAllowed(v, cargo(BigDecimal.ONE, BigDecimal.ONE, GoodsCategoryCode.REFRIGERATED)));
        assertFalse(LoadCapacityCalculator.isCategoryAllowed(v, cargo(BigDecimal.ONE, BigDecimal.ONE, GoodsCategoryCode.HAZARDOUS)));
    }

    @Test
    @DisplayName("checkVehicleEligibility：无 truckId → NO_TRIP_BINDING")
    void testEligibilityNoTruckBinding() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setTruckId(null));
        assertEquals(Optional.of(LoadPlanIssueType.NO_TRIP_BINDING),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：车辆停用 → TRUCK_DISABLED")
    void testEligibilityTruckDisabled() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setTruckStatus(0));
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_DISABLED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：GPS 离线 → OFFLINE_TRUCK")
    void testEligibilityOffline() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setOnlineStatus(0));
        assertEquals(Optional.of(LoadPlanIssueType.OFFLINE_TRUCK),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：司机缺失/停用 → DRIVER_UNAVAILABLE")
    void testEligibilityDriverUnavailable() {
        LoadVehicleCandidate noDriver = modifiedVehicle(v2 -> v2.setDriverId(null));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE),
                LoadCapacityCalculator.checkVehicleEligibility(noDriver, NOW, LoadPlanRuleConfig.defaults()));
        LoadVehicleCandidate driverOff = modifiedVehicle(v2 -> v2.setDriverStatus(0));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE),
                LoadCapacityCalculator.checkVehicleEligibility(driverOff, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：已占用 → TRUCK_OCCUPIED")
    void testEligibilityOccupied() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setOccupied(true));
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_OCCUPIED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：证照过期 → LICENSE_EXPIRED（排在 occupied 之后）")
    void testEligibilityLicenseExpired() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setValidityPeriod(LocalDate.of(2026, 12, 1)));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：外协车仅 licenseValidUntil 为空时，按最早证照判过期")
    void testEligibilityCarrierLicenseExpired() {
        // FEAT-007：外协候选只有 carrierLicenseExpiry，其余自有证照字段全空。
        // 已过期的外协许可证同样要禁派（CMP-02），不能因为"没有自有证照数据"就放行。
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setCarrierLicenseExpiry(LocalDate.of(2026, 12, 1)));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));

        // 到期日当天即过期（Q-X37 拍板「当日即禁派」，与扫描侧 d≤0→EXPIRED 对齐）
        // 2026-12-26 拍板 Q-X87：base 侧 XfCarrierServiceImpl#admissionAllowed 已同步收紧为
        // 「不晚于今日才放」，运力池准入与派车侧口径一致，无两套标准。
        LoadVehicleCandidate today = modifiedVehicle(
                v2 -> v2.setCarrierLicenseExpiry(NOW.toLocalDate()));
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkVehicleEligibility(today, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：无发车时间 → NO_TRIP_BINDING")
    void testEligibilityNoDeparture() {
        LoadVehicleCandidate v = modifiedVehicle(v2 -> v2.setDepartureTime(null));
        assertEquals(Optional.of(LoadPlanIssueType.NO_TRIP_BINDING),
                LoadCapacityCalculator.checkVehicleEligibility(v, NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：距发车不足最小提前量 → DEPARTURE_TOO_SOON；恰好等于则通过")
    void testEligibilityDepartureLead() {
        LoadPlanRuleConfig cfg = LoadPlanRuleConfig.defaults();
        LoadVehicleCandidate soon = modifiedVehicle(v2 -> v2.setDepartureTime(NOW.plusMinutes(29)));
        assertEquals(Optional.of(LoadPlanIssueType.DEPARTURE_TOO_SOON),
                LoadCapacityCalculator.checkVehicleEligibility(soon, NOW, cfg));
        LoadVehicleCandidate exact = modifiedVehicle(v2 -> v2.setDepartureTime(NOW.plusMinutes(30)));
        assertEquals(Optional.empty(),
                LoadCapacityCalculator.checkVehicleEligibility(exact, NOW, cfg));
    }

    @Test
    @DisplayName("isAnyLicenseExpired：取最早到期日；today=null 不判；未登记不拦截")
    void testIsAnyLicenseExpired() {
        LocalDate today = LocalDate.of(2026, 12, 13);
        LoadVehicleCandidate v = LoadVehicleCandidate.builder()
                .expirationDate(LocalDate.of(2027, 1, 1))
                .mandatoryScrap(LocalDate.of(2026, 12, 1))
                .build();
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(v, today));
        // 今天到期即过期（Q-X37：当日口径收紧）
        LoadVehicleCandidate dueToday = LoadVehicleCandidate.builder()
                .licenseValidUntil(today).build();
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(dueToday, today));
        // today=null → false
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(v, null));
        // 未登记任何证照 → false
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(
                LoadVehicleCandidate.builder().build(), today));
    }

    // ==================== Q-X40 换证在途豁免（2026-12-26 拍板） ====================

    @Test
    @DisplayName("isAnyLicenseExpired：命中换证在途且原到期日未到 → 豁免该项，其它证照不受影响")
    void testRenewingExemption() {
        LocalDate today = LocalDate.of(2026, 12, 13);
        // 行驶证「到期当日」在途 → 豁免放行（Q-X40 场景：到期当天正在换证，不一刀切停派）
        LoadVehicleCandidate v = LoadVehicleCandidate.builder()
                .validityPeriod(today)
                .renewingLicenseTypes(Set.of(LicenseTypes.VEHICLE_LICENSE))
                .build();
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(v, today));
        // 只豁免行驶证：另一已过期的驾驶证仍要禁派
        LoadVehicleCandidate driverExpired = LoadVehicleCandidate.builder()
                .validityPeriod(today)
                .licenseValidUntil(LocalDate.of(2026, 12, 1))
                .renewingLicenseTypes(Set.of(LicenseTypes.VEHICLE_LICENSE))
                .build();
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(driverExpired, today));
    }

    @Test
    @DisplayName("isAnyLicenseExpired：在途但已超过原到期日未补录 → 回退 EXPIRED（含当日仍在窗口内）")
    void testRenewingExpiredRollback() {
        LocalDate today = LocalDate.of(2026, 12, 13);
        LoadVehicleCandidate expired = LoadVehicleCandidate.builder()
                .expirationDate(LocalDate.of(2026, 12, 12))
                .renewingLicenseTypes(Set.of(LicenseTypes.INSPECTION_VALIDITY))
                .build();
        assertTrue(LoadCapacityCalculator.isAnyLicenseExpired(expired, today));
        // 边界：today == 原到期日，仍在豁免窗口内
        LoadVehicleCandidate dueToday = LoadVehicleCandidate.builder()
                .expirationDate(today)
                .renewingLicenseTypes(Set.of(LicenseTypes.INSPECTION_VALIDITY))
                .build();
        assertFalse(LoadCapacityCalculator.isAnyLicenseExpired(dueToday, today));
    }

    @Test
    @DisplayName("在途车辆自动装配与人工确认两条链路口径一致：均不禁派")
    void testRenewingVehiclePassBothGates() {
        LoadVehicleCandidate renewing = modifiedVehicle(v -> {
            v.setValidityPeriod(NOW.toLocalDate()); // 到期当日 + 在途 → 两闸口均放行
            v.setRenewingLicenseTypes(Set.of(LicenseTypes.VEHICLE_LICENSE));
        });
        assertEquals(Optional.empty(),
                LoadCapacityCalculator.checkVehicleEligibility(renewing, NOW, LoadPlanRuleConfig.defaults()));
        assertEquals(Optional.empty(), LoadCapacityCalculator.checkManualConfirmBan(renewing, NOW));
    }

    @Test
    @DisplayName("utilizationPercent：容量非正/入参 null → 0.00；否则两位四舍五入")
    void testUtilizationPercent() {
        assertEquals(0, BigDecimal.ZERO.setScale(2).compareTo(
                LoadCapacityCalculator.utilizationPercent(new BigDecimal("10"), BigDecimal.ZERO)));
        assertEquals(0, BigDecimal.ZERO.setScale(2).compareTo(
                LoadCapacityCalculator.utilizationPercent(new BigDecimal("10"), null)));
        assertEquals(0, BigDecimal.ZERO.setScale(2).compareTo(
                LoadCapacityCalculator.utilizationPercent(null, new BigDecimal("10"))));
        // 1/3 → 33.33
        assertEquals(0, new BigDecimal("33.33").compareTo(
                LoadCapacityCalculator.utilizationPercent(BigDecimal.ONE, new BigDecimal("3"))));
        // 2/3 → 66.67（HALF_UP）
        assertEquals(0, new BigDecimal("66.67").compareTo(
                LoadCapacityCalculator.utilizationPercent(new BigDecimal("2"), new BigDecimal("3"))));
    }

    @Test
    @DisplayName("resolveLoadingStatus：空载(1)/半载(2)/满载(3) 三态，阈值 null 默认 90")
    void testResolveLoadingStatus() {
        assertEquals(1, LoadCapacityCalculator.resolveLoadingStatus(null, 90));
        assertEquals(1, LoadCapacityCalculator.resolveLoadingStatus(BigDecimal.ZERO, 90));
        assertEquals(2, LoadCapacityCalculator.resolveLoadingStatus(new BigDecimal("50"), 90));
        assertEquals(3, LoadCapacityCalculator.resolveLoadingStatus(new BigDecimal("90"), 90));
        assertEquals(3, LoadCapacityCalculator.resolveLoadingStatus(new BigDecimal("95"), 90));
        // 阈值 null → 默认 90
        assertEquals(2, LoadCapacityCalculator.resolveLoadingStatus(new BigDecimal("89.99"), null));
        assertEquals(3, LoadCapacityCalculator.resolveLoadingStatus(new BigDecimal("90"), null));
    }

    // ==================== 人工确认禁派闸口（Q-X43） ====================

    @Test
    @DisplayName("checkManualConfirmBan：合格车辆放行；五项禁派项逐一命中")
    void testManualConfirmBan() {
        assertTrue(LoadCapacityCalculator.checkManualConfirmBan(eligibleVehicle(), NOW).isEmpty());

        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_DISABLED),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setTruckStatus(0)), NOW));
        assertEquals(Optional.of(LoadPlanIssueType.OFFLINE_TRUCK),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setOnlineStatus(0)), NOW));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setDriverId(null)), NOW));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setDriverStatus(null)), NOW));
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_OCCUPIED),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setOccupied(true)), NOW));
        // 证件到期当日即过期（Q-X37 口径）
        assertEquals(Optional.of(LoadPlanIssueType.LICENSE_EXPIRED),
                LoadCapacityCalculator.checkManualConfirmBan(
                        modifiedVehicle(v -> v.setExpirationDate(NOW.toLocalDate())), NOW));
    }

    @Test
    @DisplayName("checkManualConfirmBan：不拦配载优化项（无发车时间/临近发车），与自动装配形成差异")
    void testManualConfirmBanSkipsOptimizationItems() {
        // 无发车时间：自动装配会判 NO_TRIP_BINDING，人工确认不拦
        assertTrue(LoadCapacityCalculator.checkManualConfirmBan(
                modifiedVehicle(v -> v.setDepartureTime(null)), NOW).isEmpty());
        // 发车时间已过去（lead<0）：自动装配会判 DEPARTURE_TOO_SOON，人工确认不拦
        assertTrue(LoadCapacityCalculator.checkManualConfirmBan(
                modifiedVehicle(v -> v.setDepartureTime(NOW.minusHours(1))), NOW).isEmpty());
    }

    @Test
    @DisplayName("checkManualConfirmBan：now 为空时证照项不参与判定")
    void testManualConfirmBanNullNow() {
        assertTrue(LoadCapacityCalculator.checkManualConfirmBan(
                modifiedVehicle(v -> v.setExpirationDate(LocalDate.of(2020, 1, 1))), null).isEmpty());
    }

    // ==================== CAP-02 / C14b 车辆故障 + 司机离岗禁派（115 卡 2） ====================

    @Test
    @DisplayName("checkVehicleEligibility：故障车 → TRUCK_FAULT，排在停用之后、离线之前")
    void testEligibilityTruckFault() {
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_FAULT),
                LoadCapacityCalculator.checkVehicleEligibility(
                        modifiedVehicle(v -> v.setFault(1)), NOW, LoadPlanRuleConfig.defaults()));
        // 优先级：既停用又故障 → 先报停用（档案问题优先于运行维度）
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_DISABLED),
                LoadCapacityCalculator.checkVehicleEligibility(
                        modifiedVehicle(v -> {
                            v.setTruckStatus(0);
                            v.setFault(1);
                        }), NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("checkVehicleEligibility：司机离岗 → DRIVER_OFF_DUTY；账号不可用优先报 DRIVER_UNAVAILABLE")
    void testEligibilityDriverOffDuty() {
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_OFF_DUTY),
                LoadCapacityCalculator.checkVehicleEligibility(
                        modifiedVehicle(v -> v.setDutyStatus(0)), NOW, LoadPlanRuleConfig.defaults()));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_UNAVAILABLE),
                LoadCapacityCalculator.checkVehicleEligibility(
                        modifiedVehicle(v -> {
                            v.setDriverStatus(0);
                            v.setDutyStatus(0);
                        }), NOW, LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("未登记（null）的 fault / duty_status 不拦截：存量数据与外协车默认可派")
    void testC14bNullNotBlocking() {
        assertTrue(LoadCapacityCalculator.checkVehicleEligibility(
                eligibleVehicle(), NOW, LoadPlanRuleConfig.defaults()).isEmpty());
        // fault=0 / dutyStatus=1 显式正常值同样放行
        assertTrue(LoadCapacityCalculator.checkVehicleEligibility(
                modifiedVehicle(v -> {
                    v.setFault(0);
                    v.setDutyStatus(1);
                }), NOW, LoadPlanRuleConfig.defaults()).isEmpty());
    }

    @Test
    @DisplayName("自动装配与人工确认两条链路的故障/离岗口径一致（同口径，勿只改一处）")
    void testC14bBothGatesAligned() {
        LoadVehicleCandidate fault = modifiedVehicle(v -> v.setFault(1));
        LoadVehicleCandidate offDuty = modifiedVehicle(v -> v.setDutyStatus(0));
        assertEquals(Optional.of(LoadPlanIssueType.TRUCK_FAULT),
                LoadCapacityCalculator.checkManualConfirmBan(fault, NOW));
        assertEquals(Optional.of(LoadPlanIssueType.DRIVER_OFF_DUTY),
                LoadCapacityCalculator.checkManualConfirmBan(offDuty, NOW));
        // 恢复后立刻可派（验收：恢复立即可派）
        assertFalse(LoadCapacityCalculator.checkManualConfirmBan(
                modifiedVehicle(v -> {
                    v.setFault(0);
                    v.setDutyStatus(1);
                }), NOW).isPresent());
    }
}
