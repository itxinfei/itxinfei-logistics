package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.service.IOrderClassifyOrderService;
import com.itxinfei.logistics.service.IOrderClassifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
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
        inject("orderFeign", orderFeign);
        inject("geoClient", geoClient);
        inject("agencyScopeFeign", agencyScopeFeign);
        inject("orderClassifyService", orderClassifyService);
        inject("orderClassifyOrderService", orderClassifyOrderService);
        inject("areaFeign", areaFeign);
        inject("cargoFeign", cargoFeign);
        inject("taskOrderClassifyRecordService", taskOrderClassifyRecordService);
        inject("dynamicConfigService", dynamicConfigService);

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
}
