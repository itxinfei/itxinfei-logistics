/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：末端路径（TSP）重算服务测试
 */
package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.OptimizerTerminalRouteResponse;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
import com.itxinfei.logistics.DTO.TerminalRouteResult;
import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import com.itxinfei.logistics.enums.TerminalRouteStatus;
import com.itxinfei.logistics.feign.OptimizerTerminalRouteFeign;
import com.itxinfei.logistics.feign.WorkCourierRouteFeign;
import com.itxinfei.logistics.feign.WorkTerminalRouteSnapshotFeign;
import com.itxinfei.logistics.metrics.TerminalRouteMetrics;
import com.itxinfei.logistics.service.ITerminalRouteService;
import com.itxinfei.logistics.service.TerminalRouteSolver;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 锁三件事：optimizer 失败必须降级本地贪心且仍回写；点数不足不得写库；
 * optimizer 成功时必须采用它给出的顺序（不能自作主张再排一遍）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("末端路径重算")
class TerminalRouteServiceImplTest {

    private WorkCourierRouteFeign workFeign;
    private OptimizerTerminalRouteFeign optimizerFeign;
    private WorkTerminalRouteSnapshotFeign snapshotFeign;
    private SimpleMeterRegistry metricsRegistry;
    private TerminalRouteServiceImpl service;

    @BeforeEach
    void setUp() {
        workFeign = mock(WorkCourierRouteFeign.class);
        optimizerFeign = mock(OptimizerTerminalRouteFeign.class);
        snapshotFeign = mock(WorkTerminalRouteSnapshotFeign.class);
        BaiduGeoClient geoClient = mock(BaiduGeoClient.class);
        // 百度一律返回 null → 矩阵走直线概算，测试不依赖外部服务
        when(geoClient.drivingDistance(any(), any())).thenReturn(null);

        service = new TerminalRouteServiceImpl();
        ReflectionTestUtils.setField(service, "workCourierRouteFeign", workFeign);
        ReflectionTestUtils.setField(service, "optimizerTerminalRouteFeign", optimizerFeign);
        ReflectionTestUtils.setField(service, "workTerminalRouteSnapshotFeign", snapshotFeign);
        ReflectionTestUtils.setField(service, "terminalRouteSolver", new TerminalRouteSolver());
        ReflectionTestUtils.setField(service, "baiduGeoClient", geoClient);
        metricsRegistry = new SimpleMeterRegistry();
        ReflectionTestUtils.setField(service, "terminalRouteMetrics",
                new TerminalRouteMetrics(metricsRegistry));
    }

    @Test
    @DisplayName("optimizer 返回 FAILED 时降级本地贪心，仍然完成回写")
    void shouldFallbackToLocalGreedyWhenOptimizerFailed() {
        when(workFeign.listCourierRoutePoints(7L)).thenReturn(points());
        when(optimizerFeign.solveTerminalRoute(any()))
                .thenReturn(new OptimizerTerminalRouteResponse("r1", "0", List.of(), 0L,
                        "OR_TOOLS", "FAILED", "native lib unavailable", null, 1L));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);

        TerminalRouteResult result = service.recalculate(7L, ITerminalRouteService.REASON_MANUAL);

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals("LOCAL_GREEDY", result.getEngine());
        assertEquals(TerminalRouteSolver.ALGORITHM_GREEDY_2OPT, result.getAlgorithm());
        assertEquals(3, result.getSolvedPoints());
        assertEquals(3, result.getUpdatedTasks());

