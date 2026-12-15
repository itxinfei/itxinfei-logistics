package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 端级角色绑定拦截器单测：未配置角色直接放行且不查 sa-token；配置后 checkRoleOr 生效；
 * registerIfConfigured 空属性不注册、有效属性按 /** + 排除路径注册。
 */
@DisplayName("端级角色拦截器")
class RequiredRoleInterceptorTest {

    @Test
    @DisplayName("未配置角色 → 放行且不触碰 sa-token")
    void testNoRolesBypass() throws Exception {
        RequiredRoleInterceptor interceptor = new RequiredRoleInterceptor();
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            assertTrue(interceptor.preHandle(mock(HttpServletRequest.class),
                    mock(HttpServletResponse.class), new Object()));
            stp.verifyNoInteractions();
        }
    }

    @Test
    @DisplayName("配置角色 → StpUtil.checkRoleOr 调用后放行")
    void testCheckRoleOr() throws Exception {
        RequiredRoleInterceptor interceptor = new RequiredRoleInterceptor("ADMIN", "DRIVER");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            assertTrue(interceptor.preHandle(mock(HttpServletRequest.class),
                    mock(HttpServletResponse.class), new Object()));
            stp.verify(() -> StpUtil.checkRoleOr("ADMIN", "DRIVER"));
        }
    }

    @Test
    @DisplayName("registerIfConfigured：属性空白不注册")
    void testRegisterSkippedWhenBlank() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        RequiredRoleInterceptor.registerIfConfigured(registry, null);
        RequiredRoleInterceptor.registerIfConfigured(registry, "  ");
        verify(registry, never()).addInterceptor(any(HandlerInterceptor.class));
    }

    @Test
    @DisplayName("registerIfConfigured：有效属性注册 /**，排除 actuator/favicon + 默认匿名入口")
    void testRegisterWithPaths() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class);
        when(registry.addInterceptor(any(HandlerInterceptor.class))).thenReturn(registration);
        when(registration.addPathPatterns(any(String[].class))).thenReturn(registration);
        when(registration.excludePathPatterns(any(String[].class))).thenReturn(registration);

        RequiredRoleInterceptor.registerIfConfigured(registry, " DRIVER , ADMIN ");

        verify(registry).addInterceptor(any(HandlerInterceptor.class));
        verify(registration).addPathPatterns("/**");
        verify(registration).excludePathPatterns(
                "/actuator/**", "/favicon.ico",
                "/auth/anno/**", "/api/auth/anno/**");
    }

    @Test
    @DisplayName("registerIfConfigured：显式匿名清单覆盖默认，空白回落默认")
    void testRegisterAnonymousPathsOverride() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class);
        when(registry.addInterceptor(any(HandlerInterceptor.class))).thenReturn(registration);
        when(registration.addPathPatterns(any(String[].class))).thenReturn(registration);
        when(registration.excludePathPatterns(any(String[].class))).thenReturn(registration);

        RequiredRoleInterceptor.registerIfConfigured(registry, "ADMIN", " /foo/anon/** , ,/bar/anon/** ");
        verify(registration).excludePathPatterns(
                "/actuator/**", "/favicon.ico", "/foo/anon/**", "/bar/anon/**");

        // 空白（null / 全空白）回落内置默认，不产生空串
        InterceptorRegistry second = mock(InterceptorRegistry.class);
        InterceptorRegistration secondReg = mock(InterceptorRegistration.class);
        when(second.addInterceptor(any(HandlerInterceptor.class))).thenReturn(secondReg);
        when(secondReg.addPathPatterns(any(String[].class))).thenReturn(secondReg);
        when(secondReg.excludePathPatterns(any(String[].class))).thenReturn(secondReg);
        RequiredRoleInterceptor.registerIfConfigured(second, "ADMIN", "   ");
        verify(secondReg).excludePathPatterns(
                "/actuator/**", "/favicon.ico",
                "/auth/anno/**", "/api/auth/anno/**");
    }
}
