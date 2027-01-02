package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.LoadPlanStopDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.SysOrgProjection;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStop;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStopOrder;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanStopMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanStopOrderMapper;
import com.itxinfei.logistics.mapper.SysOrgProjectionMapper;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FTL-01 整车多点装卸单测（纯 Mockito，不启容器、不连库）。
 *
 * <p>覆盖的不变量：①生成序列＝一装一卸且全部订单挂点；②已打卡序列禁止重建/重排；
 * ③保存校验：订单必须在装车清单内、一单只能一装一卸、装点必须先于卸点、装货合计不超载重；
 * ④顺序执行：前面点未完成时不能跳着完成；⑤完成打卡按「已完成点」回写方案
 * loaded_* / 装载状态 / 载重利用率（幂等，跳点不计入）；⑥跳过必须填原因、到达不能重复。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class LoadPlanStopServiceImplTest {

    private static final Long PLAN_ID = 14572438294530L;
    private static final Long OPERATOR = 1000L;

    private WorkLoadPlanMapper planMapper;
    private WorkLoadPlanOrderMapper planOrderMapper;
    private WorkLoadPlanStopMapper stopMapper;
    private WorkLoadPlanStopOrderMapper stopOrderMapper;
    private SysOrgProjectionMapper orgMapper;
    private LoadPlanStopServiceImpl service;

    private final AtomicLong idSeq = new AtomicLong(900001L);

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanStop.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanStopOrder.class);
    }

    @BeforeEach
    void setUp() {
        planMapper = mock(WorkLoadPlanMapper.class);
        planOrderMapper = mock(WorkLoadPlanOrderMapper.class);
        stopMapper = mock(WorkLoadPlanStopMapper.class);
        stopOrderMapper = mock(WorkLoadPlanStopOrderMapper.class);
        orgMapper = mock(SysOrgProjectionMapper.class);

        service = new LoadPlanStopServiceImpl();
        ReflectionTestUtils.setField(service, "planMapper", planMapper);
        ReflectionTestUtils.setField(service, "planOrderMapper", planOrderMapper);
        ReflectionTestUtils.setField(service, "stopMapper", stopMapper);
        ReflectionTestUtils.setField(service, "stopOrderMapper", stopOrderMapper);
        ReflectionTestUtils.setField(service, "orgMapper", orgMapper);
        // 状态机真源：纯逻辑组件，直接注入真实实例，测试才真正验证流转合法性
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());

        // 停靠点机构名补全：sys_org 只读投影（202 上海转运中心 / 205 杭州转运中心）
        when(orgMapper.selectBatchIds(any())).thenAnswer(inv -> {
            List<SysOrgProjection> orgs = new ArrayList<>();
            for (Object id : (java.util.Collection<?>) inv.getArgument(0)) {
                SysOrgProjection org = new SysOrgProjection();
                org.setId((Long) id);
                org.setName(202L == (Long) id ? "上海转运中心" : "杭州转运中心");
                orgs.add(org);
            }
            return orgs;
        });

        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setId(PLAN_ID);
        plan.setPlanNo("PL-FTL-01");
        plan.setStatus(WorkLoadPlan.STATUS_LOADING);
        plan.setStartOrgId(202L);
        plan.setEndOrgId(205L);
        plan.setAllowableLoad(new BigDecimal("25000"));
        plan.setAllowableVolume(new BigDecimal("60"));
        plan.setPlannedWeight(new BigDecimal("18500"));
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan);

        // insert 时补 ID，模拟数据库自增主键回填
        when(stopMapper.insert(ArgumentMatchers.<WorkLoadPlanStop>any())).thenAnswer(inv -> {
            WorkLoadPlanStop s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(idSeq.incrementAndGet());
            }
            return 1;
        });
        when(stopOrderMapper.insert(ArgumentMatchers.<WorkLoadPlanStopOrder>any())).thenReturn(1);
        when(planMapper.updateById(ArgumentMatchers.<WorkLoadPlan>any())).thenReturn(1);
    }

    // ============================ 造数据 ============================

    private WorkLoadPlanOrder planOrder(long orderId, long transportOrderId,
                                        Integer qty, String weight, String volume) {
        WorkLoadPlanOrder r = new WorkLoadPlanOrder();
        r.setPlanId(PLAN_ID);
        r.setOrderId(orderId);
        r.setTransportOrderId(transportOrderId);
        r.setCargoName("货物-" + orderId);
        r.setPlannedQuantity(qty);
        r.setPlannedWeight(weight == null ? null : new BigDecimal(weight));
        r.setPlannedVolume(volume == null ? null : new BigDecimal(volume));
        return r;
    }

    private void givenPlanOrders(WorkLoadPlanOrder... rows) {
        when(planOrderMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanOrder>>any()))
                .thenReturn(new ArrayList<>(List.of(rows)));
    }

    private WorkLoadPlanStop stop(String id, int seq, int type, int status) {
        WorkLoadPlanStop s = new WorkLoadPlanStop();
        s.setId(Long.valueOf(id));
        s.setPlanId(PLAN_ID);
        s.setSeq(seq);
        s.setStopType(type);
        s.setOrgId((long) (200 + seq));
        s.setStatus(status);
        return s;
    }

    private WorkLoadPlanStopOrder stopOrder(long stopId, long orderId, int action,
                                            Integer qty, String weight, String volume) {
        WorkLoadPlanStopOrder r = new WorkLoadPlanStopOrder();
        r.setPlanId(PLAN_ID);
        r.setStopId(stopId);
        r.setOrderId(orderId);
        r.setAction(action);
        r.setQuantity(qty);
        r.setWeight(weight == null ? null : new BigDecimal(weight));
        r.setVolume(volume == null ? null : new BigDecimal(volume));
        return r;
    }

    private void givenStops(WorkLoadPlanStop... stops) {
        when(stopMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanStop>>any()))
                .thenReturn(new ArrayList<>(List.of(stops)));
        for (WorkLoadPlanStop s : stops) {
            when(stopMapper.selectById(s.getId())).thenReturn(s);
        }
    }

    private void givenStopOrders(WorkLoadPlanStopOrder... rows) {
        when(stopOrderMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanStopOrder>>any()))
                .thenReturn(new ArrayList<>(List.of(rows)));
    }

    private LoadPlanStopDTO stopDto(int type, Long orgId, LoadPlanStopDTO.Item... items) {
        LoadPlanStopDTO dto = new LoadPlanStopDTO();
        dto.setStopType(type);
        dto.setOrgId(orgId);
        dto.setItems(new ArrayList<>(List.of(items)));
        return dto;
    }

    private LoadPlanStopDTO.Item item(long orderId, int action) {
        LoadPlanStopDTO.Item i = new LoadPlanStopDTO.Item();
        i.setOrderId(orderId);
        i.setAction(action);
        return i;
    }

    private LoadPlanStopDTO.Item item(long orderId, int action, Integer qty, String weight) {
        LoadPlanStopDTO.Item i = item(orderId, action);
        i.setQuantity(qty);
        i.setWeight(weight == null ? null : new BigDecimal(weight));
        return i;
    }

    // ============================ 生成序列 ============================

    @Test
    @DisplayName("生成初始序列：装点 seq1 / 卸点 seq2，三单各两点挂满，件重体回落计划量")
    void generateCreatesOnePickupOneDelivery() {
        givenPlanOrders(
                planOrder(90103L, 803L, 3, "6500", "0.12"),
                planOrder(90104L, 804L, 4, "8000", "0.20"),
                planOrder(90105L, 805L, 2, "4000", "0.08"));
        givenStops();
        givenStopOrders();

        service.generate(PLAN_ID, false, OPERATOR);

        ArgumentCaptor<WorkLoadPlanStop> stopCap = ArgumentCaptor.forClass(WorkLoadPlanStop.class);
        verify(stopMapper, times(2)).insert(stopCap.capture());
        List<WorkLoadPlanStop> stops = stopCap.getAllValues();
        assertEquals(1, stops.get(0).getSeq());
        assertEquals(WorkLoadPlanStop.TYPE_PICKUP, stops.get(0).getStopType());
        assertEquals(202L, stops.get(0).getOrgId());
        assertEquals(2, stops.get(1).getSeq());
        assertEquals(WorkLoadPlanStop.TYPE_DELIVERY, stops.get(1).getStopType());
        assertEquals(205L, stops.get(1).getOrgId());
        // 机构名落库前由 sys_org 补齐，页面不再显示成「机构 202」
        assertEquals("上海转运中心", stops.get(0).getOrgName());
        assertEquals("杭州转运中心", stops.get(1).getOrgName());

        ArgumentCaptor<WorkLoadPlanStopOrder> itemCap = ArgumentCaptor.forClass(WorkLoadPlanStopOrder.class);
        verify(stopOrderMapper, times(6)).insert(itemCap.capture());
        long loadRows = itemCap.getAllValues().stream()
                .filter(r -> r.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD).count();
        long unloadRows = itemCap.getAllValues().stream()
                .filter(r -> r.getAction() == WorkLoadPlanStopOrder.ACTION_UNLOAD).count();
        assertEquals(3, loadRows);
        assertEquals(3, unloadRows);
        BigDecimal loadWeight = itemCap.getAllValues().stream()
                .filter(r -> r.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD)
                .map(WorkLoadPlanStopOrder::getWeight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("18500").compareTo(loadWeight));
    }

    @Test
    @DisplayName("已有打卡记录的序列：重建被拒（保护现场事实）")
    void generateRejectsAfterCheckin() {
        givenStops(stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_DONE));
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));

        XfException e = assertThrows(XfException.class, () -> service.generate(PLAN_ID, true, OPERATOR));
        assertTrue(e.getMessage().contains("打卡记录"));
        verify(stopMapper, never()).insert(ArgumentMatchers.<WorkLoadPlanStop>any());
    }

    @Test
    @DisplayName("已有未打卡序列且未确认覆盖：409 拒重建，不静默丢失调度排好的顺序")
    void generateRejectsWithoutOverwrite() {
        givenStops(stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_PENDING));
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));

        XfException e = assertThrows(XfException.class, () -> service.generate(PLAN_ID, false, OPERATOR));
        assertEquals(409, e.getCode());
        verify(stopMapper, never()).insert(ArgumentMatchers.<WorkLoadPlanStop>any());
    }

    // ============================ 保存校验 ============================

    @Test
    @DisplayName("保存：订单不在装车清单 → 400")
    void saveRejectsForeignOrder() {
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));
        givenStops();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(99999L, 1)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(99999L, 2)));

        XfException e = assertThrows(XfException.class, () -> service.save(PLAN_ID, stops, OPERATOR));
        assertTrue(e.getMessage().contains("不在该配载方案的装车清单"));
    }

    @Test
    @DisplayName("保存：卸点排在装点前面 → 400（同一订单必须先装后卸）")
    void saveRejectsUnloadBeforeLoad() {
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));
        givenStops();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(90103L, 2)),
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(90103L, 1)));

        XfException e = assertThrows(XfException.class, () -> service.save(PLAN_ID, stops, OPERATOR));
        assertTrue(e.getMessage().contains("必须早于卸货点"));
    }

    @Test
    @DisplayName("保存：同一订单挂两个装点 → 400")
    void saveRejectsDuplicateLoadStop() {
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));
        givenStops();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(90103L, 1)),
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 203L, item(90103L, 1)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(90103L, 2)));

        XfException e = assertThrows(XfException.class, () -> service.save(PLAN_ID, stops, OPERATOR));
        assertTrue(e.getMessage().contains("多个装货点"));
    }

    @Test
    @DisplayName("保存：装货合计超过允许载重 → 400，并给出双方数值")
    void saveRejectsOverload() {
        givenPlanOrders(planOrder(90103L, 803L, 3, "30000", "0.12"));
        givenStops();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(90103L, 1)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(90103L, 2)));

        XfException e = assertThrows(XfException.class, () -> service.save(PLAN_ID, stops, OPERATOR));
        assertTrue(e.getMessage().contains("超过允许载重"));
        // 提示必须是人能读的十进制，不能出现 3E+4 这类科学计数
        assertTrue(e.getMessage().contains("30000"), "超载提示应为普通十进制：" + e.getMessage());
        assertFalse(e.getMessage().contains("E+"), "超载提示不应出现科学计数：" + e.getMessage());
    }

    @Test
    @DisplayName("保存：装货点里出现卸货动作 → 400")
    void saveRejectsWrongActionOnStopType() {
        givenPlanOrders(planOrder(90103L, 803L, 3, "6.5", "0.12"));
        givenStops();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(90103L, 2)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(90103L, 2)));

        XfException e = assertThrows(XfException.class, () -> service.save(PLAN_ID, stops, OPERATOR));
        assertTrue(e.getMessage().contains("装货点"));
    }

    @Test
    @DisplayName("保存三点：一装两卸，软删旧序列后按提交顺序落 seq 1..3")
    void saveMultiStopSequence() {
        givenPlanOrders(
                planOrder(90103L, 803L, 3, "6.5", "0.12"),
                planOrder(90104L, 804L, 4, "8.0", "0.20"));
        givenStops();
        givenStopOrders();

        List<LoadPlanStopDTO> stops = List.of(
                stopDto(WorkLoadPlanStop.TYPE_PICKUP, 202L, item(90103L, 1), item(90104L, 1)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 205L, item(90103L, 2)),
                stopDto(WorkLoadPlanStop.TYPE_DELIVERY, 206L, item(90104L, 2)));

        service.save(PLAN_ID, stops, OPERATOR);

        ArgumentCaptor<WorkLoadPlanStop> stopCap = ArgumentCaptor.forClass(WorkLoadPlanStop.class);
        verify(stopMapper, times(3)).insert(stopCap.capture());
        assertEquals(List.of(1, 2, 3), stopCap.getAllValues().stream().map(WorkLoadPlanStop::getSeq).toList());
        assertEquals(WorkLoadPlanStop.STATUS_PENDING, stopCap.getAllValues().get(0).getStatus());
        verify(stopMapper, times(1)).delete(ArgumentMatchers.<Wrapper<WorkLoadPlanStop>>any());
        verify(stopOrderMapper, times(1)).delete(ArgumentMatchers.<Wrapper<WorkLoadPlanStopOrder>>any());
        verify(stopOrderMapper, times(4)).insert(ArgumentMatchers.<WorkLoadPlanStopOrder>any());
    }

    // ============================ 现场打卡 ============================

    @Test
    @DisplayName("完成打卡：前面点未完成时被拒，并指出该先做第几个点")
    void completeRequiresSequentialOrder() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_PENDING);
        WorkLoadPlanStop s2 = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_PENDING);
        givenStops(s1, s2);
        givenStopOrders();

        XfException e = assertThrows(XfException.class, () -> service.complete(PLAN_ID, 7002L, null, OPERATOR));
        assertTrue(e.getMessage().contains("请先完成或跳过第 1 个停靠点"));
        verify(stopMapper, never()).updateById(ArgumentMatchers.<WorkLoadPlanStop>any());
    }

    @Test
    @DisplayName("完成三点后回写方案：已装 18.5t 满载、载重利用率 74.0%、已卸件数累计")
    void completeRecalculatesPlanTotals() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_DONE);
        WorkLoadPlanStop s2 = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_DONE);
        WorkLoadPlanStop s3 = stop("7003", 3, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_ARRIVED);
        givenStops(s1, s2, s3);
        givenStopOrders(
                stopOrder(7001L, 90103L, WorkLoadPlanStopOrder.ACTION_LOAD, 3, "6500", "0.12"),
                stopOrder(7001L, 90104L, WorkLoadPlanStopOrder.ACTION_LOAD, 4, "8000", "0.20"),
                stopOrder(7001L, 90105L, WorkLoadPlanStopOrder.ACTION_LOAD, 2, "4000", "0.08"),
                stopOrder(7002L, 90103L, WorkLoadPlanStopOrder.ACTION_UNLOAD, 3, "6500", "0.12"),
                stopOrder(7003L, 90104L, WorkLoadPlanStopOrder.ACTION_UNLOAD, 4, "8000", "0.20"),
                stopOrder(7003L, 90105L, WorkLoadPlanStopOrder.ACTION_UNLOAD, 2, "4000", "0.08"));

        Map<String, Object> vo = service.complete(PLAN_ID, 7003L, null, OPERATOR);

        assertNotNull(s3.getActualLeaveTime());
        assertNotNull(s3.getActualArriveTime(), "未到达直接完成时补实际到达时间");
        assertEquals(WorkLoadPlanStop.STATUS_DONE, s3.getStatus());
        assertEquals(OPERATOR, s3.getOperatorId());

        ArgumentCaptor<WorkLoadPlan> planCap = ArgumentCaptor.forClass(WorkLoadPlan.class);
        verify(planMapper, times(1)).updateById(planCap.capture());
        WorkLoadPlan updated = planCap.getValue();
        assertEquals(9, updated.getLoadedQuantity());
        assertEquals(0, new BigDecimal("18500").compareTo(updated.getLoadedWeight()));
        assertEquals(9, updated.getUnloadedQuantity());
        assertEquals(3, updated.getLoadingStatus(), "已达计划装载量 → 满载");
        assertEquals(0, new BigDecimal("74.0").compareTo(updated.getWeightUtilization()));

        assertTrue((Boolean) vo.get("allFinished"));
        assertEquals(3, vo.get("totalStops"));
        assertEquals(0, vo.get("pendingCount"));
    }

    @Test
    @DisplayName("跳过必须填原因；跳过点不计入装载汇总")
    void skipRequiresReason() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_PENDING);
        givenStops(s1);
        givenStopOrders();

        XfException e = assertThrows(XfException.class, () -> service.skip(PLAN_ID, 7001L, "  ", OPERATOR));
        assertTrue(e.getMessage().contains("必须填写原因"));

        service.skip(PLAN_ID, 7001L, "客户临时取消卸货", OPERATOR);
        assertEquals(WorkLoadPlanStop.STATUS_SKIPPED, s1.getStatus());
        assertEquals("客户临时取消卸货", s1.getSkipReason());

        ArgumentCaptor<WorkLoadPlan> planCap = ArgumentCaptor.forClass(WorkLoadPlan.class);
        verify(planMapper, times(1)).updateById(planCap.capture());
        assertEquals(0, planCap.getValue().getLoadedWeight().signum(), "跳点不产生装载量");
        assertEquals(1, planCap.getValue().getLoadingStatus());
    }

    @Test
    @DisplayName("到达打卡：非待执行状态重复到达被拒；待执行点写实际到达时间")
    void arriveOnlyFromPending() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_ARRIVED);
        givenStops(s1);
        givenStopOrders();

        // 已到达 → 已到达 不是合法流转，由状态机真源拒绝
        XfException e = assertThrows(XfException.class, () -> service.arrive(PLAN_ID, 7001L, null, OPERATOR));
        assertTrue(e.getMessage().contains("不能流转到"));

        WorkLoadPlanStop s2 = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_PENDING);
        givenStops(s1, s2);
        service.arrive(PLAN_ID, 7002L, null, OPERATOR);
        assertEquals(WorkLoadPlanStop.STATUS_ARRIVED, s2.getStatus());
        assertNotNull(s2.getActualArriveTime());
    }

    @Test
    @DisplayName("凭证：到达凭证与离点凭证分别落到各自列（FTL-01 规则② 每点独立记录时间与凭证）")
    void credentialsArePersistedPerStop() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_PENDING);
        WorkLoadPlanStop s2 = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_PENDING);
        givenStops(s1, s2);
        givenStopOrders();

        service.arrive(PLAN_ID, 7001L, "https://file/a1.jpg,https://file/a2.jpg", OPERATOR);
        assertEquals("https://file/a1.jpg,https://file/a2.jpg", s1.getArrivePicture());
        assertEquals(WorkLoadPlanStop.STATUS_ARRIVED, s1.getStatus());

        service.complete(PLAN_ID, 7001L, "https://file/l1.jpg", OPERATOR);
        assertEquals("https://file/l1.jpg", s1.getLeavePicture());
        assertEquals(WorkLoadPlanStop.STATUS_DONE, s1.getStatus());

        // 凭证为空白时不写入（不覆盖已有值，也不写空串）
        service.arrive(PLAN_ID, 7002L, "  ", OPERATOR);
        assertNull(s2.getArrivePicture());
    }

    @Test
    @DisplayName("状态机：终态点（已完成/已跳过）不能再完成或跳过，流转图直接拒绝")
    void terminalStopsRejectFurtherTransitions() {
        WorkLoadPlanStop done = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_DONE);
        WorkLoadPlanStop skipped = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_SKIPPED);
        givenStops(done, skipped);
        givenStopOrders();

        XfException e1 = assertThrows(XfException.class, () -> service.complete(PLAN_ID, 7001L, null, OPERATOR));
        assertTrue(e1.getMessage().contains("不能重复完成"));

        XfException e2 = assertThrows(XfException.class, () -> service.skip(PLAN_ID, 7002L, "临时取消", OPERATOR));
        assertTrue(e2.getMessage().contains("不能流转到"));
    }

    // ============================ 视图 ============================

    @Test
    @DisplayName("视图：currentSeq 指向第一个未终态点，已完成合计只算已完成点")
    void viewReportsProgress() {
        WorkLoadPlanStop s1 = stop("7001", 1, WorkLoadPlanStop.TYPE_PICKUP, WorkLoadPlanStop.STATUS_DONE);
        WorkLoadPlanStop s2 = stop("7002", 2, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_ARRIVED);
        WorkLoadPlanStop s3 = stop("7003", 3, WorkLoadPlanStop.TYPE_DELIVERY, WorkLoadPlanStop.STATUS_PENDING);
        givenStops(s1, s2, s3);
        givenPlanOrders(
                planOrder(90103L, 803L, 3, "6.5", "0.12"),
                planOrder(90104L, 804L, 4, "8.0", "0.20"));
        givenStopOrders(
                stopOrder(7001L, 90103L, WorkLoadPlanStopOrder.ACTION_LOAD, 3, "6.5", "0.12"),
                stopOrder(7001L, 90104L, WorkLoadPlanStopOrder.ACTION_LOAD, 4, "8.0", "0.20"),
                stopOrder(7002L, 90103L, WorkLoadPlanStopOrder.ACTION_UNLOAD, 3, "6.5", "0.12"),
                stopOrder(7003L, 90104L, WorkLoadPlanStopOrder.ACTION_UNLOAD, 4, "8.0", "0.20"));

        Map<String, Object> vo = service.list(PLAN_ID);

        assertEquals(3, vo.get("totalStops"));
        assertEquals(1, vo.get("doneCount"));
        assertEquals(2, vo.get("pendingCount"));
        assertEquals(2, vo.get("currentSeq"));
        assertFalse((Boolean) vo.get("allFinished"));
        assertEquals(7, vo.get("loadedQuantity"));
        assertEquals(0, new BigDecimal("14.5").compareTo((BigDecimal) vo.get("loadedWeight")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> stops = (List<Map<String, Object>>) vo.get("stops");
        assertEquals("装货", stops.get(0).get("stopTypeText"));
        assertEquals("已完成", stops.get(0).get("statusText"));
        assertEquals(1, stops.get(1).get("itemCount"));
        assertEquals("已到达", stops.get(1).get("statusText"));
    }

    @Test
    @DisplayName("空序列视图：stopsEmpty=true 且 allFinished=false（不能把空车当跑完）")
    void emptyViewIsNotFinished() {
        givenStops();
        givenStopOrders();
        givenPlanOrders();

        Map<String, Object> vo = service.list(PLAN_ID);
        assertTrue((Boolean) vo.get("stopsEmpty"));
        assertFalse((Boolean) vo.get("allFinished"));
        assertTrue(vo.get("currentSeq") == null);
    }
}
