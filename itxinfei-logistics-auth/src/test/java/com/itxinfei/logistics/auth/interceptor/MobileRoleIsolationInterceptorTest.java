package com.itxinfei.logistics.auth.interceptor;

import cn.dev33.satoken.exception.NotRoleException;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * SEC-005 移动端角色隔离：只持有移动端角色（司机/快递员/客户）的 token 访问管理端接口必须 403。
 */
public class MobileRoleIsolationInterceptorTest {

    private HttpServletRequest request;
    private HttpServletResponse response;

    @BeforeEach
    public void setUp() {
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        when(request.getRequestURI()).thenReturn("/menus/routes");
    }

    @Test
    @DisplayName("角色清单解析：缺省/空白回落默认三类；自定义清单去空白并转大写")
    public void parseRoles() {
        assertEquals(Set.of("ROLE_DRIVER", "ROLE_COURIER", "CUSTOMER"),
                MobileRoleIsolationInterceptor.parseRoles(null));
        assertEquals(Set.of("ROLE_DRIVER", "ROLE_COURIER", "CUSTOMER"),
                MobileRoleIsolationInterceptor.parseRoles("   "));
        assertEquals(Set.of("ROLE_DRIVER", "ROLE_COURIER", "CUSTOMER"),
                MobileRoleIsolationInterceptor.parseRoles(" , "));
        assertEquals(Set.of("ROLE_DRIVER", "OPS_TEMP"),
                MobileRoleIsolationInterceptor.parseRoles(" role_driver , OPS_TEMP "));
    }

    @Test
    @DisplayName("纯移动端判定：仅移动端角色或空角色集合为 true，含任一管理端角色为 false")
    public void isMobileOnlyMatrix() {
        Set<String> mobile = MobileRoleIsolationInterceptor.parseRoles(null);
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(List.of("ROLE_DRIVER"), mobile));
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(List.of("role_courier"), mobile), "大小写不敏感");
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(List.of("CUSTOMER"), mobile));
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(List.of("ROLE_DRIVER", "ROLE_COURIER"), mobile));
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(List.of(), mobile), "无角色不得进管理端");
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(null, mobile));
        assertTrue(MobileRoleIsolationInterceptor.isMobileOnly(Arrays.asList((String) null, " "), mobile));

        assertFalse(MobileRoleIsolationInterceptor.isMobileOnly(List.of("ADMIN"), mobile));
        assertFalse(MobileRoleIsolationInterceptor.isMobileOnly(List.of("ROLE_COURIER", "ADMIN"), mobile),
                "司机兼管理员应放行，由原权限注解继续校验");
        assertFalse(MobileRoleIsolationInterceptor.isMobileOnly(List.of("OPS_DISPATCHER"), mobile));
        assertFalse(MobileRoleIsolationInterceptor.isMobileOnly(List.of("WAREHOUSE"), mobile));
    }

    @Test
    @DisplayName("拦截器：司机 token 访问 /menus/routes 抛 NotRoleException（由统一异常处理转 403）")
    public void driverToken_denied() {
        MobileRoleIsolationInterceptor interceptor = new MobileRoleIsolationInterceptor(null);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of("ROLE_DRIVER"));
            stp.when(StpUtil::getLoginIdDefaultNull).thenReturn(9111L);
            NotRoleException e = assertThrows(NotRoleException.class,
                    () -> interceptor.preHandle(request, response, new Object()));
            assertEquals("ADMIN", e.getRole());
        }
    }

    @Test
    @DisplayName("拦截器：无角色 / 读角色异常一律拒绝，不因异常放行")
    public void noRoleOrError_denied() {
        MobileRoleIsolationInterceptor interceptor = new MobileRoleIsolationInterceptor(null);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getRoleList).thenReturn(List.of());
            assertThrows(NotRoleException.class, () -> interceptor.preHandle(request, response, new Object()));
            stp.when(StpUtil::getRoleList).thenThrow(new RuntimeException("redis timeout"));
            assertThrows(NotRoleException.class, () -> interceptor.preHandle(request, response, new Object()));
        }
    }

    @Test
    @DisplayName("拦截器：管理端角色（ADMIN / 运营调度）与司机兼管理员正常放行")
    public void adminOrStaffToken_allowed() {
        MobileRoleIsolationInterceptor interceptor = new MobileRoleIsolationInterceptor(null);
        for (List<String> roles : List.of(List.of("ADMIN"), List.of("OPS_DISPATCHER"),
                List.of("ROLE_DRIVER", "ADMIN"))) {
            try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
                stp.when(StpUtil::getRoleList).thenReturn(roles);
                assertTrue(interceptor.preHandle(request, response, new Object()), "应放行: " + roles);
            }
        }
    }
}
