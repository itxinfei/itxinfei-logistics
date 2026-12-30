package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.common.operationlog.SysOperationLogMapper;
import com.itxinfei.logistics.feign.CustomerCreditLimitFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.service.IOrderClassifyOrderService;
import com.itxinfei.logistics.service.IOrderClassifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PAY-008（R1）dispatch 拉单支付闸门：独立灰度开关 {@code pay.gate.dispatch-enabled} 默认 false。
 * D1=C 口径下散客预付、签约月结，无 COD；开闸后按 status=4（网点入库）/6（运输中）拉到的
 * 「预付且未付」订单不得进入调度候选、不得生成运输任务；已付或月结订单正常进入。
 * 与 C1 的 {@code pay.gate.enabled} 分开：只开 C1 不会过滤 dispatch 候选（R9 禁止合并）。
 *
 * <p>走真实 {@code execute} 链路（orderFeign → 区划 → 网点兜底 → 分组 → saveRecord），
 * 仅远程依赖用 Mockito mock；百度地图返回空走区县确定性兜底网点，不依赖外网。</p>
 */
public class TaskOrderClassifyPayGateTest {

    private static final Long ORG_ID = 200L;
    private static final String COUNTY_ID = "420102";
    private static final String AGENCY_ID = "1001";

    private TaskOrderClassifyServiceImpl service;
    private OrderFeign orderFeign;
    private GeoClient geoClient;
    private AgencyScopeFeign agencyScopeFeign;
    private IOrderClassifyService orderClassifyService;
    private IOrderClassifyOrderService orderClassifyOrderService;
    private AreaFeign areaFeign;
    private CargoFeign cargoFeign;
    private TaskOrderClassifyRecordService taskOrderClassifyRecordService;
    private DynamicConfigService dynamicConfigService;
    private CustomerCreditLimitFeign customerCreditLimitFeign;
    private OperLogRecorder operLogRecorder;
    private SysOperationLogMapper logMapper;

