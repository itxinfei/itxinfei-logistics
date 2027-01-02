package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanFreight;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanFreightMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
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
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * POD-07 零担拼车运费拆分单测（纯 Mockito，不启容器、不连库）。
 *
 * <p>覆盖四个不变量：①按件/按重比例正确；②Σ分摊额恒等于整车运费（尾差由末单吸收）；
 * ③权重全缺时降级 EQUAL 且标注原因；④重算＝软删旧批次 + 插新批次，预览不写库。
 * 另覆盖已装优先／计划回落、同订单多运单合并、方案不存在与已取消两条门禁。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class LoadPlanFreightServiceImplTest {

    private static final Long PLAN_ID = 7788990011223L;
    private static final Long OPERATOR = 1000L;

    private WorkLoadPlanMapper planMapper;
    private WorkLoadPlanOrderMapper planOrderMapper;
    private WorkLoadPlanFreightMapper freightMapper;
    private LoadPlanFreightServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanFreight.class);
    }

    @BeforeEach
    void setUp() {
        planMapper = mock(WorkLoadPlanMapper.class);
        planOrderMapper = mock(WorkLoadPlanOrderMapper.class);
        freightMapper = mock(WorkLoadPlanFreightMapper.class);

        service = new LoadPlanFreightServiceImpl();
        ReflectionTestUtils.setField(service, "planMapper", planMapper);
        ReflectionTestUtils.setField(service, "planOrderMapper", planOrderMapper);
        ReflectionTestUtils.setField(service, "freightMapper", freightMapper);

        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setId(PLAN_ID);
        plan.setStatus(WorkLoadPlan.STATUS_LOADING);
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan);
    }

    /** 装车清单行：orderId 必填，已装量与计划量按需给 */
    private WorkLoadPlanOrder row(long orderId, long transportOrderId,
                                  Integer loadedQty, Integer plannedQty,
                                  String loadedWeight, String plannedWeight) {
        WorkLoadPlanOrder r = new WorkLoadPlanOrder();
        r.setPlanId(PLAN_ID);
        r.setOrderId(orderId);
        r.setTransportOrderId(transportOrderId);
        r.setLoadedQuantity(loadedQty);
        r.setPlannedQuantity(plannedQty);
        r.setLoadedWeight(loadedWeight == null ? null : new BigDecimal(loadedWeight));
        r.setPlannedWeight(plannedWeight == null ? null : new BigDecimal(plannedWeight));
        return r;
    }

    private void givenOrders(WorkLoadPlanOrder... rows) {
        when(planOrderMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanOrder>>any()))
                .thenReturn(new ArrayList<>(Arrays.asList(rows)));
        when(freightMapper.insert(ArgumentMatchers.<WorkLoadPlanFreight>any())).thenReturn(1);
    }

    @SuppressWarnings("unchecked")
    private List<WorkLoadPlanFreight> captureInserted(int expected) {
        ArgumentCaptor<WorkLoadPlanFreight> captor = ArgumentCaptor.forClass(WorkLoadPlanFreight.class);
        verify(freightMapper, times(expected)).insert(captor.capture());
        return captor.getAllValues();
    }

    private BigDecimal sum(List<WorkLoadPlanFreight> items) {
        return items.stream()
                .map(WorkLoadPlanFreight::getShareAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("按件数拆分：1/2/7 件＋整车 100 元 → 10/20/70，合计精确 100")
    void allocateByQuantity() {
        givenOrders(
                row(11L, 101L, 1, 1, null, null),
                row(12L, 102L, 2, 2, null, null),
                row(13L, 103L, 7, 7, null, null));

        Map<String, Object> vo = service.allocate(PLAN_ID, new BigDecimal("100.00"), "QUANTITY", OPERATOR);

        assertEquals("QUANTITY", vo.get("strategy"));
        assertEquals(Boolean.FALSE, vo.get("degraded"));
        assertEquals(3, vo.get("orderCount"));
        List<WorkLoadPlanFreight> items = captureInserted(3);
        assertEquals(0, new BigDecimal("10.00").compareTo(items.get(0).getShareAmount()));
        assertEquals(0, new BigDecimal("20.00").compareTo(items.get(1).getShareAmount()));
        assertEquals(0, new BigDecimal("70.00").compareTo(items.get(2).getShareAmount()));
        assertEquals(0, new BigDecimal("100.00").compareTo(sum(items)));
        // 重算须先软删旧批次，再落新批次
        verify(freightMapper, times(1)).delete(ArgumentMatchers.<Wrapper<WorkLoadPlanFreight>>any());
        assertEquals("QUANTITY", items.get(0).getStrategy());
        assertEquals(0, new BigDecimal("100.00").compareTo(items.get(0).getTotalFreight()));
        assertNotNull(items.get(0).getBatchNo());
        assertEquals(items.get(0).getBatchNo(), items.get(2).getBatchNo());
    }

    @Test
    @DisplayName("尾差由末单吸收：3 单等权重拆 10 元 → 3.33/3.33/3.34")
    void tailDifferenceAbsorbedByLast() {
        givenOrders(
                row(21L, 201L, 1, 1, null, null),
                row(22L, 202L, 1, 1, null, null),
                row(23L, 203L, 1, 1, null, null));

        service.allocate(PLAN_ID, new BigDecimal("10.00"), "QUANTITY", OPERATOR);

        List<WorkLoadPlanFreight> items = captureInserted(3);
        assertEquals(0, new BigDecimal("3.34").compareTo(items.get(2).getShareAmount()));
        assertEquals(0, new BigDecimal("10.00").compareTo(sum(items)));
    }

    @Test
    @DisplayName("已装优先、计划回落：已装 0 件时用计划 5 件，已装 3 件时用 3 件")
    void loadedFirstThenPlanned() {
        givenOrders(
                row(31L, 301L, 0, 5, null, null),
                row(32L, 302L, 3, 9, null, null));

        service.allocate(PLAN_ID, new BigDecimal("80.00"), "QUANTITY", OPERATOR);

        List<WorkLoadPlanFreight> items = captureInserted(2);
        assertEquals(0, new BigDecimal("5").compareTo(items.get(0).getBasisValue()));
        assertEquals(0, new BigDecimal("3").compareTo(items.get(1).getBasisValue()));
        assertEquals(0, new BigDecimal("50.00").compareTo(items.get(0).getShareAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(items.get(1).getShareAmount()));
    }

    @Test
    @DisplayName("按重量拆分：2:1 的重量比拆 90 元 → 60/30")
    void allocateByWeight() {
        givenOrders(
                row(41L, 401L, null, 1, "600.000", "600.000"),
                row(42L, 402L, null, 1, null, "300.000"));

        service.allocate(PLAN_ID, new BigDecimal("90.00"), "WEIGHT", OPERATOR);

        List<WorkLoadPlanFreight> items = captureInserted(2);
        assertEquals(0, new BigDecimal("60.00").compareTo(items.get(0).getShareAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(items.get(1).getShareAmount()));
    }

    @Test
    @DisplayName("重量数据全缺：降级 EQUAL、标注原因、均分且合计仍精确")
    void degradeToEqualWhenWeightMissing() {
        givenOrders(
                row(51L, 501L, 1, 1, null, null),
                row(52L, 502L, 1, 1, null, null),
                row(53L, 503L, 1, 1, null, null));

        Map<String, Object> vo = service.allocate(PLAN_ID, new BigDecimal("100.00"), "WEIGHT", OPERATOR);

        assertEquals(Boolean.TRUE, vo.get("degraded"));
        assertEquals("EQUAL", vo.get("strategy"));
        assertTrue(String.valueOf(vo.get("degradeReason")).contains("重量"));
        List<WorkLoadPlanFreight> items = captureInserted(3);
        assertEquals(1, items.get(0).getDegraded());
        assertTrue(items.get(0).getDegradeReason().contains("可改按件数"));
        assertEquals(0, new BigDecimal("100.00").compareTo(sum(items)));
        assertNull(items.get(0).getBasisValue());
    }

    @Test
    @DisplayName("同订单多运单（拆合单）合并权重：同 orderId 只出一条分摊")
    void mergeSameOrderAcrossRows() {
        givenOrders(
                row(61L, 601L, 2, 2, null, null),
                row(61L, 602L, 3, 3, null, null),
                row(62L, 603L, 5, 5, null, null));

        service.allocate(PLAN_ID, new BigDecimal("100.00"), "QUANTITY", OPERATOR);

        List<WorkLoadPlanFreight> items = captureInserted(2);
        assertEquals(2, items.size());
        assertEquals(0, new BigDecimal("5").compareTo(items.get(0).getBasisValue()));
        assertEquals(0, new BigDecimal("50.00").compareTo(items.get(0).getShareAmount()));
        assertEquals(Long.valueOf(601L), items.get(0).getTransportOrderId());
    }

    @Test
    @DisplayName("预览不写库：不软删、不插入，仍返回可核对明细")
    void previewDoesNotWrite() {
        givenOrders(
                row(71L, 701L, 1, 1, null, null),
                row(72L, 702L, 3, 3, null, null));

        Map<String, Object> vo = service.preview(PLAN_ID, new BigDecimal("40.00"), "QUANTITY");

        assertEquals(Boolean.TRUE, vo.get("preview"));
        assertEquals(2, vo.get("orderCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) vo.get("items");
        assertEquals(2, items.size());
        assertEquals(0, new BigDecimal("0.250000").compareTo((BigDecimal) items.get(0).get("shareRatio")));
        verify(freightMapper, never()).insert(ArgumentMatchers.<WorkLoadPlanFreight>any());
        verify(freightMapper, never()).delete(ArgumentMatchers.<Wrapper<WorkLoadPlanFreight>>any());
    }

    @Test
    @DisplayName("方案不存在 → 404；方案已取消 → 400；总额为负 → 400；策略非法 → 400")
    void guardRails() {
        when(planMapper.selectById(999L)).thenReturn(null);
        XfException notFound = assertThrows(XfException.class,
                () -> service.allocate(999L, new BigDecimal("10"), "QUANTITY", OPERATOR));
        assertEquals(404, notFound.getCode());

        WorkLoadPlan cancelled = new WorkLoadPlan();
        cancelled.setId(PLAN_ID);
        cancelled.setStatus(WorkLoadPlan.STATUS_CANCELLED);
        when(planMapper.selectById(PLAN_ID)).thenReturn(cancelled);
        XfException cancelledEx = assertThrows(XfException.class,
                () -> service.allocate(PLAN_ID, new BigDecimal("10"), "QUANTITY", OPERATOR));
        assertEquals(400, cancelledEx.getCode());

        XfException negative = assertThrows(XfException.class,
                () -> service.allocate(PLAN_ID, new BigDecimal("-1"), "QUANTITY", OPERATOR));
        assertEquals(400, negative.getCode());

        XfException badStrategy = assertThrows(XfException.class,
                () -> service.allocate(PLAN_ID, new BigDecimal("10"), "WHATEVER", OPERATOR));
        assertEquals(400, badStrategy.getCode());
        assertFalse(badStrategy.getMessage().isEmpty());
    }

    @Test
    @DisplayName("按订单查分摊依据：一个客户跨多车时返回全部方案的分摊明细（需求④多对多）")
    void listByOrderAcrossPlans() {
        WorkLoadPlanFreight first = new WorkLoadPlanFreight();
        first.setId(1L);
        first.setPlanId(PLAN_ID);
        first.setOrderId(501L);
        first.setTransportOrderId(601L);
        first.setShareAmount(new BigDecimal("60.00"));
        first.setTotalFreight(new BigDecimal("200.00"));
        first.setStrategy(WorkLoadPlanFreight.STRATEGY_WEIGHT);
        first.setShareRatio(new BigDecimal("0.300000"));

        WorkLoadPlanFreight second = new WorkLoadPlanFreight();
        second.setId(2L);
        second.setPlanId(888L);
        second.setOrderId(501L);
        second.setTransportOrderId(602L);
        second.setShareAmount(new BigDecimal("30.00"));
        second.setTotalFreight(new BigDecimal("100.00"));
        second.setStrategy(WorkLoadPlanFreight.STRATEGY_QUANTITY);
        second.setShareRatio(new BigDecimal("0.300000"));

        when(freightMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanFreight>>any()))
                .thenReturn(Arrays.asList(first, second));

        List<WorkLoadPlanFreight> items = service.listByOrder(501L);

        assertEquals(2, items.size(), "跨两车应返回两条分摊明细");
        assertEquals(Long.valueOf(PLAN_ID), items.get(0).getPlanId());
        assertEquals(Long.valueOf(888L), items.get(1).getPlanId());
        assertEquals(0, new BigDecimal("90.00").compareTo(sum(items)), "跨车分摊额合计应等于两车分摊额之和");
    }

    @Test
    @DisplayName("按订单查分摊：订单ID为空 → 400；无分摊记录 → 空列表（不报错）")
    void listByOrderGuard() {
        XfException ex = assertThrows(XfException.class, () -> service.listByOrder(null));
        assertEquals(400, ex.getCode());

        when(freightMapper.selectList(ArgumentMatchers.<Wrapper<WorkLoadPlanFreight>>any()))
                .thenReturn(new ArrayList<>());
        List<WorkLoadPlanFreight> items = service.listByOrder(501L);
        assertNotNull(items);
        assertTrue(items.isEmpty());
    }
}
