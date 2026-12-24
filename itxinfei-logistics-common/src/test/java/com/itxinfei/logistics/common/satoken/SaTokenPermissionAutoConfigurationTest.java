package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.stp.StpInterface;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 共享 Sa-Token 权限装配单测：Bean 类型、@ConditionalOnClass 守卫、
 * required-roles 逗号拆分/去空白/过滤空串与拦截路径口径。
 */
@DisplayName("共享Sa-Token权限装配")
class SaTokenPermissionAutoConfigurationTest {

    private final SaTokenPermissionAutoConfiguration configuration = new SaTokenPermissionAutoConfiguration();

    @Test
    @DisplayName("sharedSessionStpInterface() 产出共享会话实现")
    void stpInterfaceBean() {
        StpInterface stpInterface = configuration.sharedSessionStpInterface();
        assertNotNull(stpInterface);
        assertTrue(stpInterface instanceof SharedSessionStpInterface);
    }

    @Test
    @DisplayName("@ConditionalOnClass(StpInterface) 保证未引 sa-token 的服务跳过")
    void conditionalOnClass() {
        var annotation = SaTokenPermissionAutoConfiguration.class
                .getAnnotation(org.springframework.boot.autoconfigure.condition.ConditionalOnClass.class);
        assertNotNull(annotation);
        assertEquals(1, annotation.value().length);
        assertEquals(StpInterface.class, annotation.value()[0]);
    }

    @Test
    @DisplayName("required-roles 拆分去空白并注册 /**，排除 actuator 与 favicon")
    void requiredRolesParsingAndRegistration() throws Exception {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class);
        when(registry.addInterceptor(any(HandlerInterceptor.class))).thenReturn(registration);
        when(registration.addPathPatterns(anyString())).thenReturn(registration);
        when(registration.excludePathPatterns(any(String[].class))).thenReturn(registration);

        configuration.requiredRoleInterceptorConfigurer(" DRIVER , ADMIN ,, ", null)
                .addInterceptors(registry);

        // 捕获实际注册的拦截器，读私有 roles 字段验证解析结果
        org.mockito.ArgumentCaptor<HandlerInterceptor> captor =
                org.mockito.ArgumentCaptor.forClass(HandlerInterceptor.class);
        verify(registry).addInterceptor(captor.capture());
        Field rolesField = RequiredRoleInterceptor.class.getDeclaredField("requiredRoles");
        rolesField.setAccessible(true);
        assertArrayEquals(new String[]{"DRIVER", "ADMIN"}, (String[]) rolesField.get(captor.getValue()));

        verify(registration).addPathPatterns("/**");
        // 匿名入口必须放行：否则 BFF（剥前缀后的 /auth/anno/**）与网关直达 auth（/api/auth/anno/**）的登录页都拿不到验证码
        verify(registration).excludePathPatterns("/actuator/**", "/favicon.ico",
                "/auth/anno/**", "/api/auth/anno/**");
    }

    @Test
    @DisplayName("anonymous-paths 自定义生效且去空白、过滤空串")
    void anonymousPathsOverride() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class);
        when(registry.addInterceptor(any(HandlerInterceptor.class))).thenReturn(registration);
        when(registration.addPathPatterns(anyString())).thenReturn(registration);
        when(registration.excludePathPatterns(any(String[].class))).thenReturn(registration);

        configuration.requiredRoleInterceptorConfigurer("ADMIN", " /a/anon/** , ,/b/anon/** ")
                .addInterceptors(registry);

        verify(registration).excludePathPatterns("/actuator/**", "/favicon.ico",
                "/a/anon/**", "/b/anon/**");
    }

    @Test
    @DisplayName("单角色正常注册；全空白角色不注册（RequiredRoleInterceptor 空角色分支会放行，配了等于没配）")
    void singleAndBlankRoles() {
        assertEquals(1, rolesOf(configure("ADMIN")));

        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        configure("   ").addInterceptors(registry);
        verifyNoInteractions(registry);
    }

    private org.springframework.web.servlet.config.annotation.WebMvcConfigurer configure(String roles) {
        return configuration.requiredRoleInterceptorConfigurer(roles, null);
    }

    private int rolesOf(org.springframework.web.servlet.config.annotation.WebMvcConfigurer configurer) {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class);
        when(registry.addInterceptor(any(HandlerInterceptor.class))).thenReturn(registration);
        when(registration.addPathPatterns(anyString())).thenReturn(registration);
        when(registration.excludePathPatterns(any(String[].class))).thenReturn(registration);
        configurer.addInterceptors(registry);

        org.mockito.ArgumentCaptor<HandlerInterceptor> captor =
                org.mockito.ArgumentCaptor.forClass(HandlerInterceptor.class);
        verify(registry).addInterceptor(captor.capture());
        try {
            Field rolesField = RequiredRoleInterceptor.class.getDeclaredField("requiredRoles");
            rolesField.setAccessible(true);
            return ((String[]) rolesField.get(captor.getValue())).length;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

}
