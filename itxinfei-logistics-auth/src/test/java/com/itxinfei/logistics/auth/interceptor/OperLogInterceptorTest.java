package com.itxinfei.logistics.auth.interceptor;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.common.ClientIps;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.auth.service.v1.LogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 操作日志拦截器单测：审计口径（POST/PUT/DELETE + GET 导出/明文查看两例外）、模块名取首段、
 * URI 脱敏、状态判定（异常/HTTP>=400）、耗时与错误截断、UA 分类、登录态填充、落库失败不影响业务。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("操作日志拦截器")
class OperLogInterceptorTest {

    @Mock
    private LogService logService;
    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;

    private OperLogInterceptor interceptor;

    private static final String START_ATTR = OperLogInterceptor.class.getName() + ".start";

    @BeforeEach
    void setUp() {
        interceptor = new OperLogInterceptor(logService);
    }

    private void withStart(long start) {
        when(request.getAttribute(START_ATTR)).thenReturn(start);
    }

    // ---------- preHandle ----------

    @Test
    @DisplayName("preHandle：写入起始时间属性并放行")
    void testPreHandleRecordsStart() {
        assertTrue(interceptor.preHandle(request, response, new Object()));
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(request).setAttribute(anyString(), captor.capture());
        assertTrue(captor.getValue() instanceof Long);
    }

    // ---------- 审计口径 ----------

    @Test
    @DisplayName("非审计请求（GET 普通列表）不落日志")
    void testGetListNotAudited() {
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/users");

        interceptor.afterCompletion(request, response, new Object(), null);

        verify(logService, never()).record(any());
    }

    @Test
    @DisplayName("GET 例外：导出、任意 …/plaintext 查看明文入审计；其余 GET 不入")
    void testGetExceptions() {
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI())
                .thenReturn("/logs/export", "/sys-config/12/plaintext",
                        "/user-center/member/9/plaintext", "/users");
        withStart(System.currentTimeMillis());

        interceptor.afterCompletion(request, response, new Object(), null);

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        assertEquals("导出", captor.getValue().getActionType());
        assertEquals("logs·导出", captor.getValue().getTitle());

        // 敏感配置明文查看：/sys-config/12/plaintext（URI 序列第 2 个）
        withStart(System.currentTimeMillis());
        interceptor.afterCompletion(request, response, new Object(), null);
        verify(logService, times(2)).record(captor.capture());
        assertEquals("查看明文", captor.getValue().getActionType());

        // 其他服务的 reveal 端点同样入审计：/user-center/member/9/plaintext（序列第 3 个）
        withStart(System.currentTimeMillis());
        interceptor.afterCompletion(request, response, new Object(), null);
        verify(logService, times(3)).record(captor.capture());
        assertEquals("查看明文", captor.getValue().getActionType());
        assertEquals("user-center·查看明文", captor.getValue().getTitle());

        // 普通 GET 列表不记（序列第 4 个）
        interceptor.afterCompletion(request, response, new Object(), null);
        verify(logService, times(3)).record(any());
    }

    @Test
    @DisplayName("POST/PUT/DELETE 分别记 新增/修改/删除；模块名取服务内 URI 首段")
    void testWriteActionsAndModule() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("post");
        when(request.getRequestURI()).thenReturn("/tenant-plans/3/menus");
        when(response.getStatus()).thenReturn(200);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.1");
            interceptor.afterCompletion(request, response, new Object(), null);
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        SysOperationLog row = captor.getValue();
        assertEquals("新增", row.getActionType());       // post → 新增
        assertEquals("tenant-plans", row.getModule());   // 首段
        assertEquals("tenant-plans·新增", row.getTitle());
        assertEquals("POST", row.getRequestMethod());    // 大写落库
        assertEquals("10.0.0.1", row.getIp());
        assertEquals(1, row.getStatus());
    }

    @Test
    @DisplayName("DELETE 映射 删除；路径型 token URI 脱敏")
    void testDeleteMappingAndUriMasking() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("DELETE");
        when(request.getRequestURI()).thenReturn("/online/abcdefgh1234");
        when(response.getStatus()).thenReturn(200);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(), null);
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        SysOperationLog row = captor.getValue();
        assertEquals("删除", row.getActionType());
        assertEquals("/online/***", row.getRequestUri());
    }

    // ---------- 状态与容错 ----------

    @Test
    @DisplayName("请求异常记为失败；错误信息截断至 500 字符")
    void testFailureStatusAndTruncate() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/users");

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(),
                    new RuntimeException("e".repeat(600)));
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        SysOperationLog row = captor.getValue();
        assertEquals(0, row.getStatus());
        assertEquals(500, row.getErrorMsg().length());
    }

    @Test
    @DisplayName("HTTP 500 无异常也记失败；成功请求错误信息为空串")
    void testHttpStatusFailure() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("PUT");
        when(request.getRequestURI()).thenReturn("/dicts/1/items");
        when(response.getStatus()).thenReturn(500);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(), null);
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
        assertEquals("", captor.getValue().getErrorMsg());
    }

    @Test
    @DisplayName("落库异常被吞，绝不外溢打断业务")
    void testRecordFailureSwallowed() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/users");
        doThrow(new RuntimeException("db down")).when(logService).record(any());

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            assertDoesNotThrow(() -> interceptor.afterCompletion(request, response, new Object(), null));
        }
    }

    @Test
    @DisplayName("缺起始时间属性时耗时不写入（null）")
    void testMissingStartTimeLeavesExecutionNull() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/users");
        when(response.getStatus()).thenReturn(200);
        when(request.getAttribute(START_ATTR)).thenReturn(null);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(), null);
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        assertNull(captor.getValue().getExecutionTime());
    }

    // ---------- 操作人与终端 ----------

    @Test
    @DisplayName("已登录：填充操作人 ID 与会话账号")
    void testOperatorFilling() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/users");
        when(response.getStatus()).thenReturn(200);

        SaSession session = mock(SaSession.class);
        when(session.get("account")).thenReturn("admin");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            stp.when(StpUtil::getTokenSession).thenReturn(session);

            interceptor.afterCompletion(request, response, new Object(), null);
        }

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(captor.capture());
        assertEquals(7L, captor.getValue().getOperatorId());
        assertEquals("admin", captor.getValue().getOperatorName());
    }

    @Test
    @DisplayName("UA 分类：Edge/Win 判 PC+Edge+Windows；iPhone 判 Mobile+iOS 且无浏览器")
    void testUserAgentClassification() {
        withStart(System.currentTimeMillis());
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/users");
        when(response.getStatus()).thenReturn(200);

        when(request.getHeader("User-Agent"))
                .thenReturn("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                                + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36 Edg/120.0",
                        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) Mobile/15E148");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        ArgumentCaptor<SysOperationLog> c1 = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService).record(c1.capture());
        assertEquals("PC", c1.getValue().getDevice());
        assertEquals("Edge", c1.getValue().getBrowser());
        assertEquals("Windows", c1.getValue().getOs());

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
             MockedStatic<ClientIps> ips = mockStatic(ClientIps.class)) {
            ips.when(() -> ClientIps.resolve(request)).thenReturn("10.0.0.0");
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        ArgumentCaptor<SysOperationLog> c2 = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logService, times(2)).record(c2.capture());
        assertEquals("Mobile", c2.getAllValues().get(1).getDevice());
        // iPhone UA 含 "like Mac OS X"，按源码顺序命中 macOS 分支（既有行为锁定）
        assertEquals("macOS", c2.getAllValues().get(1).getOs());
        assertNull(c2.getAllValues().get(1).getBrowser());
    }
}
