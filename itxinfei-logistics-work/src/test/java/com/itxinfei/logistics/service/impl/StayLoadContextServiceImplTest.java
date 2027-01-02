package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.StayLoadContextQuery;
import com.itxinfei.logistics.DTO.StayLoadWindowResult;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 停留装卸货上下文取数单测（《93》§SPEC-3.6 / M7 第二批）。
 *
 * <p>守住三件事：相位由「实际优先、计划兜底」的时间锚点推导；窗口外不产候选；
 * 网点距离按 500m 判覆盖，auth 降级时不误判在网点。</p>
 */
@DisplayName("停留装卸货上下文取数")
class StayLoadContextServiceImplTest {

    private static final long TENANT_ID = 1L;
    private static final long TRUCK_ID = 1001L;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private TaskTransportMapper mapper;
    private OrgFeign orgFeign;
    private StayLoadContextServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(TaskTransportMapper.class);
        orgFeign = mock(OrgFeign.class);
        service = new StayLoadContextServiceImpl(mapper, orgFeign);
    }

    private static TaskTransport task(Long id) {
        TaskTransport task = new TaskTransport();
        task.setId(id);
        task.setTruckId(TRUCK_ID);
        return task;
    }

    private static StayLoadContextQuery query(LocalDateTime start, LocalDateTime end,
                                              double centerLng, double centerLat) {
        return new StayLoadContextQuery(TENANT_ID, TRUCK_ID,
                List.of(new StayLoadContextQuery.Window(FMT.format(start), FMT.format(end),
                        centerLng, centerLat)));
    }

    private static OrgDTO org(double lng, double lat) {
        OrgDTO dto = new OrgDTO();
        dto.setLongitude(String.valueOf(lng));
        dto.setLatitude(String.valueOf(lat));
        return dto;
    }

    @Test
    @DisplayName("装货锚点落在窗口内 → 产 PICKUP 候选")
    void pickupAnchorInsideWindowProducesCandidate() {
        TaskTransport task = task(11L);
        task.setPlanPickUpTime(LocalDateTime.of(2027, 1, 1, 9, 0));
        task.setActualPickUpTime(LocalDateTime.of(2027, 1, 1, 10, 30));
        task.setPickupLongitude(BigDecimal.valueOf(116.0));
        task.setPickupLatitude(BigDecimal.valueOf(39.0));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        when(orgFeign.list(eq(4), any(), any(), any(), any())).thenReturn(Collections.emptyList());
        when(orgFeign.list(eq(5), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> results = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));

        assertEquals(1, results.size());
        assertEquals(1, results.get(0).candidates().size());
        assertEquals("PICKUP", results.get(0).candidates().get(0).phase());
        assertEquals(11L, results.get(0).candidates().get(0).taskId());
    }

    @Test
    @DisplayName("实际时间优先于计划时间：计划在内、实际在外 → 不产候选")
    void actualWinsOverPlan() {
        TaskTransport task = task(12L);
        task.setPlanPickUpTime(LocalDateTime.of(2027, 1, 1, 10, 30));
        task.setActualPickUpTime(LocalDateTime.of(2027, 1, 1, 11, 30));
        task.setPickupLongitude(BigDecimal.valueOf(116.0));
        task.setPickupLatitude(BigDecimal.valueOf(39.0));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        when(orgFeign.list(any(), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> results = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));

        assertTrue(results.get(0).candidates().isEmpty());
    }

    @Test
    @DisplayName("卸货锚点落在窗口内 → 产 DELIVERY 候选")
    void deliveryAnchorInsideWindowProducesCandidate() {
        TaskTransport task = task(13L);
        task.setPlanDeliveryTime(LocalDateTime.of(2027, 1, 1, 10, 15));
        task.setDeliverLongitude(BigDecimal.valueOf(116.5));
        task.setDeliverLatitude(BigDecimal.valueOf(39.5));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        when(orgFeign.list(any(), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> results = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.5, 39.5));

        assertEquals(1, results.get(0).candidates().size());
        assertEquals("DELIVERY", results.get(0).candidates().get(0).phase());
    }

    @Test
    @DisplayName("停留中心 500m 内有网点 → nearStation=true；auth 返回空 → false")
    void stationCoverageUsesRadius() {
        TaskTransport task = task(14L);
        task.setPlanPickUpTime(LocalDateTime.of(2027, 1, 1, 10, 30));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        // 经度 0.0001° ≈ 8.6m
        when(orgFeign.list(eq(4), any(), any(), any(), any()))
                .thenReturn(List.of(org(116.0001, 39.0)));
        when(orgFeign.list(eq(5), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> hit = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));
        assertTrue(hit.get(0).nearStation());

        when(orgFeign.list(eq(4), any(), any(), any(), any())).thenReturn(Collections.emptyList());
        List<StayLoadWindowResult> miss = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));
        assertFalse(miss.get(0).nearStation());
    }

    @Test
    @DisplayName("查询区间取全部窗口的最小 start 与最大 end")
    void queryRangeSpanningAllWindows() {
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(Collections.emptyList());
        when(orgFeign.list(any(), any(), any(), any(), any())).thenReturn(Collections.emptyList());
        StayLoadContextQuery multi = new StayLoadContextQuery(TENANT_ID, TRUCK_ID, List.of(
                new StayLoadContextQuery.Window(FMT.format(LocalDateTime.of(2027, 1, 1, 14, 0)),
                        FMT.format(LocalDateTime.of(2027, 1, 1, 15, 0)), 116.0, 39.0),
                new StayLoadContextQuery.Window(FMT.format(LocalDateTime.of(2027, 1, 1, 10, 0)),
                        FMT.format(LocalDateTime.of(2027, 1, 1, 11, 0)), 116.0, 39.0)));

        List<StayLoadWindowResult> results = service.loadContext(multi);

        assertEquals(2, results.size());
        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> to = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).selectStayAnchors(eq(TENANT_ID), eq(TRUCK_ID), from.capture(), to.capture());
        assertEquals(LocalDateTime.of(2027, 1, 1, 10, 0), from.getValue());
        assertEquals(LocalDateTime.of(2027, 1, 1, 15, 0), to.getValue());
    }

    @Test
    @DisplayName("候选携带任务归属订单号（任务→运单→oms_order.order_no）")
    void candidateCarriesOrderNo() {
        TaskTransport task = task(21L);
        task.setPlanPickUpTime(LocalDateTime.of(2027, 1, 1, 10, 30));
        task.setPickupLongitude(BigDecimal.valueOf(116.0));
        task.setPickupLatitude(BigDecimal.valueOf(39.0));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        when(mapper.selectOrderNosByTaskIds(eq(TENANT_ID), any()))
                .thenReturn(Collections.singletonList(new Object[]{21L, "DEMO-ORD-1"}));
        when(orgFeign.list(any(), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> results = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));

        assertEquals(1, results.get(0).candidates().size());
        assertEquals("DEMO-ORD-1", results.get(0).candidates().get(0).orderNo());
    }

    @Test
    @DisplayName("任务→订单解析失败 → 候选照常产出、订单号为 null（增强项降级）")
    void orderResolveFailureDoesNotBlockCandidates() {
        TaskTransport task = task(22L);
        task.setPlanPickUpTime(LocalDateTime.of(2027, 1, 1, 10, 30));
        task.setPickupLongitude(BigDecimal.valueOf(116.0));
        task.setPickupLatitude(BigDecimal.valueOf(39.0));
        when(mapper.selectStayAnchors(any(), any(), any(), any())).thenReturn(List.of(task));
        when(mapper.selectOrderNosByTaskIds(eq(TENANT_ID), any()))
                .thenThrow(new RuntimeException("db down"));
        when(orgFeign.list(any(), any(), any(), any(), any())).thenReturn(Collections.emptyList());

        List<StayLoadWindowResult> results = service.loadContext(
                query(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDateTime.of(2027, 1, 1, 11, 0), 116.0, 39.0));

        assertEquals(1, results.get(0).candidates().size());
        assertNull(results.get(0).candidates().get(0).orderNo());
    }
}
