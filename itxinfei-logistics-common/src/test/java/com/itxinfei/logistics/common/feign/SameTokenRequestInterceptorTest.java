package com.itxinfei.logistics.common.feign;

import cn.dev33.satoken.same.SaSameUtil;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

/**
 * Feign 出站拦截器单测：Same-Token 注入、登录 token 透传（请求头优先、否则 StpUtil）、tenantId 透传
 * （请求头优先、否则 TenantContextHolder）；任一步失败不阻断其余步骤。
 * 用真实 RequestTemplate 读 headers()，规避 mock 对 header(String, String...) 重载的歧义。
 */
@DisplayName("Feign 出站 Same-Token 拦截器")
class SameTokenRequestInterceptorTest {

    private static final String SAME_TOKEN_HEADER = SaSameUtil.SAME_TOKEN;
    private static final String TOKEN_HEADER = SameTokenRequestInterceptor.TOKEN_HEADER;
    private static final String TENANT_HEADER = SameTokenRequestInterceptor.TENANT_HEADER;

    private final SameTokenRequestInterceptor interceptor = new SameTokenRequestInterceptor();

    private void setupRequest(String token, String tenantId) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        if (token != null) {
            req.addHeader(TOKEN_HEADER, token);
        }
        if (tenantId != null) {
            req.addHeader(TENANT_HEADER, tenantId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
    }

    @AfterEach
    void cleanup() {
        RequestContextHolder.resetRequestAttributes();
        TenantContextHolder.clear();
    }

    private static boolean hasHeader(RequestTemplate template, String name, String expected) {
        Collection<String> values = template.headers().get(name);
        return values != null && values.contains(expected);
    }

    private static boolean containsKey(RequestTemplate template, String name) {
        return template.headers().containsKey(name);
    }

    @Test
    @DisplayName("Same-Token 注入到出站头")
    void testSameTokenInjected() {
        RequestTemplate template = new RequestTemplate();
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            same.when(SaSameUtil::getToken).thenReturn("same-1");
            interceptor.apply(template);
            assertTrue(hasHeader(template, SAME_TOKEN_HEADER, "same-1"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("Same-Token 获取失败不阻断：tenantId 仍透传")
    void testSameTokenFailureDoesNotBreakOthers() {
        RequestTemplate template = new RequestTemplate();
        setupRequest(null, "7");
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            same.when(SaSameUtil::getToken).thenThrow(new RuntimeException("redis down"));
            interceptor.apply(template);
            assertFalse(containsKey(template, SAME_TOKEN_HEADER), template.headers().toString());
            assertTrue(hasHeader(template, TENANT_HEADER, "7"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("登录 token：请求头优先透传，不回退 StpUtil")
    void testTokenFromRequestHeader() {
        RequestTemplate template = new RequestTemplate();
        setupRequest("tk-req", null);
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenValue).thenReturn("tk-should-not-use");
            interceptor.apply(template);
            assertTrue(hasHeader(template, TOKEN_HEADER, "tk-req"), template.headers().toString());
            assertFalse(hasHeader(template, TOKEN_HEADER, "tk-should-not-use"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("无请求上下文时 token 回退 StpUtil.getTokenValue()")
    void testTokenFallbackToStpUtil() {
        RequestTemplate template = new RequestTemplate();
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenValue).thenReturn("tk-stp");
            interceptor.apply(template);
            assertTrue(hasHeader(template, TOKEN_HEADER, "tk-stp"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("tenantId：请求头优先于 TenantContextHolder")
    void testTenantIdHeaderWins() {
        RequestTemplate template = new RequestTemplate();
        setupRequest(null, "7");
        TenantContextHolder.setTenantId(9L);
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            interceptor.apply(template);
            assertTrue(hasHeader(template, TENANT_HEADER, "7"), template.headers().toString());
            assertFalse(hasHeader(template, TENANT_HEADER, "9"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("无请求头时 tenantId 取 TenantContextHolder")
    void testTenantIdFallbackToContext() {
        RequestTemplate template = new RequestTemplate();
        TenantContextHolder.setTenantId(9L);
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            interceptor.apply(template);
            assertTrue(hasHeader(template, TENANT_HEADER, "9"), template.headers().toString());
        }
    }

    @Test
    @DisplayName("无任何凭证来源时三个头都不写入")
    void testNoCredentialsNoHeaders() {
        RequestTemplate template = new RequestTemplate();
        try (MockedStatic<SaSameUtil> same = mockStatic(SaSameUtil.class);
             MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            same.when(SaSameUtil::getToken).thenThrow(new RuntimeException("no redis"));
            interceptor.apply(template);
            assertFalse(containsKey(template, SAME_TOKEN_HEADER), template.headers().toString());
            assertFalse(containsKey(template, TOKEN_HEADER), template.headers().toString());
            assertFalse(containsKey(template, TENANT_HEADER), template.headers().toString());
        }
    }
}
