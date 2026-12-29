package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderClassifyDTO;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.service.IOrderClassifyOrderService;
import com.itxinfei.logistics.service.IOrderClassifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ORD-05（《82》§PRD-3.1 / §PRD-7 决策 2）：合单对调度生效——合并组只建 1 个运输任务。
 *
 * <p>两层验证：①{@link MergeGroupConverger} 纯函数级（并桶规则、边界）；
 * ②真实 {@code execute} 链路（订单分类 → 分组 → 收敛），确认主/子单落进同一分组，
 * 且 work 不可用 / 配置为 perWaybill 时退回原行为（fail-open）。</p>
 */
public class TaskOrderClassifyMergeGroupTest {

    private static final String MODE_KEY = "waybill.merge.task.mode";

    // ==================== ① MergeGroupConverger 纯函数级 ====================

    private OrderClassifyDTO dto(String orderId, long start, long end, long current) {
        OrderDTO order = new OrderDTO();
        order.setId(orderId);
        return OrderClassifyDTO.builder()
                .order(order)
                .startOrgId(start)
                .endOrgId(end)
                .currentOrgId(current)
                .build();
    }

    private TransportOrderDTO to(Long id, Long orderId, Long parentId, String mergeStatus) {
        TransportOrderDTO dto = new TransportOrderDTO();
        dto.setId(id);
        dto.setOrderId(orderId);
        dto.setParentId(parentId);
        dto.setMergeStatus(mergeStatus);
        return dto;
    }

    private Map<String, List<OrderClassifyDTO>> group(String key, OrderClassifyDTO... items) {
        Map<String, List<OrderClassifyDTO>> map = new LinkedHashMap<>();
        map.put(key, new ArrayList<>(List.of(items)));
        return map;
    }

    @Test
    @DisplayName("子单与主单不同组：子单分组并入主单分组，两单同组（合单只建 1 个任务）")
    public void converge_mergesChildIntoMain() {
        OrderClassifyDTO main = dto("1", 100, 200, 100);
        OrderClassifyDTO child = dto("2", 100, 999, 100);
        Map<String, List<OrderClassifyDTO>> grouped = new LinkedHashMap<>();
        grouped.putAll(group("100#200#100", main));
        grouped.putAll(group("100#999#100", child));

        MergeGroupConverger.Outcome outcome = MergeGroupConverger.converge(grouped, List.of(
                to(10L, 1L, null, "merged"),
                to(11L, 2L, 10L, "split_child")));

        assertEquals(1, outcome.groups().size(), "合并组应收敛成 1 组: " + outcome.groups());
        assertEquals(1, outcome.mergedCount());
        assertEquals(2, outcome.groups().values().iterator().next().size(), "主/子单都应在这一组里");
    }

    @Test
    @DisplayName("无合单数据（全部 normal）：分组原样返回，不改变既有调度")
    public void converge_noMergeDataKeepsGroups() {
        Map<String, List<OrderClassifyDTO>> grouped = new LinkedHashMap<>();
        grouped.putAll(group("100#200#100", dto("1", 100, 200, 100)));
        grouped.putAll(group("100#999#100", dto("2", 100, 999, 100)));

        MergeGroupConverger.Outcome outcome = MergeGroupConverger.converge(grouped,
                List.of(to(10L, 1L, null, "normal"), to(11L, 2L, null, "normal")));

        assertSame(grouped, outcome.groups());
        assertEquals(0, outcome.mergedCount());
    }

    @Test
    @DisplayName("主单不在本批候选：不并组（主单那批看不到子单，并了也没意义）")
    public void converge_mainNotInBatchSkips() {
        Map<String, List<OrderClassifyDTO>> grouped = new LinkedHashMap<>();
        grouped.putAll(group("100#999#100", dto("2", 100, 999, 100)));

        MergeGroupConverger.Outcome outcome = MergeGroupConverger.converge(grouped,
                List.of(to(11L, 2L, 10L, "split_child")));

        assertEquals(0, outcome.mergedCount());
    }

