package com.itxinfei.logistics.common.interceptors;

import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Feign 请求头透传拦截器单测：①请求线程头 ②异步快照 ③系统态租户兜底，三级回退与缺失不写头。
 */
@DisplayName("Feign 身份头透传拦截器")
class RequestHeaderInterceptorTest {

    private final RequestHeaderInterceptor interceptor = new RequestHeaderInterceptor();

    private void setupRequest(String userId, String tenantId) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        if (userId != null) {
            req.addHeader(AsyncRequestHeaders.USER_ID, userId);
        }
        if (tenantId != null) {
            req.addHeader(AsyncRequestHeaders.TENANT_ID, tenantId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
    }

    @AfterEach
    void cleanup() {
        RequestContextHolder.resetRequestAttributes();
        TenantContextHolder.clear();
    }

    private static boolean has(RequestTemplate template, String name, String expected) {
        var values = template.headers().get(name);
        return values != null && values.contains(expected);
    }

    @Test
    @DisplayName("请求线程：直接透传 userid/tenantId 头")
    void testFromCurrentRequest() {
        setupRequest("9527", "3");
        RequestTemplate template = new RequestTemplate();
        interceptor.apply(template);
        assertTrue(has(template, AsyncRequestHeaders.USER_ID, "9527"));
        assertTrue(has(template, AsyncRequestHeaders.TENANT_ID, "3"));
    }

    @Test
    @DisplayName("异步线程：无请求上下文时读 AsyncRequestHeaders 快照")
    void testFromAsyncSnapshot() {
        RequestContextHolder.resetRequestAttributes();
        RequestTemplate template = new RequestTemplate();
        Map<String, String> snapshot = Map.of(AsyncRequestHeaders.USER_ID, "u-async",
                AsyncRequestHeaders.TENANT_ID, "t-async");
        AsyncRequestHeaders.runWith(snapshot, () -> {
            interceptor.apply(template);
            return null;
        });
        assertTrue(has(template, AsyncRequestHeaders.USER_ID, "u-async"));
        assertTrue(has(template, AsyncRequestHeaders.TENANT_ID, "t-async"));
    }

    @Test
    @DisplayName("系统态：无请求无快照，tenantId 回退 TenantContextHolder，userid 不写")
    void testSystemTenantFallback() {
        RequestContextHolder.resetRequestAttributes();
        TenantContextHolder.setTenantId(8L);
        RequestTemplate template = new RequestTemplate();
        interceptor.apply(template);
        assertTrue(has(template, AsyncRequestHeaders.TENANT_ID, "8"));
        assertFalse(template.headers().containsKey(AsyncRequestHeaders.USER_ID));
    }

    @Test
    @DisplayName("三级来源全缺 → 两个头都不写入")
    void testNoSourcesNoHeaders() {
        RequestContextHolder.resetRequestAttributes();
        RequestTemplate template = new RequestTemplate();
        interceptor.apply(template);
        assertFalse(template.headers().containsKey(AsyncRequestHeaders.USER_ID));
        assertFalse(template.headers().containsKey(AsyncRequestHeaders.TENANT_ID));
    }
}
