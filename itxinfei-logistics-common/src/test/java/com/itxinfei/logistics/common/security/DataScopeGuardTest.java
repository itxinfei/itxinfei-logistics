package com.itxinfei.logistics.common.security;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * C4 数据范围判定工具单测：角色读取、ADMIN 放行、归属不一致拒绝（code=403）。
 */
@DisplayName("数据范围判定")
class DataScopeGuardTest {

    @Test
    @DisplayName("角色从 sa-token token-session 读取，移动端角色码唯一来源")
    void rolesFromSession() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_DRIVER", "ADMIN"));
            assertEquals(Set.of("ROLE_DRIVER", "ADMIN"), DataScopeGuard.currentRoles());
            assertTrue(DataScopeGuard.isAdmin());
            assertTrue(DataScopeGuard.hasRole(DataScopeGuard.DRIVER));
            assertFalse(DataScopeGuard.hasRole(DataScopeGuard.CUSTOMER));
        }
    }

    @Test
    @DisplayName("ADMIN 判定与常量")
    void adminConstant() {
        assertEquals("ADMIN", DataScopeGuard.ADMIN);
        assertTrue(DataScopeGuard.MOBILE_ROLES.containsAll(
                List.of(DataScopeGuard.DRIVER, DataScopeGuard.COURIER, DataScopeGuard.CUSTOMER)));
    }

    @Test
    @DisplayName("归属一致放行；不一致返回 403")
    void ownerCheck() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            // 静态 mock：必须先注册再打桩
            ctx.when(() -> RequestContext.getUserId()).thenReturn("9114");
            assertNull(DataScopeGuard.checkOwner("9114", "只能查询本人车辆的轨迹"));
            Result denied = DataScopeGuard.checkOwner("9999", "只能查询本人车辆的轨迹");
            assertEquals(403, denied.get("code"));
        }
    }

    @Test
    @DisplayName("布尔判定：false 一律 403，不回落放行")
    void allowOrDenyByDefault() {
        assertNull(DataScopeGuard.allowOr(true, "x"));
        assertEquals(403, DataScopeGuard.allowOr(false, "x").get("code"));
        assertEquals(403, DataScopeGuard.deny("x").get("code"));
    }
}