    @Test
    @DisplayName("parent_id 自指/缺失：不并组（防脏数据死循环与误并）")
    public void converge_selfOrMissingParentSkips() {
        OrderClassifyDTO child = dto("2", 100, 999, 100);
        Map<String, List<OrderClassifyDTO>> grouped = new LinkedHashMap<>();
        grouped.putAll(group("100#999#100", child));

        MergeGroupConverger.Outcome self = MergeGroupConverger.converge(grouped,
                List.of(to(11L, 2L, 11L, "split_child")));
        MergeGroupConverger.Outcome noParent = MergeGroupConverger.converge(grouped,
                List.of(to(11L, 2L, null, "split_child")));

        assertEquals(0, self.mergedCount());
        assertEquals(0, noParent.mergedCount());
    }

    @Test
    @DisplayName("传递性：主单 + 两个不同分组的子单全部并成一桶")
    public void converge_transitiveUnion() {
        OrderClassifyDTO main = dto("1", 100, 200, 100);
        OrderClassifyDTO childA = dto("2", 100, 999, 100);
        OrderClassifyDTO childB = dto("3", 100, 888, 100);
        Map<String, List<OrderClassifyDTO>> grouped = new LinkedHashMap<>();
        grouped.putAll(group("100#200#100", main));
        grouped.putAll(group("100#999#100", childA));
        grouped.putAll(group("100#888#100", childB));

        MergeGroupConverger.Outcome outcome = MergeGroupConverger.converge(grouped, List.of(
                to(10L, 1L, null, "merged"),
                to(11L, 2L, 10L, "split_child"),
                to(12L, 3L, 10L, "split_child")));

        assertEquals(1, outcome.groups().size());
        assertEquals(2, outcome.mergedCount());
        assertEquals(3, outcome.groups().values().iterator().next().size());
    }

    // ==================== ② execute 链路级（真实分类 → 分组 → 收敛） ====================

    private static final Long ORG_ID = 200L;

    private TaskOrderClassifyServiceImpl service;
    private OrderFeign orderFeign;
    private AgencyScopeFeign agencyScopeFeign;
    private CargoFeign cargoFeign;
    private DynamicConfigService dynamicConfigService;
    private TransportOrderFeign transportOrderFeign;

