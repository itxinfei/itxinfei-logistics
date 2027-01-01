package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.gps.GpsOnlineFilter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 人工确认禁派闸口单测（Q-X43）。
 *
 * <p>只锁闸口自身口径：自有车反查 base_truck/GPS/用户中心/证照，外协走运力池口径；
 * 命中五项禁派项即拒绝，且不拦配载优化项。引擎判定本身在 common 的 LoadCapacityCalculatorTest 覆盖。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@ExtendWith(MockitoExtension.class)
class LoadAdmissionGateTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

    @Mock
    private TruckFeign truckFeign;
    @Mock
    private TruckLicenseFeign truckLicenseFeign;
    @Mock
    private DriverFeign driverFeign;
    @Mock
    private UserFeign userFeign;
    @Mock
    private CarrierFeign carrierFeign;
    @Mock
    private GpsOnlineFilter gpsOnlineFilter;

    private LoadAdmissionGate gate;

    @BeforeEach
    void setUp() {
        gate = new LoadAdmissionGate();
        ReflectionTestUtils.setField(gate, "truckFeign", truckFeign);
        ReflectionTestUtils.setField(gate, "truckLicenseFeign", truckLicenseFeign);
        ReflectionTestUtils.setField(gate, "driverFeign", driverFeign);
        ReflectionTestUtils.setField(gate, "userFeign", userFeign);
        ReflectionTestUtils.setField(gate, "carrierFeign", carrierFeign);
        ReflectionTestUtils.setField(gate, "gpsOnlineFilter", gpsOnlineFilter);
        // 固定业务时钟：当日 = 2026-12-26
        ReflectionTestUtils.setField(gate, "bizClock",
                Clock.fixed(ZonedDateTime.of(2026, 12, 26, 10, 0, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant(),
                        ZoneId.of("Asia/Shanghai")));
    }

    /** 全项合格的桩：在线、司机可用、证照未过期 */
    private void stubEligibleOwnTruck() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truck("1001"));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Set.of("1001"));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, true)));
        when(truckLicenseFeign.listByTruckIds(anyList()))
                .thenReturn(List.of(license("1001", LocalDate.of(2027, 6, 1))));
        when(driverFeign.listDriverLicense(anyList()))
                .thenReturn(List.of(driverLicense("200", LocalDate.of(2028, 1, 1))));
    }

    @Test
    @DisplayName("既无自有车也无外协车：直接放行，不触发任何远程查询")
    void skipsWhenNoVehicle() {
        assertDoesNotThrow(() -> gate.checkOrThrow(null, null, null, false));
        verifyNoInteractions(truckFeign, truckLicenseFeign, driverFeign, userFeign,
                carrierFeign, gpsOnlineFilter);
    }

    @Test
    @DisplayName("自有车全项合格：放行")
    void allowsEligibleOwnTruck() {
        stubEligibleOwnTruck();

        assertDoesNotThrow(() -> gate.checkOrThrow(1001L, 200L, null, false));
    }

    @Test
    @DisplayName("车辆停用（status=0）：拒绝并提示更换车辆")
    void rejectsDisabledTruck() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truckWithStatus("1001", 0));

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(1001L, 200L, null, false));
        assertTrue(ex.getMessage().contains("更换车辆"), ex.getMessage());
    }

    @Test
    @DisplayName("车辆离线（GPS 心跳不在新鲜集合）：拒绝并提示检查设备")
    void rejectsOfflineTruck() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truck("1001"));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Set.of());

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(1001L, 200L, null, false));
        assertTrue(ex.getMessage().contains("检查设备"), ex.getMessage());
    }

    @Test
    @DisplayName("司机不可用（用户中心 status=false）：拒绝")
    void rejectsUnavailableDriver() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truck("1001"));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Set.of("1001"));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, false)));

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(1001L, 200L, null, false));
        assertTrue(ex.getMessage().contains("调整司机排班"), ex.getMessage());
    }

    @Test
    @DisplayName("车辆被占用：拒绝（占用状态由调用方传入）")
    void rejectsOccupiedTruck() {
        stubEligibleOwnTruck();

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(1001L, 200L, null, true));
        assertTrue(ex.getMessage().contains("更换车辆"), ex.getMessage());
    }

    @Test
    @DisplayName("行驶证到期当日：拒绝（Q-X37 当日即过期口径）")
    void rejectsLicenseDueToday() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truck("1001"));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Set.of("1001"));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, true)));
        when(truckLicenseFeign.listByTruckIds(anyList()))
                .thenReturn(List.of(license("1001", TODAY)));
        when(driverFeign.listDriverLicense(anyList()))
                .thenReturn(List.of(driverLicense("200", LocalDate.of(2028, 1, 1))));

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(1001L, 200L, null, false));
        assertTrue(ex.getMessage().contains("证件过期"), ex.getMessage());
    }

    @Test
    @DisplayName("车辆档案查询失败：按查无此车处理，保守拒绝")
    void rejectsWhenTruckQueryFails() {
        when(truckFeign.fineById(eq("1001"))).thenThrow(new RuntimeException("base down"));

        assertThrows(XfException.class, () -> gate.checkOrThrow(1001L, 200L, null, false));
    }

    @Test
    @DisplayName("证照查询失败：留空不参与判定，其余项合格则放行（与装配侧降级一致）")
    void degradesWhenLicenseQueryFails() {
        when(truckFeign.fineById(eq("1001"))).thenReturn(truck("1001"));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Set.of("1001"));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, true)));
        when(truckLicenseFeign.listByTruckIds(anyList())).thenThrow(new RuntimeException("license down"));
        when(driverFeign.listDriverLicense(anyList())).thenThrow(new RuntimeException("license down"));

        assertDoesNotThrow(() -> gate.checkOrThrow(1001L, 200L, null, false));
    }

    @Test
    @DisplayName("外协：许可证到期当日 → 拒绝（与自有车同口径）")
    void rejectsCarrierLicenseDueToday() {
        when(carrierFeign.capacity(any(), any(), any())).thenReturn(okData(List.of(
                Map.of("carrierId", "77", "licenseExpiry", TODAY.toString()))));

        XfException ex = assertThrows(XfException.class,
                () -> gate.checkOrThrow(5001L, 200L, 77L, false));
        assertTrue(ex.getMessage().contains("证件过期"), ex.getMessage());
    }

    @Test
    @DisplayName("外协：池中查不到该承运商（已停用/许可证过期被移出）→ 仅告警放行，不误拦")
    void allowsCarrierMissingFromPool() {
        when(carrierFeign.capacity(any(), any(), any())).thenReturn(okData(List.of()));

        assertDoesNotThrow(() -> gate.checkOrThrow(5001L, 200L, 77L, false));
    }

    // ==================== 辅助 ====================

    private static TruckDto truck(String id) {
        return truckWithStatus(id, 1);
    }

    private static TruckDto truckWithStatus(String id, Integer status) {
        TruckDto t = new TruckDto();
        t.setId(id);
        t.setStatus(status);
        return t;
    }

    private static UserDTO user(Long id, boolean status) {
        UserDTO u = new UserDTO();
        u.setId(id);
        u.setStatus(status);
        return u;
    }

    private static TruckLicenseDto license(String truckId, LocalDate expirationDate) {
        TruckLicenseDto l = new TruckLicenseDto();
        l.setTruckId(truckId);
        l.setExpirationDate(expirationDate);
        return l;
    }

    private static TruckDriverLicenseDto driverLicense(String userId, LocalDate validUntil) {
        TruckDriverLicenseDto l = new TruckDriverLicenseDto();
        l.setUserId(userId);
        l.setLicenseValidUntil(validUntil);
        return l;
    }

    private static Result okData(Object data) {
        Result r = new Result();
        r.put("data", data);
        return r;
    }
}