        List<TerminalRoutePlanPointDTO> plan = capturePlan();
        assertEquals(3, plan.size());
        // seq 必须从 1 连续编号，且每个任务只出现一次
        assertEquals(List.of(1, 2, 3), plan.stream().map(TerminalRoutePlanPointDTO::getSeq).sorted().toList());
        assertEquals(3, plan.stream().map(TerminalRoutePlanPointDTO::getTaskId).distinct().count());
        assertTrue(plan.stream().allMatch(p -> p.getPlannedArriveTime() != null));
    }

    @Test
    @DisplayName("偏离触发路径真实打点：原因/耗时/引擎/距离都可读（《113》未做清单第 6 条）")
    void shouldRecordMetricsOnDeviateTrigger() {
        when(workFeign.listCourierRoutePoints(7L)).thenReturn(points());
        when(optimizerFeign.solveTerminalRoute(any()))
                .thenReturn(new OptimizerTerminalRouteResponse("r3", "0", List.of(), 0L,
                        "OR_TOOLS", "FAILED", "native lib unavailable", null, 1L));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);

        TerminalRouteResult result = service.recalculate(7L, ITerminalRouteService.REASON_DEVIATE);

        assertEquals(1.0, metricsRegistry.get("tms.terminal.route.triggered")
                .tag("reason", "COURIER_ROUTE_DEVIATE").counter().count(), "偏离原因应单独计数");
        assertEquals(1, metricsRegistry.get("tms.terminal.route.solve.millis")
                .summary().count(), "求解耗时应记 1 条");
        assertEquals(1.0, metricsRegistry.get("tms.terminal.route.solved")
                .tag("engine", "LOCAL_GREEDY").counter().count(), "降级引擎应计入 solved");
        assertEquals((double) result.getTotalMeters(),
                metricsRegistry.get("tms.terminal.route.meters").summary().totalAmount(),
                0.001, "总距离应与回写结果一致");
    }

    @Test
    @DisplayName("带坐标的点不足 2 个时不写库")
    void shouldSkipWhenNotEnoughCoordinates() {
        List<CourierRoutePointDTO> onlyOne = new ArrayList<>();
        onlyOne.add(point(11L, "116.40", "39.90"));
        when(workFeign.listCourierRoutePoints(8L)).thenReturn(onlyOne);

        TerminalRouteResult result = service.recalculate(8L, ITerminalRouteService.REASON_DEVIATE);

        assertEquals(TerminalRouteStatus.NOT_ENOUGH_POINTS, result.getStatus());
        verify(workFeign, never()).saveCourierRoutePlan(anyLong(), any());
        verify(optimizerFeign, never()).solveTerminalRoute(any());
    }

    @Test
    @DisplayName("optimizer 成功时按它的顺序回写")
    void shouldUseOptimizerOrderWhenSolved() {
        when(workFeign.listCourierRoutePoints(9L)).thenReturn(points());
        // 故意给一个非直觉顺序，验证 dispatch 不自己再排一遍
        when(optimizerFeign.solveTerminalRoute(any()))
                .thenReturn(new OptimizerTerminalRouteResponse("r2", "0", List.of(0, 2, 1), 8L,
                        "OR_TOOLS", "SOLVED", "ok", 4, 12L));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);

        TerminalRouteResult result = service.recalculate(9L, ITerminalRouteService.REASON_MANUAL);

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals("OR_TOOLS", result.getEngine());
        assertEquals(8L, result.getTotalMeters());

        List<TerminalRoutePlanPointDTO> plan = capturePlan();
        // points() 顺序为 task 11/22/33，optimizer 给出下标 [0,2,1] → 11→1、33→2、22→3
        assertEquals(11L, taskIdOfSeq(plan, 1));
        assertEquals(33L, taskIdOfSeq(plan, 2));
        assertEquals(22L, taskIdOfSeq(plan, 3));
    }

    @Test
    @DisplayName("optimizer 调用抛异常同样降级，不把异常抛给触发方")
    void shouldSwallowOptimizerException() {
        when(workFeign.listCourierRoutePoints(10L)).thenReturn(points());
        when(optimizerFeign.solveTerminalRoute(any())).thenThrow(new RuntimeException("connection refused"));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);

        TerminalRouteResult result = service.recalculate(10L, ITerminalRouteService.REASON_DEVIATE);

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals("LOCAL_GREEDY", result.getEngine());
    }

    @Test
    @DisplayName("courierId 为空直接失败，不发起任何远程调用")
    void shouldFailFastOnBlankCourier() {
        TerminalRouteResult result = service.recalculate(null, ITerminalRouteService.REASON_MANUAL);

        assertEquals(TerminalRouteStatus.FAILED, result.getStatus());
        assertNull(result.getCourierId());
        verify(workFeign, never()).listCourierRoutePoints(any());
    }

    @Test
    @DisplayName("排线成功后写当日快照：seq 连续、stationId 取多数网点、algorithm 随引擎")
    void shouldWriteSnapshotAfterPlanSaved() {
        when(workFeign.listCourierRoutePoints(11L)).thenReturn(points());
        when(optimizerFeign.solveTerminalRoute(any()))
                .thenReturn(new OptimizerTerminalRouteResponse("r3", "0", List.of(0, 2, 1), 8L,
                        "OR_TOOLS", "SOLVED", "ok", 4, 12L));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);
        when(snapshotFeign.upsert(any())).thenReturn(1);

        TerminalRouteResult result = service.recalculate(11L, ITerminalRouteService.REASON_MANUAL);

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        ArgumentCaptor<TerminalRouteSnapshotDTO> captor =
                ArgumentCaptor.forClass(TerminalRouteSnapshotDTO.class);
        verify(snapshotFeign).upsert(captor.capture());
        TerminalRouteSnapshotDTO snapshot = captor.getValue();
        assertEquals(11L, snapshot.getCourierId());
        assertEquals(LocalDate.now(), snapshot.getDate());
        // 网点 100 两票、200 一票 → 起点镇取 100
        assertEquals(100L, snapshot.getStationId());
        assertEquals(4, snapshot.getAlgorithm());
        assertEquals(8, snapshot.getTotalMeters());
        // 顺序 [0,2,1] → 任务 11、33、22，seq 从 1 连续
        assertEquals(List.of(1, 2, 3),
                snapshot.getPoints().stream().map(TerminalRouteSnapshotDTO.Point::getSeq).toList());
        assertEquals(List.of(11L, 33L, 22L),
                snapshot.getPoints().stream().map(TerminalRouteSnapshotDTO.Point::getOrderId).toList());
        assertTrue(snapshot.getPoints().stream().allMatch(p -> p.getLat() != null && p.getLng() != null));
    }

    @Test
    @DisplayName("快照写入失败不影响排线结果（离线包缺一份不该让排线失败）")
    void shouldIgnoreSnapshotFailure() {
        when(workFeign.listCourierRoutePoints(12L)).thenReturn(points());
        when(optimizerFeign.solveTerminalRoute(any())).thenThrow(new RuntimeException("optimizer down"));
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);
        when(snapshotFeign.upsert(any())).thenThrow(new RuntimeException("work down"));

        TerminalRouteResult result = service.recalculate(12L, ITerminalRouteService.REASON_MANUAL);

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals("LOCAL_GREEDY", result.getEngine());
        assertEquals(3, result.getUpdatedTasks());
    }

    @Test
    @DisplayName("人工调序：按给定顺序落 seq 1..n，engine=MANUAL、快照 adjusted=1")
    void shouldApplyManualOrder() {
        when(workFeign.listCourierRoutePoints(13L)).thenReturn(points());
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);
        when(snapshotFeign.upsert(any())).thenReturn(2);

        TerminalRouteResult result = service.adjust(13L, List.of(33L, 11L, 22L));

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals("MANUAL", result.getEngine());
        assertEquals(5, result.getAlgorithm());
        assertEquals(3, result.getSolvedPoints());
        assertEquals(3, result.getUpdatedTasks());
        assertTrue(result.getTotalMeters() > 0L);
        // 人工调序既不求解也不额外调百度：顺序是人给的
        verify(optimizerFeign, never()).solveTerminalRoute(any());

        List<TerminalRoutePlanPointDTO> plan = capturePlan();
        assertEquals(33L, taskIdOfSeq(plan, 1));
        assertEquals(11L, taskIdOfSeq(plan, 2));
        assertEquals(22L, taskIdOfSeq(plan, 3));
        assertTrue(plan.stream().allMatch(p -> p.getPlannedArriveTime() != null));

        ArgumentCaptor<TerminalRouteSnapshotDTO> captor =
                ArgumentCaptor.forClass(TerminalRouteSnapshotDTO.class);
        verify(snapshotFeign).upsert(captor.capture());
        assertEquals(1, captor.getValue().getAdjusted());
        assertEquals(5, captor.getValue().getAlgorithm());
        assertEquals(List.of(1, 2, 3),
                captor.getValue().getPoints().stream().map(TerminalRouteSnapshotDTO.Point::getSeq).toList());
        assertEquals(List.of(33L, 11L, 22L),
                captor.getValue().getPoints().stream().map(TerminalRouteSnapshotDTO.Point::getOrderId).toList());
    }

    @Test
    @DisplayName("人工调序未列出的剩余任务按原顺序补在末尾，不把任务挤出路线")
    void shouldAppendUnlistedTasksAtTail() {
        when(workFeign.listCourierRoutePoints(14L)).thenReturn(points());
        when(workFeign.saveCourierRoutePlan(anyLong(), any())).thenReturn(3);

        TerminalRouteResult result = service.adjust(14L, List.of(22L));

        assertEquals(TerminalRouteStatus.SOLVED, result.getStatus());
        assertEquals(3, result.getSolvedPoints());
        List<TerminalRoutePlanPointDTO> plan = capturePlan();
        assertEquals(List.of(22L, 11L, 33L),
                List.of(taskIdOfSeq(plan, 1), taskIdOfSeq(plan, 2), taskIdOfSeq(plan, 3)));
    }

    @Test
    @DisplayName("顺序里混入别人的任务整单拒绝，不回写也不写快照")
    void shouldRejectForeignTaskId() {
        when(workFeign.listCourierRoutePoints(15L)).thenReturn(points());

        TerminalRouteResult result = service.adjust(15L, List.of(11L, 999L));

        assertEquals(TerminalRouteStatus.FAILED, result.getStatus());
        assertTrue(result.getMessage().contains("999"));
        verify(workFeign, never()).saveCourierRoutePlan(anyLong(), any());
        verify(snapshotFeign, never()).upsert(any());
    }

    @Test
    @DisplayName("人工调序顺序为空直接失败，不发起任何远程调用")
    void shouldFailOnEmptyTaskIds() {
        TerminalRouteResult result = service.adjust(16L, List.of());

        assertEquals(TerminalRouteStatus.FAILED, result.getStatus());
        verify(workFeign, never()).listCourierRoutePoints(any());
    }

    @SuppressWarnings("unchecked")
    private List<TerminalRoutePlanPointDTO> capturePlan() {
        ArgumentCaptor<List<TerminalRoutePlanPointDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(workFeign).saveCourierRoutePlan(anyLong(), captor.capture());
        return captor.getValue();
    }

    private Long taskIdOfSeq(List<TerminalRoutePlanPointDTO> plan, int seq) {
        return plan.stream()
                .filter(p -> p.getSeq() == seq)
                .findFirst()
                .orElseThrow()
                .getTaskId();
    }

    /**
     * 三角形三个停靠点：A(116.40,39.90) B(116.40,39.93) C(116.44,39.90)。
     * 网点 100 占两票、200 占一票，用于验证快照 stationId 取多数；订单 ID 与任务 ID 同值便于断言。
     */
    private List<CourierRoutePointDTO> points() {
        List<CourierRoutePointDTO> points = new ArrayList<>();
        points.add(point(11L, 11L, 100L, "116.40", "39.90"));
        points.add(point(22L, 22L, 100L, "116.40", "39.93"));
        points.add(point(33L, 33L, 200L, "116.44", "39.90"));
        return points;
    }

    private CourierRoutePointDTO point(Long taskId, String lng, String lat) {
        return point(taskId, taskId, null, lng, lat);
    }

    private CourierRoutePointDTO point(Long taskId, Long orderId, Long orgId, String lng, String lat) {
        CourierRoutePointDTO dto = new CourierRoutePointDTO();
        dto.setTaskId(taskId);
        dto.setOrderId(orderId);
        dto.setOrgId(orgId);
        dto.setLng(lng);
        dto.setLat(lat);
        return dto;
    }
}
