package com.itxinfei.logistics.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.client.WorkTaskTransportClient;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.security.TraceOwnershipQuery;
import com.itxinfei.logistics.service.ILocationRecordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * C4 Step 2.1 轨迹归属门控单测。
 *
 * <p>用静态 mock 控制 sa-token 角色与网关注入的 userid 头，覆盖：
 * 管理端放行、司机限本人车辆、快递员限本人、客户按 businessId 拒绝、latestAll 移动端拒绝、
 * byTasks 客户按 member_id 判归属、查不到归属链从严拒绝。</p>
 */
@DisplayName("轨迹查询归属门控")
class GpsTraceControllerScopeTest {

    private ILocationRecordService locationRecordService;
    private WorkTaskTransportClient workClient;
    private TraceOwnershipQuery ownershipQuery;
    private GpsTraceController controller;

    @BeforeEach
    void setUp() {
        locationRecordService = mock(ILocationRecordService.class);
        workClient = mock(WorkTaskTransportClient.class);
        ownershipQuery = mock(TraceOwnershipQuery.class);
        controller = new GpsTraceController();
        setField(controller, "locationRecordService", locationRecordService);
        setField(controller, "workTaskTransportClient", workClient);
        setField(controller, "traceOwnershipQuery", ownershipQuery);
    }

    private static void setField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("管理端：任意 businessId 直接放行")
    void adminBypass() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ADMIN"));
            when(locationRecordService.list(org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of());
            Result result = controller.replay("521", "truck");
            // replay 返回 Result（放行即非 null），断言其不是 403
            assertNotNull(result);
            assertEquals(0, result.get("code"));
        }
    }

    @Test
    @DisplayName("司机：只能查本人车辆，他人车辆 403")
    void driverOwnTruckOnly() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_DRIVER"));
            ctx.when(RequestContext::getUserId).thenReturn("9114");
            when(workClient.fetchDriverTruckIds(9114L)).thenReturn(List.of(521L));
            when(locationRecordService.list(org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of());

            Result ok = controller.replay("521", "truck");
            assertEquals(0, ok.get("code"));

            Result denied = controller.replay("999", "truck");
            assertEquals(403, denied.get("code"));
        }
    }

    @Test
    @DisplayName("快递员：businessId 必须等于 userid")
    void courierSelfOnly() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_COURIER"));
            ctx.when(RequestContext::getUserId).thenReturn("7001");
            when(locationRecordService.list(org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of());

            assertEquals(0, controller.latest("7001", "courier").get("code"));
            assertEquals(403, controller.latest("7002", "courier").get("code"));
            // 快递员查车辆类型也拒绝
            assertEquals(403, controller.latest("7001", "truck").get("code"));
        }
    }

    @Test
    @DisplayName("客户：按 businessId 拉轨迹直接 403（应走订单任务口径）")
    void customerDeniedByBusinessId() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("CUSTOMER"));
            ctx.when(RequestContext::getUserId).thenReturn("7001");
            assertEquals(403, controller.replay("521", "truck").get("code"));
            assertEquals(403, controller.latest("7001", "courier").get("code"));
        }
    }

    @Test
    @DisplayName("批量最新位置：无 businessId 可判，移动端一律 403")
    void latestAllDeniedForMobile() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_DRIVER"));
            ctx.when(RequestContext::getUserId).thenReturn("9114");
            assertEquals(403, controller.latestAll(null, null).get("code"));
        }
    }

    @Test
    @DisplayName("按任务查：客户仅能查 member_id 匹配的任务；归属链缺失从严拒绝")
    void byTasksCustomerMemberMatch() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("CUSTOMER"));
            ctx.when(RequestContext::getUserId).thenReturn("7001");
            when(ownershipQuery.resolveMemberId(org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.anyLong())).thenReturn(5001L);
            when(ownershipQuery.listTaskOwners(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                    .thenReturn(List.of(new TraceOwnershipQuery.TaskOwner(1001L, 521L, 5001L)));
            when(locationRecordService.list(org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of());

            assertEquals(0, controller.byTasks(List.of("1001")).get("code"));
            assertEquals(403, controller.byTasks(List.of("1001", "1002")).get("code"));
        }
    }

    @Test
    @DisplayName("按任务查：非 CUSTOMER 角色且非 ADMIN/DRIVER 时拒绝（如快递员）")
    void byTasksCourierDenied() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_COURIER"));
            ctx.when(RequestContext::getUserId).thenReturn("7001");
            assertEquals(403, controller.byTasks(List.of("1001")).get("code"));
        }
    }

    @Test
    @DisplayName("角色集合：管理端判定不依赖单一角色名")
    void roleSetHelper() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ADMIN"));
            ctx.when(RequestContext::getUserId).thenReturn("1");
            Set<?> roles = com.itxinfei.logistics.common.security.DataScopeGuard.currentRoles();
            assertEquals(Set.of("ADMIN"), roles);
        }
    }
}
