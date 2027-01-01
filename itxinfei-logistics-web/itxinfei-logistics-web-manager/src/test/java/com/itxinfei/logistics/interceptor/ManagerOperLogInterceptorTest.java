package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.DTO.AuditLogDTO;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;
import com.itxinfei.logistics.common.operationlog.SysOperationLogMapper;
import com.itxinfei.logistics.feign.LogFeign;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * 管理端 BFF 操作日志拦截器单测（SYS-06）。
 *
 * <p>锁死两条口径：① 写请求按方法记 新增/修改/删除；
 * ② GET 只有「查看明文」（URI 以 /plaintext 结尾）入审计，普通查询不入，避免日志被列表查询打爆。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@ExtendWith(MockitoExtension.class)
class ManagerOperLogInterceptorTest {

    @Mock
    private LogFeign logFeign;

    @Mock
    private SysOperationLogMapper logMapper;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    private ManagerOperLogInterceptor interceptor;

    @BeforeEach
    void setUp() {
        OperLogRecorder recorder = new OperLogRecorder();
        // mapper 改为可选注入（纯 BFF 无数据源），单测用反射注入 mock
        org.springframework.test.util.ReflectionTestUtils.setField(recorder, "logMapper", logMapper);
        interceptor = new ManagerOperLogInterceptor(logFeign, recorder);
    }

    private void dispatch(String method, String uri, int status) {
        // 非审计路径会在读取状态码/客户端 IP 前 return，桩按 lenient 处理避免严格模式误报
        org.mockito.Mockito.lenient().when(request.getMethod()).thenReturn(method);
        org.mockito.Mockito.lenient().when(request.getRequestURI()).thenReturn(uri);
        org.mockito.Mockito.lenient().when(request.getRemoteAddr()).thenReturn("10.0.0.1");
        org.mockito.Mockito.lenient().when(response.getStatus()).thenReturn(status);
        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);
    }

    @Test
    @DisplayName("GET 查看明文（member/{id}/plaintext）入审计，动作为「查看明文」")
    void getPlaintextAudited() {
        dispatch("GET", "/user-center/member/9/plaintext", 200);

        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        // 审计上报已改异步投递（R-web-mgr-svc-004），断言需等待线程池执行完成
        verify(logFeign, timeout(2000)).record(captor.capture());
        AuditLogDTO dto = captor.getValue();
        assertEquals("查看明文", dto.getActionType());
        assertEquals("manager·查看明文", dto.getTitle());
        assertEquals("/user-center/member/9/plaintext", dto.getRequestUri());
        assertEquals(1, dto.getStatus());
        assertEquals("OPER", dto.getLogType());
    }

    @Test
    @DisplayName("GET 证件明文（承运商/车辆/司机）同样入审计")
    void getCertPlaintextAudited() {
        dispatch("GET", "/base/carrier/12/plaintext", 200);

        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        verify(logFeign, timeout(2000)).record(captor.capture());
        assertEquals("查看明文", captor.getValue().getActionType());
    }

    @Test
    @DisplayName("GET 导出（/export 与 -export 两种结尾）入审计，动作为「导出」")
    void getExportAudited() {
        dispatch("GET", "/statement/9/export", 200);
        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        verify(logFeign, timeout(2000)).record(captor.capture());
        assertEquals("导出", captor.getValue().getActionType());
        assertEquals("manager·导出", captor.getValue().getTitle());

        dispatch("GET", "/payable/monthly-export", 200);
        verify(logFeign, timeout(2000).times(2)).record(captor.capture());
        assertEquals("导出", captor.getValue().getActionType());
    }

    @Test
    @DisplayName("GET 普通列表/详情不入审计")
    void getNormalQueryNotAudited() {
        dispatch("GET", "/user-center/member/page", 200);
        verify(logFeign, never()).record(any());

        dispatch("GET", "/user-center/member/9", 200);
        verify(logFeign, never()).record(any());
    }

    @Test
    @DisplayName("POST/PUT/DELETE 分别记 新增/修改/删除")
    void writeActionsAudited() {
        dispatch("POST", "/user-center/member", 200);
        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        verify(logFeign, timeout(2000)).record(captor.capture());
        assertEquals("新增", captor.getValue().getActionType());

        dispatch("PUT", "/user-center/member/9", 200);
        verify(logFeign, timeout(2000).times(2)).record(captor.capture());
        assertEquals("修改", captor.getValue().getActionType());

        dispatch("DELETE", "/user-center/member/9", 200);
        verify(logFeign, timeout(2000).times(3)).record(captor.capture());
        assertEquals("删除", captor.getValue().getActionType());
    }

    @Test
    @DisplayName("查看明文失败（状态码 >=400）记为失败，便于追异常访问")
    void plaintextFailureMarkedFailed() {
        dispatch("GET", "/user-center/member/9/plaintext", 403);

        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        verify(logFeign, timeout(2000)).record(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
    }

    @Test
    @DisplayName("GET 其他方法（HEAD/OPTIONS）不产生审计")
    void otherMethodsNotAudited() {
        dispatch("OPTIONS", "/user-center/member/9/plaintext", 200);
        verify(logFeign, never()).record(any());
    }

    @Test
    @DisplayName("IP 与 User-Agent 经公共组件填入上报字段（2026-12-26 口径统一）")
    void ipAndUserAgentFilled() {
        org.mockito.Mockito.lenient().when(request.getMethod()).thenReturn("POST");
        org.mockito.Mockito.lenient().when(request.getRequestURI()).thenReturn("/user-center/member");
        org.mockito.Mockito.lenient().when(request.getHeader("X-Real-IP")).thenReturn("1.2.3.4");
        org.mockito.Mockito.lenient().when(request.getHeader("User-Agent"))
                .thenReturn("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/126.0 Safari/537.36");
        org.mockito.Mockito.lenient().when(response.getStatus()).thenReturn(200);
        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);

        ArgumentCaptor<AuditLogDTO> captor = ArgumentCaptor.forClass(AuditLogDTO.class);
        verify(logFeign, timeout(2000)).record(captor.capture());
        assertEquals("1.2.3.4", captor.getValue().getIp());
        assertEquals("PC", captor.getValue().getDevice());
        assertEquals("Chrome", captor.getValue().getBrowser());
        assertEquals("Windows", captor.getValue().getOs());
    }
}
