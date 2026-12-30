/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 智能路径重算（《113》§SPEC-2/§SPEC-3）核心判定测试
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.RecalcResult;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.entity.RoutePlanVersionHistoryEntity;
import com.itxinfei.logistics.enums.RouteRecalcStatus;
import com.itxinfei.logistics.event.RouteRecalculatedEvent;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.service.IRoutePlanVersionHistoryService;
import com.itxinfei.logistics.service.IEventOutboxService;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 口径：机构级线路重选＋人工确认闭环。这里锁住四件事：
 * <ol>
 *   <li>触发后的结论分流（NO_PLAN / RATE_LIMITED / INVALID / NO_CANDIDATE / NOT_IMPROVED / PENDING）；</li>
 *   <li>接受阈值按「距离改善 20% 或耗时减少 10 分钟」任一满足；</li>
 *   <li>频控命中不查线路、Redis 故障降级放行；</li>
 *   <li>确认/驳回的状态前置校验（非待确认态必须拒）。</li>
 * </ol>
 */
@DisplayName("路径重算")
public class RouteRecalculationServiceImplTest {

    private static final Long PLAN_ID = 100L;
    private static final Long WORK_TASK_ID = 900L;
    private static final Long TRUCK_ID = 700L;
    private static final Long CURRENT_LINE_ID = 500L;
    private static final Long CANDIDATE_LINE_ID = 501L;

