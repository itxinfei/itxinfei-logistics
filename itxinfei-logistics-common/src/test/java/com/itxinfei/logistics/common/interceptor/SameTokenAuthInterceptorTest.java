package com.itxinfei.logistics.common.interceptor;

import cn.dev33.satoken.same.SaSameUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.MDC;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Same-Token 入站鉴权拦截器单测：有效凭证放行、无效/异常 fail-close 401、非控制器跳过校验、MDC 生命周期。
 */
@DisplayName("Same-Token 鉴权拦截器")
class SameTokenAuthInterceptorTest {

    private final SameTokenAuthInterceptor interceptor = new SameTokenAuthInterceptor();

    @BeforeEach
    void cleanMdcBefore() {
        MDC.remove("traceId");
    }

    @AfterEach
    void cleanMdcAfter() {
        MDC.remove("traceId");
    }

    @Test
    @DisplayName("有效 Same-Token：checkToken 不抛异常即放行，traceId 落 MDC")
    void testValidTokenPasses() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getHeader("X-Trace-Id")).thenReturn("same-trace");
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn("tok-1");

        try (MockedStatic<SaSameUtil> mocked = Mockito.mockStatic(SaSameUtil.class)) {
            mocked.when(() -> SaSameUtil.checkToken(anyString())).thenAnswer(inv -> null);

            assertTrue(interceptor.preHandle(request, response, mock(org.springframework.web.method.HandlerMethod.class)));
            mocked.verify(() -> SaSameUtil.checkToken("tok-1"));
            assertTrue("same-trace".equals(MDC.get("traceId")));
        }
    }

    @Test
    @DisplayName("无效/缺失 Same-Token：fail-close 401 + JSON 提示 + 立即清 MDC")
    void testInvalidTokenRejected() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        StringWriter sw = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(sw));
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn("bad-token");
        when(request.getRequestURI()).thenReturn("/api/echo");

        try (MockedStatic<SaSameUtil> mocked = Mockito.mockStatic(SaSameUtil.class)) {
            mocked.when(() -> SaSameUtil.checkToken(anyString()))
                    .thenThrow(new RuntimeException("token invalid"));

            assertFalse(interceptor.preHandle(request, response,
                    mock(org.springframework.web.method.HandlerMethod.class)));
            mocked.verify(() -> SaSameUtil.checkToken("bad-token"));
        }

        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        assertNull(MDC.get("traceId"));
        assertTrue(sw.toString().contains("Same-Token"));
    }

    @Test
    @DisplayName("非 HandlerMethod：跳过 Same-Token 校验直接放行")
    void testNonHandlerMethodSkipsCheck() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);

        try (MockedStatic<SaSameUtil> mocked = Mockito.mockStatic(SaSameUtil.class)) {
            assertTrue(interceptor.preHandle(request, response, new Object()));
            mocked.verify(() -> SaSameUtil.checkToken(anyString()), Mockito.never());
        }
    }

    @Test
    @DisplayName("afterCompletion 清理 MDC，防线程复用串号")
    void testAfterCompletionClearsMdc() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Trace-Id")).thenReturn("same-x");

        try (MockedStatic<SaSameUtil> mocked = Mockito.mockStatic(SaSameUtil.class)) {
            mocked.when(() -> SaSameUtil.checkToken(anyString())).thenAnswer(inv -> null);
            when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn("t");
            assertTrue(interceptor.preHandle(request, mock(HttpServletResponse.class),
                    mock(org.springframework.web.method.HandlerMethod.class)));
            assertTrue("same-x".equals(MDC.get("traceId")));
        }

        interceptor.afterCompletion(request, mock(HttpServletResponse.class), null, null);
        assertNull(MDC.get("traceId"));
    }
}
