package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.common.gps.GpsOnlineFilter;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.utils.IdConvert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link LoadCandidateAssembler} 单测（《65》Layer 1 · C8 候选车辆装配）。
 *
 * <p>只锁装配器自己的口径，容量/证照的“判定”在引擎侧（work 模块 LoadPlanEngineTest 已覆盖）：</p>
 * <ul>
 *   <li>车次过滤：status 非 1、发车时间缺失或非法一律不参与；</li>
 *   <li>批量降级：占用查询读不到结果时按“全部占用”处理（宁可转人工也不带病派车）；</li>
 *   <li>准载回退：车辆准载缺失/非正数时取车型快照；</li>
 *   <li>证照只存权威到期日快照、查不到不拦截（历史缺失不得把候选全打挂）。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class LoadCandidateAssemblerTest {

    private static final Long TRANSPORT_LINE_ID = 9001L;

    @Mock
    private TransportTripsFeign transportTripsFeign;
    @Mock
    private TruckFeign truckFeign;
    @Mock
    private TruckTypeFeign truckTypeFeign;
    @Mock
    private UserFeign userFeign;
    @Mock
    private DriverFeign driverFeign;
    @Mock
    private TruckLicenseFeign truckLicenseFeign;
    @Mock
    private LoadPlanFeign loadPlanFeign;
    @Mock
    private GpsOnlineFilter gpsOnlineFilter;

    private LoadCandidateAssembler assembler;

    @BeforeEach
    void setUp() {
        assembler = new LoadCandidateAssembler();
        ReflectionTestUtils.setField(assembler, "transportTripsFeign", transportTripsFeign);
        ReflectionTestUtils.setField(assembler, "truckFeign", truckFeign);
        ReflectionTestUtils.setField(assembler, "truckTypeFeign", truckTypeFeign);
        ReflectionTestUtils.setField(assembler, "userFeign", userFeign);
        ReflectionTestUtils.setField(assembler, "driverFeign", driverFeign);
        ReflectionTestUtils.setField(assembler, "truckLicenseFeign", truckLicenseFeign);
        ReflectionTestUtils.setField(assembler, "loadPlanFeign", loadPlanFeign);
        ReflectionTestUtils.setField(assembler, "gpsOnlineFilter", gpsOnlineFilter);
        // Q-X39：装配器用可注入业务时钟算发车日，单测须显式给 Asia/Shanghai
        ReflectionTestUtils.setField(assembler, "bizClock",
                Clock.system(ZoneId.of("Asia/Shanghai")));
    }

    // ==================== 前置短路 ====================

    @Test
    @DisplayName("线路ID为空：直接返回空，不发任何远程调用")
    void testBlankLineIdShortCircuits() {
        List<LoadVehicleCandidate> result = assembler.assemble(null, LocalDateTime.now());

        assertTrue(result.isEmpty());
        verifyNoInteractions(transportTripsFeign, truckFeign, userFeign, loadPlanFeign);
    }

    @Test
    @DisplayName("无车次：返回空且不查车辆")
    void testNoTripsReturnsEmpty() {
        when(transportTripsFeign.findAll(eq("9001"), any())).thenReturn(Collections.emptyList());

        assertTrue(assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now()).isEmpty());
        verifyNoInteractions(truckFeign);
    }

    @Test
    @DisplayName("车次未启用（status != 1 或 null）：跳过")
    void testDisabledTripsSkipped() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 0), trips("102", null)));

        assertTrue(assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now()).isEmpty());
    }

    @Test
    @DisplayName("发车时间缺失/非法（\"25:70\"、空串）：该车次跳过")
    void testInvalidDepartureTimeSkipped() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 1, ""), trips("102", 1, "25:70")));

        assertTrue(assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now()).isEmpty());
    }

    @Test
    @DisplayName("车次未绑定车辆/司机：返回空且不查车辆")
    void testNoBindingsReturnsEmpty() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 1, "23:59")));
        when(transportTripsFeign.findAllTruckDriverTransportTrips(eq("101"), any(), any(), any()))
                .thenReturn(Collections.emptyList());

        assertTrue(assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now()).isEmpty());
        verifyNoInteractions(truckFeign);
    }

    @Test
    @DisplayName("绑定缺少有效车辆/司机：返回空且不查车辆")
    void testNoValidTruckOrDriverReturnsEmpty() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 1, "23:59")));
        when(transportTripsFeign.findAllTruckDriverTransportTrips(eq("101"), any(), any(), any()))
                .thenReturn(List.of(new TransportTripsTruckDriverDto()));

        assertTrue(assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now()).isEmpty());
        verifyNoInteractions(truckFeign);
    }

    @Test
    @DisplayName("候选车辆查询为空：返回空池（批量版仍会继续合并查其它线路，不提前短路）")
    void testEmptyTrucksReturnsEmpty() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(Collections.emptyList());

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertTrue(candidates.isEmpty());
    }

    // ==================== 占用降级 ====================

    @Test
    @DisplayName("占用查询返回非 List（fallback 伪装 Map）：降级为全部占用，避免带病派车")
    void testOccupiedFallbackToAll() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Map.of("msg", "fall back")));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(1, candidates.size());
        assertTrue(candidates.get(0).getOccupied(), "查不到占用结果应按全部占用处理");
    }

    @Test
    @DisplayName("占用查询抛异常：同样降级为全部占用")
    void testOccupiedExceptionFallbackToAll() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenThrow(new RuntimeException("work down"));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(1, candidates.size());
        assertTrue(candidates.get(0).getOccupied());
    }

    @Test
    @DisplayName("占用集合为空：车辆标记为未占用")
    void testOccupiedEmptyMarksFree() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertFalse(candidates.get(0).getOccupied());
    }

    @Test
    @DisplayName("占用集合部分命中：只有被占的车标 occupied")
    void testOccupiedPartial() {
        stubTwoTruckLine();
        when(truckFeign.findAll(anyList(), any()))
                .thenReturn(List.of(truck("1001", "1000"), truck("1002", "1000")));
        // 只占用了 1002
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(List.of(IdConvert.toLong("1002"))));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(2, candidates.size());
        assertFalse(findByTruck(candidates, "1001").getOccupied());
        assertTrue(findByTruck(candidates, "1002").getOccupied());
    }

    // ==================== 准载与字段映射 ====================

    @Test
    @DisplayName("车辆准载缺失（null 或非正数）时回退车型快照")
    void testAllowableFallbackToTypeSnapshot() {
        stubSingleTruckLine();
        TruckDto noCapacity = truck("1001", null);
        noCapacity.setAllowableVolume(bd("0"));
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(noCapacity));
        TruckTypeDto type = new TruckTypeDto();
        type.setId("9");
        type.setAllowableLoad(bd("800"));
        type.setAllowableVolume(bd("4"));
        when(truckTypeFeign.findAll(anyList())).thenReturn(List.of(type));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        LoadVehicleCandidate c = findByTruck(candidates, "1001");
        assertEquals(0, bd("800").compareTo(c.getAllowableLoad()), "准载缺失应取车型值");
        assertEquals(0, bd("4").compareTo(c.getAllowableVolume()));
    }

    @Test
    @DisplayName("证照查询失败：仍返回候选，到期日留空（不因查不到而全军覆没）")
    void testLicenseFailureDoesNotDropCandidates() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));
        when(truckLicenseFeign.listByTruckIds(anyList())).thenThrow(new RuntimeException("license down"));
        when(driverFeign.listDriverLicense(anyList())).thenThrow(new RuntimeException("license down"));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(1, candidates.size());
        assertNull(candidates.get(0).getExpirationDate());
        assertNull(candidates.get(0).getLicenseValidUntil());
    }

    @Test
    @DisplayName("正常装配：在线/司机状态/证照日期/发车时间逐项映射")
    void testFullMapping() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));
        when(gpsOnlineFilter.onlineTruckIds(any())).thenReturn(Collections.singleton("1001"));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, true)));
        TruckLicenseDto license = new TruckLicenseDto();
        license.setTruckId("1001");
        license.setExpirationDate(LocalDate.of(2027, 6, 1));
        when(truckLicenseFeign.listByTruckIds(anyList())).thenReturn(List.of(license));
        TruckDriverLicenseDto driverLicense = new TruckDriverLicenseDto();
        driverLicense.setUserId("200");
        driverLicense.setLicenseValidUntil(LocalDate.of(2028, 1, 1));
        when(driverFeign.listDriverLicense(anyList())).thenReturn(List.of(driverLicense));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        LoadVehicleCandidate c = candidates.get(0);
        assertNotNull(c.getTripsId());
        assertEquals("1001", IdConvert.toStr(c.getTruckId()));
        assertEquals(1, c.getOnlineStatus().intValue());
        assertEquals(1, c.getDriverStatus().intValue());
        assertEquals(LocalDate.of(2027, 6, 1), c.getExpirationDate());
        assertEquals(LocalDate.of(2028, 1, 1), c.getLicenseValidUntil());
        assertNotNull(c.getDepartureTime(), "发车时间应绝对化为当日时间");
    }

    @Test
    @DisplayName("司机在用户中心查不到：driverStatus 置 0（不默认可派）")
    void testUnknownDriverMarkedOffline() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(0, candidates.get(0).getDriverStatus().intValue());
    }

    // ==================== CAP-02 / C14b 故障态 + 在岗状态透传（115 卡 2） ====================

    @Test
    @DisplayName("装配透传 fault/duty_status：来自车辆档案与司机档案，缺查时留空不拦截")
    void testC14bDutyAndFaultMapping() {
        stubSingleTruckLine();
        TruckDto faultTruck = truck("1001", "1000");
        faultTruck.setFault(1);
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(faultTruck));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));
        when(userFeign.list(anyList(), any(), any(), any())).thenReturn(List.of(user(200L, true)));
        TruckDriverDto driver = new TruckDriverDto();
        driver.setId("200");
        driver.setUserId("888");
        driver.setDutyStatus(0);
        when(driverFeign.findAll(anyList())).thenReturn(List.of(driver));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(1, candidates.size());
        assertEquals(1, candidates.get(0).getFault().intValue(), "故障态应从车辆档案透传");
        assertEquals(0, candidates.get(0).getDutyStatus().intValue(), "离岗状态应从司机档案透传（不是 sys_user.status）");
    }

    @Test
    @DisplayName("司机档案查询失败：dutyStatus 留空（未登记不拦截），不影响其它字段")
    void testC14bDutyQueryFailureLeavesNull() {
        stubSingleTruckLine();
        when(truckFeign.findAll(anyList(), any())).thenReturn(List.of(truck("1001", "1000")));
        when(loadPlanFeign.occupiedTrucks(anyList())).thenReturn(okData(Collections.emptyList()));
        when(driverFeign.findAll(anyList())).thenThrow(new RuntimeException("driver down"));

        List<LoadVehicleCandidate> candidates =
                assembler.assemble(TRANSPORT_LINE_ID, LocalDateTime.now());

        assertEquals(1, candidates.size());
        assertNull(candidates.get(0).getDutyStatus());
        assertNull(candidates.get(0).getFault());
    }

    // ==================== 辅助 ====================

    /** 一条启用车次 T1 + 绑定 1001 / 司机 200 */
    private void stubSingleTruckLine() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 1, "23:59")));
        when(transportTripsFeign.findAllTruckDriverTransportTrips(eq("101"), any(), any(), any()))
                .thenReturn(List.of(binding("1001", "200")));
    }

    /** 两条启用车次：T1→1001、T2→1002 */
    private void stubTwoTruckLine() {
        when(transportTripsFeign.findAll(eq("9001"), any()))
                .thenReturn(List.of(trips("101", 1, "23:59"), trips("102", 1, "23:59")));
        when(transportTripsFeign.findAllTruckDriverTransportTrips(eq("101"), any(), any(), any()))
                .thenReturn(List.of(binding("1001", "200")));
        when(transportTripsFeign.findAllTruckDriverTransportTrips(eq("102"), any(), any(), any()))
                .thenReturn(List.of(binding("1002", "201")));
    }

    private static TransportTripsTruckDriverDto binding(String truckId, String userId) {
        TransportTripsTruckDriverDto b = new TransportTripsTruckDriverDto();
        b.setTruckId(truckId);
        b.setUserId(userId);
        return b;
    }

    private static TransportTripsDto trips(String id, Integer status) {
        return trips(id, status, "23:59");
    }

    private static TransportTripsDto trips(String id, Integer status, String departureTime) {
        TransportTripsDto t = new TransportTripsDto();
        t.setId(id);
        t.setStatus(status);
        t.setDepartureTime(departureTime);
        return t;
    }

    private static TruckDto truck(String id, String allowableLoad) {
        TruckDto t = new TruckDto();
        t.setId(id);
        t.setTruckTypeId("9");
        t.setAllowableLoad(allowableLoad == null ? null : bd(allowableLoad));
        t.setAllowableVolume(bd("5"));
        t.setStatus(1);
        return t;
    }

    private static UserDTO user(Long id, boolean status) {
        UserDTO u = new UserDTO();
        u.setId(id);
        u.setStatus(status);
        return u;
    }

    private static Result okData(Object data) {
        Result r = new Result();
        r.put("data", data);
        return r;
    }

    private static LoadVehicleCandidate findByTruck(List<LoadVehicleCandidate> list, String truckId) {
        return list.stream()
                .filter(c -> truckId.equals(IdConvert.toStr(c.getTruckId())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到车辆 " + truckId));
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