    private IRoutePlanService routePlanService;
    private IRoutePlanVersionHistoryService versionHistoryService;
    private IEventOutboxService eventOutboxService;
    private TransportLineFeign transportLineFeign;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private ObjectMapper objectMapper;
    private IRouteRecalculationService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, RoutePlanEntity.class);
    }

    @BeforeEach
    void setUp() {
        routePlanService = mock(IRoutePlanService.class);
        versionHistoryService = mock(IRoutePlanVersionHistoryService.class);
        eventOutboxService = mock(IEventOutboxService.class);
        transportLineFeign = mock(TransportLineFeign.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        objectMapper = mock(ObjectMapper.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        // 默认频控首次放行
        when(valueOperations.increment(anyString())).thenReturn(1L);
        // 生效留痕默认成功，避免每个用例重复打桩
        when(versionHistoryService.record(any(RoutePlanVersionHistoryEntity.class))).thenReturn(true);
        when(eventOutboxService.publish(any(EventPublishCmd.class))).thenReturn(true);

        service = new RouteRecalculationServiceImpl();
        ReflectionTestUtils.setField(service, "routePlanService", routePlanService);
        ReflectionTestUtils.setField(service, "versionHistoryService", versionHistoryService);
        ReflectionTestUtils.setField(service, "eventOutboxService", eventOutboxService);
        ReflectionTestUtils.setField(service, "transportLineFeign", transportLineFeign);
        ReflectionTestUtils.setField(service, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(service, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(service, "distanceImproveRatio", 0.20);
        ReflectionTestUtils.setField(service, "etaImproveMinutes", 10);
        ReflectionTestUtils.setField(service, "rateLimitCount", 2);
        ReflectionTestUtils.setField(service, "rateLimitMinutes", 10);
        ReflectionTestUtils.setField(service, "confirmWindowMinutes", 3);
        ReflectionTestUtils.setField(service, "scoringParams", "WEIGHTED");
    }

    @Test
    @DisplayName("任务与车辆都关联不到排线：NO_PLAN，且不查线路")
    void noPlan_whenNothingMatched() {
        when(routePlanService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        RecalcResult result = service.recalculate(WORK_TASK_ID, TRUCK_ID, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.NO_PLAN, result.getStatus());
        assertNull(result.getPlanId());
        verify(transportLineFeign, never()).fineById(anyString());
    }

    @Test
    @DisplayName("同一排线窗口内第 3 次触发：RATE_LIMITED，且不查线路")
    void rateLimited_onThirdTriggerInWindow() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(valueOperations.increment(anyString())).thenReturn(3L);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "ETA_DEVIATION", "延误");

        assertEquals(RouteRecalcStatus.RATE_LIMITED, result.getStatus());
        assertEquals(PLAN_ID, result.getPlanId());
        verify(transportLineFeign, never()).fineById(anyString());
    }

    @Test
    @DisplayName("排线缺少生效线路：INVALID")
    void invalid_whenPlanHasNoLine() {
        RoutePlanEntity plan = assignedPlan();
        plan.setLineId(null);
        when(routePlanService.list(any(Wrapper.class))).thenReturn(Collections.singletonList(plan));

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.INVALID, result.getStatus());
    }

    @Test
    @DisplayName("当前生效线路查不到（Feign 降级）：INVALID")
    void invalid_whenCurrentLineMissing() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString())).thenReturn(null);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.INVALID, result.getStatus());
    }

    @Test
    @DisplayName("起终点下只有当前线路，无候选：NO_CANDIDATE")
    void noCandidate_whenOnlyCurrentLineExists() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CURRENT_LINE_ID), "100", "120")));

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.NO_CANDIDATE, result.getStatus());
    }

    @Test
    @DisplayName("候选距离只改善 10%、耗时未改善：NOT_IMPROVED，不写建议")
    void notImproved_belowThreshold() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        // 90km：改善 10% < 20%；115min：仅减 5 分钟 < 10
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "90", "115")));

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.NOT_IMPROVED, result.getStatus());
        assertEquals(CURRENT_LINE_ID, result.getCurrentLineId());
        assertNull(result.getPendingLineId());
        verify(routePlanService, never()).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("候选里程 70km ≤ 阈值 80km：PENDING，回填建议线路与里程")
    void pending_whenDistanceImprovedEnough() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "70", "130")));
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏离 3.2km");

        assertEquals(RouteRecalcStatus.PENDING, result.getStatus());
        assertEquals(PLAN_ID, result.getPlanId());
        assertEquals(CURRENT_LINE_ID, result.getCurrentLineId());
        assertEquals(BigDecimal.valueOf(100), result.getCurrentDistance());
        assertEquals(CANDIDATE_LINE_ID, result.getPendingLineId());
        assertEquals(BigDecimal.valueOf(70), result.getPendingDistance());
        verify(routePlanService).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("里程相同但耗省 20 分钟：PENDING")
    void pending_whenTimeImprovedEnough() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "100", "100")));
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "ETA_DEVIATION", "预计晚点");

        assertEquals(RouteRecalcStatus.PENDING, result.getStatus());
        assertEquals(CANDIDATE_LINE_ID, result.getPendingLineId());
    }

    @Test
    @DisplayName("写建议时排线状态已被并发处理：INVALID")
    void invalid_whenStorePendingLostRace() {
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "70", "130")));
        when(routePlanService.update(any(Wrapper.class))).thenReturn(false);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.INVALID, result.getStatus());
        assertNull(result.getPendingLineId());
    }

    @Test
    @DisplayName("频控 Redis 故障：降级放行，正常产出建议")
    void redisDown_degradesAndStillProduces() {
        when(valueOperations.increment(anyString()))
                .thenThrow(new RuntimeException("redis down"));
        when(routePlanService.list(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(assignedPlan()));
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "70", "130")));
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);

        RecalcResult result = service.recalculate(WORK_TASK_ID, null, "DEVIATE_ROUTE", "偏航");

        assertEquals(RouteRecalcStatus.PENDING, result.getStatus());
    }

    @Test
    @DisplayName("确认：待确认态切生效成功")
    void confirm_success() {
        RoutePlanEntity plan = assignedPlan();
        plan.setRecalcStatus(1);
        plan.setPendingLineId(CANDIDATE_LINE_ID);
        plan.setPendingDistance(BigDecimal.valueOf(70));
        plan.setPendingReason("DEVIATE_ROUTE");
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);

        service.confirm(PLAN_ID, 7L);

        verify(routePlanService).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("确认：没有待确认建议时报错，不更新")
    void confirm_throwsWhenNoPending() {
        RoutePlanEntity plan = assignedPlan();
        plan.setRecalcStatus(0);
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);

        assertThrows(XfException.class, () -> service.confirm(PLAN_ID, 7L));
        verify(routePlanService, never()).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("确认：CAS 失败（已被别人处理）时报错")
    void confirm_throwsWhenCasFails() {
        RoutePlanEntity plan = assignedPlan();
        plan.setRecalcStatus(1);
        plan.setPendingLineId(CANDIDATE_LINE_ID);
        plan.setPendingDistance(BigDecimal.valueOf(70));
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);
        when(routePlanService.update(any(Wrapper.class))).thenReturn(false);

        assertThrows(XfException.class, () -> service.confirm(PLAN_ID, 7L));
    }

    @Test
    @DisplayName("驳回：非待确认态报错")
    void reject_throwsWhenNotPending() {
        RoutePlanEntity plan = assignedPlan();
        plan.setRecalcStatus(2);
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);

        assertThrows(XfException.class, () -> service.reject(PLAN_ID, 7L, "原线路更熟"));
    }

    @Test
    @DisplayName("手动重算：排线未指派（草稿/已取消）：NOT_ASSIGNED，不查线路")
    void recalculateByPlan_whenNotAssigned() {
        RoutePlanEntity plan = assignedPlan();
        plan.setStatus(RoutePlanEntity.STATUS_DRAFT);
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);

        RecalcResult result = service.recalculateByPlan(PLAN_ID, 7L);

        assertEquals(RouteRecalcStatus.NOT_ASSIGNED, result.getStatus());
        assertEquals(PLAN_ID, result.getPlanId());
        verify(transportLineFeign, never()).fineById(anyString());
        verify(routePlanService, never()).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("手动重算：已指派 + 候选明显更优：PENDING（写入建议，原因 MANUAL）")
    void recalculateByPlan_manualProducesPending() {
        when(routePlanService.getById(PLAN_ID)).thenReturn(assignedPlan());
        when(transportLineFeign.fineById(anyString()))
                .thenReturn(line(String.valueOf(CURRENT_LINE_ID), "100", "120"));
        when(transportLineFeign.list(any(TransportLineDto.class)))
                .thenReturn(Collections.singletonList(
                        line(String.valueOf(CANDIDATE_LINE_ID), "70", "130")));
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);

        RecalcResult result = service.recalculateByPlan(PLAN_ID, 7L);

        assertEquals(RouteRecalcStatus.PENDING, result.getStatus());
        assertEquals(PLAN_ID, result.getPlanId());
        assertEquals(CANDIDATE_LINE_ID, result.getPendingLineId());
        verify(routePlanService).update(any(Wrapper.class));
    }

    @Test
    @DisplayName("确认生效：写版本历史（旧→新线路、版本号）并经 outbox 发 ROUTE_RECALCULATED")
    void confirm_recordsHistoryAndPublishesEvent() throws Exception {
        RoutePlanEntity plan = assignedPlan();
        plan.setRecalcStatus(1);
        plan.setPendingLineId(CANDIDATE_LINE_ID);
        plan.setPendingDistance(BigDecimal.valueOf(70));
        plan.setPendingEstimatedTime(85);
        plan.setPendingReason("DEVIATE_ROUTE");
        plan.setTotalDistance(BigDecimal.valueOf(100));
        plan.setRouteVersion(1);
        plan.setPlanNo("RP20261230001");
        when(routePlanService.getById(PLAN_ID)).thenReturn(plan);
        when(routePlanService.update(any(Wrapper.class))).thenReturn(true);
        when(objectMapper.writeValueAsString(any(RouteRecalculatedEvent.class)))
                .thenReturn("{\"routePlanId\":100,\"newLineId\":501}");

        service.confirm(PLAN_ID, 7L);

        ArgumentCaptor<RoutePlanVersionHistoryEntity> historyCaptor =
                ArgumentCaptor.forClass(RoutePlanVersionHistoryEntity.class);
        verify(versionHistoryService).record(historyCaptor.capture());
        RoutePlanVersionHistoryEntity history = historyCaptor.getValue();
        assertEquals(PLAN_ID, history.getRoutePlanId());
        assertEquals(Integer.valueOf(2), history.getRouteVersion());
        assertEquals(CURRENT_LINE_ID, history.getOldLineId());
        assertEquals(CANDIDATE_LINE_ID, history.getNewLineId());

        ArgumentCaptor<EventPublishCmd> cmdCaptor = ArgumentCaptor.forClass(EventPublishCmd.class);
        verify(eventOutboxService).publish(cmdCaptor.capture());
        EventPublishCmd cmd = cmdCaptor.getValue();
        assertEquals(RouteRecalculatedEvent.EVENT_TYPE, cmd.getEventType());
        assertEquals("{\"routePlanId\":100,\"newLineId\":501}", cmd.getPayload());
    }

    private RoutePlanEntity assignedPlan() {
        RoutePlanEntity plan = new RoutePlanEntity();
        plan.setId(PLAN_ID);
        plan.setWorkTaskId(WORK_TASK_ID);
        plan.setAssignTruckId(TRUCK_ID);
        plan.setStatus(RoutePlanEntity.STATUS_ASSIGNED);
        plan.setLineId(CURRENT_LINE_ID);
        plan.setStartOrgId(1L);
        plan.setEndOrgId(2L);
        return plan;
    }

    private TransportLineDto line(String id, String distanceKm, String minutes) {
        TransportLineDto dto = new TransportLineDto();
        dto.setId(id);
        dto.setStartAgencyId("1");
        dto.setEndAgencyId("2");
        dto.setDistance(new BigDecimal(distanceKm));
        dto.setEstimatedTime(new BigDecimal(minutes));
        dto.setStatus(1);
        return dto;
    }
}
