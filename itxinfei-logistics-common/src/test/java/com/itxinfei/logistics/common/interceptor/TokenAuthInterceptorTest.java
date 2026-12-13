package com.itxinfei.logistics.common.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.web.method.HandlerMethod;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 服务端兜底鉴权拦截器单测：非控制器放行、放行前缀、缺 userid 头拒绝并清理 MDC、正常放行。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Token 鉴权拦截器")
class TokenAuthInterceptorTest {

    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;

    private final TokenAuthInterceptor interceptor = new TokenAuthInterceptor();

    @BeforeEach
    void cleanMdcBefore() {
        MDC.remove("traceId");
    }

    @AfterEach
    void cleanMdcAfter() {
        MDC.remove("traceId");
    }

    private StringWriter mockWriter() throws Exception {
        StringWriter sw = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(sw));
        return sw;
    }

    @Test
    @DisplayName("非 HandlerMethod（静态资源）放行，缺失时兜底生成 traceId 入 MDC")
    void testNonHandlerMethodPasses() throws Exception {
        when(request.getHeader("X-Trace-Id")).thenReturn(null);

        assertTrue(interceptor.preHandle(request, response, new Object()));
        assertNotNull(MDC.get("traceId"));
    }

    @Test
    @DisplayName("放行前缀（/swagger 等）不校验 userid 直接通过，traceId 取网关头")
    void testExcludePrefixPasses() throws Exception {
        when(request.getHeader("X-Trace-Id")).thenReturn("trace-abc");
        when(request.getRequestURI()).thenReturn("/swagger-ui/index.html");

        assertTrue(interceptor.preHandle(request, response, mock(HandlerMethod.class)));
        assertTrue("trace-abc".equals(MDC.get("traceId")));
    }

    @Test
    @DisplayName("缺少 userid 头：401 + JSON 提示 + 立即清 MDC（afterCompletion 不会被调）")
    void testMissingUserIdRejected() throws Exception {
        when(request.getHeader("X-Trace-Id")).thenReturn("trace-rej");
        when(request.getRequestURI()).thenReturn("/api/orders");
        when(request.getHeader("userid")).thenReturn("");
        StringWriter body = mockWriter();

        assertFalse(interceptor.preHandle(request, response, mock(HandlerMethod.class)));
        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        assertNull(MDC.get("traceId"));
        assertTrue(body.toString().contains("未登录或身份信息缺失"));
    }

    @Test
    @DisplayName("带 userid 头放行，MDC 保留 traceId 直至 afterCompletion 清理")
    void testUserIdPresentPassesAndCleanup() throws Exception {
        when(request.getHeader("X-Trace-Id")).thenReturn("trace-ok");
        when(request.getRequestURI()).thenReturn("/api/orders");
        when(request.getHeader("userid")).thenReturn("1001");

        assertTrue(interceptor.preHandle(request, response, mock(HandlerMethod.class)));
        assertTrue("trace-ok".equals(MDC.get("traceId")));

        interceptor.afterCompletion(request, response, mock(HandlerMethod.class), null);
        assertNull(MDC.get("traceId"));
    }
}