    @BeforeEach
    public void setUp() throws Exception {
        service = new TaskOrderClassifyServiceImpl();
        orderFeign = mock(OrderFeign.class);
        GeoClient geoClient = mock(GeoClient.class);
        agencyScopeFeign = mock(AgencyScopeFeign.class);
        IOrderClassifyService orderClassifyService = mock(IOrderClassifyService.class);
        IOrderClassifyOrderService orderClassifyOrderService = mock(IOrderClassifyOrderService.class);
        AreaFeign areaFeign = mock(AreaFeign.class);
        cargoFeign = mock(CargoFeign.class);
        TaskOrderClassifyRecordService recordService = mock(TaskOrderClassifyRecordService.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        transportOrderFeign = mock(TransportOrderFeign.class);

        inject("orderFeign", orderFeign);
        inject("geoClient", geoClient);
        inject("agencyScopeFeign", agencyScopeFeign);
        inject("orderClassifyService", orderClassifyService);
        inject("orderClassifyOrderService", orderClassifyOrderService);
        inject("areaFeign", areaFeign);
        inject("cargoFeign", cargoFeign);
        inject("taskOrderClassifyRecordService", recordService);
        inject("dynamicConfigService", dynamicConfigService);
        inject("transportOrderFeign", transportOrderFeign);

        when(areaFeign.findAll(isNull(), any())).thenReturn(List.of(
                area(420000L, "湖北省"), area(420100L, "武汉市"),
                area(420102L, "江岸区"), area(420103L, "江汉区")));
        when(cargoFeign.list(anyList())).thenReturn(List.of());
        // 默认 single（PRD 默认口径）
        when(dynamicConfigService.get(eq(MODE_KEY), anyString())).thenReturn("single");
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

    /** 入库待调度订单（status=4）：目的网点由收件区县决定 */
    private OrderDTO order(String id, String receiverCountyId, String agencyId) {
        OrderDTO dto = new OrderDTO();
        dto.setId(id);
        dto.setOrderType(1);
        dto.setReceiverProvinceId("420000");
        dto.setReceiverCityId("420100");
        dto.setReceiverCountyId(receiverCountyId);
        dto.setReceiverAddress("测试路1号");
        dto.setSenderProvinceId("420000");
        dto.setSenderCityId("420100");
        dto.setSenderCountyId("420102");
        dto.setSenderAddress("测试路1号");
        AgencyScopeDto scope = new AgencyScopeDto();
        scope.setAgencyId(agencyId);
        scope.setAreaId(receiverCountyId);
        when(agencyScopeFeign.findAllAgencyScope(eq(receiverCountyId), isNull(), isNull(), isNull()))
                .thenReturn(List.of(scope));
        return dto;
    }

    private List<OrderClassifyGroupDTO> run(List<OrderDTO> newOrders) {
        when(orderFeign.list(any(OrderSearchDTO.class))).thenReturn(newOrders, List.of());
        return service.execute(ORG_ID, 1L, 1L);
    }

    @Test
    @DisplayName("execute：合单子单与主单不同目的网点时也收敛成 1 组（货量随行，不丢子单）")
    public void execute_mergeGroupConvergedToSingleGroup() {
        // 主单到 1001 网点、子单因解析差异落到 1002 网点——改造前会生成 2 个分组
        List<OrderDTO> candidates = new ArrayList<>(List.of(
                order("1", "420102", "1001"),
                order("2", "420103", "1002")));
        when(transportOrderFeign.findByOrderIds(anyList())).thenReturn(List.of(
                to(10L, 1L, null, "merged"),
                to(11L, 2L, 10L, "split_child")));

        List<OrderClassifyGroupDTO> groups = run(candidates);

        assertEquals(1, groups.size(), "合并组应只有 1 个分组（只建 1 个任务）: " + groups);
        assertEquals(2, groups.get(0).getOrders().size(), "主/子单都该在这一组: " + groups.get(0).getOrders());
        assertTrue(groups.get(0).getOrders().containsAll(List.of("1", "2")));
    }

    @Test
    @DisplayName("execute：waybill.merge.task.mode=perWaybill 退回旧行为，主/子单各一组")
    public void execute_perWaybillModeKeepsTwoGroups() {
        when(dynamicConfigService.get(eq(MODE_KEY), anyString())).thenReturn("perWaybill");
        List<OrderDTO> candidates = new ArrayList<>(List.of(
                order("1", "420102", "1001"),
                order("2", "420103", "1002")));
        when(transportOrderFeign.findByOrderIds(anyList())).thenReturn(List.of(
                to(10L, 1L, null, "merged"),
                to(11L, 2L, 10L, "split_child")));

        List<OrderClassifyGroupDTO> groups = run(candidates);

        assertEquals(2, groups.size(), "perWaybill 模式不得收敛分组");
    }

    @Test
    @DisplayName("execute：work 远程异常时 fail-open，分组不变、调度不中断")
    public void execute_workFailureFailsOpen() {
        List<OrderDTO> candidates = new ArrayList<>(List.of(
                order("1", "420102", "1001"),
                order("2", "420103", "1002")));
        when(transportOrderFeign.findByOrderIds(anyList()))
                .thenThrow(new RuntimeException("work 不可用"));

        List<OrderClassifyGroupDTO> groups = run(candidates);

        assertEquals(2, groups.size(), "work 挂了不得影响原有调度分组");
    }
}