    @BeforeEach
    public void setUp() throws Exception {
        service = new TaskOrderClassifyServiceImpl();
        orderFeign = mock(OrderFeign.class);
        geoClient = mock(GeoClient.class);
        agencyScopeFeign = mock(AgencyScopeFeign.class);
        orderClassifyService = mock(IOrderClassifyService.class);
        orderClassifyOrderService = mock(IOrderClassifyOrderService.class);
        areaFeign = mock(AreaFeign.class);
        cargoFeign = mock(CargoFeign.class);
        taskOrderClassifyRecordService = mock(TaskOrderClassifyRecordService.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        customerCreditLimitFeign = mock(CustomerCreditLimitFeign.class);
        logMapper = mock(SysOperationLogMapper.class);
        operLogRecorder = new OperLogRecorder();
        // mapper 改为可选注入（纯 BFF 无数据源），单测用反射注入 mock
        org.springframework.test.util.ReflectionTestUtils.setField(operLogRecorder, "logMapper", logMapper);
        inject("orderFeign", orderFeign);
        inject("geoClient", geoClient);
        inject("agencyScopeFeign", agencyScopeFeign);
        inject("orderClassifyService", orderClassifyService);
        inject("orderClassifyOrderService", orderClassifyOrderService);
        inject("areaFeign", areaFeign);
        inject("cargoFeign", cargoFeign);
        inject("taskOrderClassifyRecordService", taskOrderClassifyRecordService);
        inject("dynamicConfigService", dynamicConfigService);
        inject("customerCreditLimitFeign", customerCreditLimitFeign);
        inject("operLogRecorder", operLogRecorder);

        when(areaFeign.findAll(isNull(), any())).thenReturn(List.of(
                area(420000L, "湖北省"), area(420100L, "武汉市"), area(420102L, "江岸区")));
        AgencyScopeDto scope = new AgencyScopeDto();
        scope.setAgencyId(AGENCY_ID);
        scope.setAreaId(COUNTY_ID);
        when(agencyScopeFeign.findAllAgencyScope(eq(COUNTY_ID), isNull(), isNull(), isNull()))
                .thenReturn(List.of(scope));
        when(cargoFeign.list(anyList())).thenReturn(List.of());
    }

    private void inject(String name, Object value) throws Exception {
        Field field = TaskOrderClassifyServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private AreaDTO area(Long id, String name) {
        AreaDTO dto = new AreaDTO();
        dto.setId(id);
        dto.setName(name);
        return dto;
    }

    private OrderDTO order(String id, Integer paymentMethod, Integer paymentStatus) {
        OrderDTO dto = new OrderDTO();
        dto.setId(id);
        dto.setOrderType(1);
        dto.setPaymentMethod(paymentMethod);
        dto.setPaymentStatus(paymentStatus);
        dto.setReceiverProvinceId("420000");
        dto.setReceiverCityId("420100");
        dto.setReceiverCountyId(COUNTY_ID);
        dto.setReceiverAddress("解放大道1号");
        // 中转订单（status=6）分类走 getStartAgencyId，需要发件地址
        dto.setSenderProvinceId("420000");
        dto.setSenderCityId("420100");
        dto.setSenderCountyId(COUNTY_ID);
        dto.setSenderAddress("解放大道1号");
        return dto;
    }

    /**
     * 以真实 execute 链路跑一批「入库待调度」候选订单，返回最终进入调度分组的订单 id。
     */
    private Set<String> dispatchCandidates(boolean dispatchGateEnabled, List<OrderDTO> newOrders) {
        return dispatchCandidates(dispatchGateEnabled, newOrders, List.of());
    }

    /**
     * 同上，可同时指定 status=6 中转订单候选列表。
     */
    private Set<String> dispatchCandidates(boolean dispatchGateEnabled, List<OrderDTO> newOrders,
                                           List<OrderDTO> transferOrders) {
        when(dynamicConfigService.getBoolean("pay.gate.dispatch-enabled", false)).thenReturn(dispatchGateEnabled);
        when(orderFeign.list(any(OrderSearchDTO.class))).thenReturn(newOrders, transferOrders);
        List<OrderClassifyGroupDTO> groups = service.execute(ORG_ID, 1L, 1L);
        Set<String> ids = new LinkedHashSet<>();
        for (OrderClassifyGroupDTO group : groups) {
            ids.addAll(group.getOrders());
        }
        return ids;
    }

    @Test
    @DisplayName("R1 开闸：status=4 入库单中预付未付不进候选，已付/月结正常生成")
    public void gateOn_excludesUnpaidPrepaid() {
        OrderDTO unpaidPrepaid = order("UNPAID-PREPAID", 1, 1);
        OrderDTO paidPrepaid = order("PAID-PREPAID", 1, 2);
        OrderDTO unpaidPostpaid = order("UNPAID-POSTPAID", 2, 1);

        Set<String> ids = dispatchCandidates(true,
                new ArrayList<>(List.of(unpaidPrepaid, paidPrepaid, unpaidPostpaid)));

        assertFalse(ids.contains("UNPAID-PREPAID"), "预付未付订单不应出现在调度候选: " + ids);
        assertTrue(ids.contains("PAID-PREPAID"), "已付订单应进入调度候选: " + ids);
        assertTrue(ids.contains("UNPAID-POSTPAID"), "月结订单不依赖在线支付，应进入调度候选: " + ids);
        assertEquals(2, ids.size());
    }

    @Test
    @DisplayName("R1 开关缺省 false：回退原行为，三类订单全部进入候选")
    public void gateOff_keepsLegacyBehavior() {
        List<OrderDTO> candidates = new ArrayList<>(List.of(
                order("UNPAID-PREPAID", 1, 1),
                order("PAID-PREPAID", 1, 2),
                order("UNPAID-POSTPAID", 2, 1)));

        Set<String> ids = dispatchCandidates(false, candidates);

        assertEquals(Set.of("UNPAID-PREPAID", "PAID-PREPAID", "UNPAID-POSTPAID"), ids,
                "R1 开关关闭时不得改变现有调度候选");
    }

    @Test
    @DisplayName("R9 开关分离：只开 C1 的 pay.gate.enabled 不会过滤 dispatch 候选")
    public void c1EnabledAlone_doesNotFilterDispatch() {
        when(dynamicConfigService.getBoolean("pay.gate.enabled", false)).thenReturn(true);
        List<OrderDTO> candidates = new ArrayList<>(List.of(order("UNPAID-PREPAID", 1, 1)));

        Set<String> ids = dispatchCandidates(false, candidates);

        assertEquals(Set.of("UNPAID-PREPAID"), ids, "dispatch 过滤只认 pay.gate.dispatch-enabled");
    }

    @Test
    @DisplayName("R1 开闸：status=6 中转订单同样剔除预付未付，已付正常保留")
    public void gateOn_transferOrdersAlsoFiltered() {
        List<OrderDTO> transferOrders = new ArrayList<>(List.of(
                order("T-UNPAID", 1, 1), order("T-PAID", 1, 2), order("T-POSTPAID", 2, 1)));

        Set<String> ids = dispatchCandidates(true, List.of(), transferOrders);

        assertFalse(ids.contains("T-UNPAID"), "中转的预付未付订单不应进入调度候选: " + ids);
        assertTrue(ids.contains("T-PAID"), "中转的已付订单应进入调度候选: " + ids);
        assertTrue(ids.contains("T-POSTPAID"), "中转的月结订单应进入调度候选: " + ids);
        assertEquals(2, ids.size());
    }

    @Test
    @DisplayName("R1 开闸：付款方式/支付状态缺省按 D1=C 无 COD 口径视为「预付未付」，同样被拦")
    public void gateOn_nullPaymentFieldsTreatedAsUnpaidPrepaid() {
        OrderDTO nullMethod = order("NULL-METHOD", null, 2);
        OrderDTO nullStatus = order("NULL-STATUS", 1, null);
        OrderDTO methodNullStatusUnpaid = order("NULL-METHOD-UNPAID", null, 1);

        Set<String> ids = dispatchCandidates(true,
                new ArrayList<>(List.of(nullMethod, nullStatus, methodNullStatusUnpaid)));

        // 付款方式缺省 = 预付（无 COD）；已付的缺省付款方式订单放行
        assertTrue(ids.contains("NULL-METHOD"), "付款方式缺省但已支付，应放行: " + ids);
        assertFalse(ids.contains("NULL-STATUS"), "预付且支付状态缺省（未知）应视为未付: " + ids);
        assertFalse(ids.contains("NULL-METHOD-UNPAID"), "付款方式与状态缺省且未付应拦截: " + ids);
    }

    @Test
    @DisplayName("R1 开闸：已退款（status=3）视同未付，不进入调度候选")
    public void gateOn_refundedNotDispatched() {
        Set<String> ids = dispatchCandidates(true,
                new ArrayList<>(List.of(order("REFUNDED", 1, 3), order("PAID", 1, 2))));

        assertFalse(ids.contains("REFUNDED"), "已退款的预付订单不应进入调度候选: " + ids);
        assertTrue(ids.contains("PAID"));
    }

    // ==================== PAY-004 超授信（独立开关 pay.gate.credit-enabled，默认 false） ====================

    private OrderDTO monthlyOrder(String id, String memberId, String amount) {
        OrderDTO dto = order(id, 2, 1);
        dto.setMemberId(memberId);
        dto.setAmount(new BigDecimal(amount));
        return dto;
    }

    private void stubCreditSwitch(boolean enabled) {
        when(dynamicConfigService.getBoolean("pay.gate.credit-enabled", false)).thenReturn(enabled);
    }

    /** value = [creditAmount, usedAmount]；creditAmount 为 null 表示额度服务降级未返回，不是「不限额」 */
    private void stubCreditSummary(Map<String, Object[]> summaries) {
        List<Map<String, Object>> data = new ArrayList<>();
        for (Map.Entry<String, Object[]> entry : summaries.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("clientId", entry.getKey());
            row.put("creditAmount", entry.getValue()[0]);
            row.put("usedAmount", entry.getValue()[1]);
            row.put("configured", entry.getValue()[0] != null);
            data.add(row);
        }
        when(customerCreditLimitFeign.summarize(anyString())).thenReturn(Result.ok().put("data", data));
    }

    private List<SysOperationLog> auditRecords() {
        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logMapper, atLeastOnce()).insert(captor.capture());
        return captor.getAllValues();
    }

    @Test
    @DisplayName("PAY-004 开关缺省 false：不查额度，月结单照原样进入候选")
    public void creditOff_doesNotQueryCredit() {
        Set<String> ids = dispatchCandidates(false,
                new ArrayList<>(List.of(monthlyOrder("M1", "c1", "100"))));

        assertEquals(Set.of("M1"), ids);
        verify(customerCreditLimitFeign, never()).summarize(anyString());
    }

    @Test
    @DisplayName("PAY-004 开闸：额度汇总缺失（null）按 fail-open 放行，不阻断调度")
    public void creditOn_unconfiguredClientPasses() {
        stubCreditSwitch(true);
        stubCreditSummary(Map.of("c1", new Object[]{null, new BigDecimal("9999")}));

        Set<String> ids = dispatchCandidates(false,
                new ArrayList<>(List.of(monthlyOrder("M1", "c1", "500"))));

        assertEquals(Set.of("M1"), ids, "拿不到额度汇总时不得拦单");
    }

    @Test
    @DisplayName("PAY-004 开闸：oms 返回 N2 默认 5 万时已用+本单超额要剔除候选")
    public void creditOn_defaultAmountFromOmsIsEnforced() {
        stubCreditSwitch(true);
        // oms 对未显式配置的客户返回默认额度 5 万（configured=false）
        stubCreditSummary(Map.of("c1", new Object[]{new BigDecimal("50000"), new BigDecimal("49800")}));

        Set<String> ids = dispatchCandidates(false,
                new ArrayList<>(List.of(monthlyOrder("M1", "c1", "300"))));

        assertFalse(ids.contains("M1"), "超过默认额度应剔除候选: " + ids);
    }

    @Test
    @DisplayName("PAY-004 开闸：已用+本单 > 额度时剔除候选，并逐单写拦截留痕")
    public void creditOn_overCreditExcludedWithAudit() {
        stubCreditSwitch(true);
        stubCreditSummary(Map.of(
                "c1", new Object[]{new BigDecimal("5000"), new BigDecimal("4900")},
                "c2", new Object[]{new BigDecimal("5000"), new BigDecimal("100")}));

        Set<String> ids = dispatchCandidates(false, new ArrayList<>(List.of(
                monthlyOrder("OVER", "c1", "200"),
                monthlyOrder("WITHIN", "c2", "200"))));

        assertFalse(ids.contains("OVER"), "超授信订单不应进入调度候选: " + ids);
        assertTrue(ids.contains("WITHIN"), "额度内订单应进入调度候选: " + ids);

        List<SysOperationLog> audits = auditRecords();
        assertTrue(audits.stream().anyMatch(a -> "支付闸门拦截".equals(a.getActionType())
                        && a.getErrorMsg().contains("OVER")),
                "应有 OVER 的拦截留痕: " + audits);
        assertTrue(audits.stream().anyMatch(a -> "dispatch".equals(a.getModule())),
                "留痕模块应为 dispatch: " + audits);
    }

    @Test
    @DisplayName("PAY-004 边界：已用+本单恰等于额度不算超，放行")
    public void creditOn_exactLimitPasses() {
        stubCreditSwitch(true);
        stubCreditSummary(Map.of("c1", new Object[]{new BigDecimal("5000"), new BigDecimal("4800")}));

        Set<String> ids = dispatchCandidates(false,
                new ArrayList<>(List.of(monthlyOrder("EXACT", "c1", "200"))));

        assertEquals(Set.of("EXACT"), ids, "用满额度不算超额");
    }

    @Test
    @DisplayName("PAY-004 额度服务降级：按未配置额度全量放行，不阻断调度")
    public void creditOn_creditServiceDownFailsOpen() {
        stubCreditSwitch(true);
        when(customerCreditLimitFeign.summarize(anyString())).thenReturn(null);

        Set<String> ids = dispatchCandidates(false, new ArrayList<>(List.of(
                monthlyOrder("M1", "c1", "100"),
                monthlyOrder("M2", "c2", "200"))));

        assertEquals(Set.of("M1", "M2"), ids, "额度服务不可用不得拦单");
    }

    @Test
    @DisplayName("PAY-004 只对月结生效：纯预付批次不调用额度服务")
    public void creditOn_prepaidOnlyBatchSkipsCreditQuery() {
        stubCreditSwitch(true);

        Set<String> ids = dispatchCandidates(false,
                new ArrayList<>(List.of(order("PAID-PREPAID", 1, 2))));

        assertEquals(Set.of("PAID-PREPAID"), ids);
        verify(customerCreditLimitFeign, never()).summarize(anyString());
    }
}
