package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * 跨服务共享 StpInterface 单测：从 token-session 读 roles/perms，未登录/脏数据/异常一律降级为空列表。
 */
@DisplayName("共享会话权限数据源")
class SharedSessionStpInterfaceTest {

    private final SharedSessionStpInterface iface = new SharedSessionStpInterface();

    @Test
    @DisplayName("未登录 → 权限与角色均为空列表")
    void testNotLoginEmpty() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(false);
            assertTrue(iface.getPermissionList("u1", "login").isEmpty());
            assertTrue(iface.getRoleList("u1", "login").isEmpty());
        }
    }

    @Test
    @DisplayName("已登录：读 session 列表，过滤 null 元素并统一转字符串")
    void testReadRolesFromSession() {
        SaSession session = mock(SaSession.class);
        when(session.get(SaSessionAuthKeys.ROLES)).thenReturn(Arrays.asList("ADMIN", null, 123));
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            assertEquals(List.of("ADMIN", "123"), iface.getRoleList("u1", "login"));
        }
    }

    @Test
    @DisplayName("session 值非 List → 空列表")
    void testNonListValueEmpty() {
        SaSession session = mock(SaSession.class);
        when(session.get(SaSessionAuthKeys.PERMS)).thenReturn("not-a-list");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            assertTrue(iface.getPermissionList("u1", "login").isEmpty());
        }
    }

    @Test
    @DisplayName("会话读取异常 → 按无权限降级为空列表，不抛出")
    void testSessionFailureDegrades() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getTokenSession).thenThrow(new RuntimeException("redis down"));
            assertTrue(iface.getRoleList("u1", "login").isEmpty());
            assertTrue(iface.getPermissionList("u1", "login").isEmpty());
        }
    }
}
