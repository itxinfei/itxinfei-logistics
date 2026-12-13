package com.itxinfei.logistics.common.advice;

import cn.dev33.satoken.exception.NotPermissionException;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.feign.FeignResultException;
import com.itxinfei.logistics.common.utils.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 全局异常映射单测：各分支 Result 的 code/msg，以及方法上 {@link ResponseStatus} 声明的 HTTP 状态。
 */
@DisplayName("全局异常处理")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /** 读取处理方法上 @ResponseStatus 声明的 HTTP 状态（无注解返回 null）。 */
    private HttpStatus statusOf(String methodName) {
        for (Method m : GlobalExceptionHandler.class.getDeclaredMethods()) {
            if (m.getName().equals(methodName)) {
                ResponseStatus rs = m.getAnnotation(ResponseStatus.class);
                return rs == null ? null : rs.value();
            }
        }
        throw new IllegalStateException("no such handler method: " + methodName);
    }

    private static void assertResult(Result result, int code, String msg) {
        assertEquals(Integer.valueOf(code), result.get("code"));
        assertEquals(msg, result.get("msg"));
    }

    @Test
    @DisplayName("XfException：透传业务 code/msg，HTTP 无注解（200 壳）")
    void testHandleXfException() {
        Result r = handler.handlePdException(new XfException("余额不足", 40001));
        assertResult(r, 40001, "余额不足");
        assertNull(statusOf("handlePdException"));
    }

    @Test
    @DisplayName("FeignResultException：code 为 null 兜底 500，否则透传下游 code")
    void testHandleFeignResult() {
        assertResult(handler.handleFeignResult(new FeignResultException(null, "down fail")),
                500, "down fail");
        assertResult(handler.handleFeignResult(new FeignResultException(40002, "下游校验失败")),
                40002, "下游校验失败");
        assertNull(statusOf("handleFeignResult"));
    }

    @Test
    @DisplayName("权限不足：403 + 固定文案")
    void testHandleNotPermission() {
        NotPermissionException e = mock(NotPermissionException.class);
        when(e.getMessage()).thenReturn("无权限");
        assertResult(handler.handleNotPermission(e), 403, "无权访问该功能");
        assertEquals(HttpStatus.FORBIDDEN, statusOf("handleNotPermission"));
    }

    @Test
    @DisplayName("参数校验：有字段错误取首条 message；无字段错误用默认文案，均 400")
    void testHandleValidation() {
        BindingResult bindingResult = mock(BindingResult.class);
        FieldError fieldError = mock(FieldError.class);
        when(fieldError.getDefaultMessage()).thenReturn("不能为空");
        when(bindingResult.getFieldError()).thenReturn(fieldError);

        BindException withError = mock(BindException.class);
        when(withError.getBindingResult()).thenReturn(bindingResult);
        assertResult(handler.handleValidation(withError), 400, "不能为空");

        BindException noError = mock(BindException.class);
        when(noError.getBindingResult()).thenReturn(mock(BindingResult.class));
        assertResult(handler.handleValidation(noError), 400, "参数校验失败");

        assertEquals(HttpStatus.BAD_REQUEST, statusOf("handleValidation"));
    }

    @Test
    @DisplayName("非法参数等：400 + 「请求参数错误」")
    void testHandleBadRequest() {
        assertResult(handler.handleBadRequest(new IllegalArgumentException("bad")), 400, "请求参数错误");
        assertEquals(HttpStatus.BAD_REQUEST, statusOf("handleBadRequest"));
    }

    @Test
    @DisplayName("请求方法不支持：405")
    void testHandleMethodNotSupported() {
        assertResult(handler.handleMethodNotSupported(
                        mock(HttpRequestMethodNotSupportedException.class)), 405, "请求方法不支持");
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, statusOf("handleMethodNotSupported"));
    }

    @Test
    @DisplayName("媒体类型不支持：415")
    void testHandleMediaType() {
        assertResult(handler.handleMediaType(mock(HttpMediaTypeNotSupportedException.class)),
                415, "不支持的请求媒体类型");
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, statusOf("handleMediaType"));
    }

    @Test
    @DisplayName("静态资源/路由不存在：404「接口不存在」")
    void testHandleNotFoundPaths() {
        assertResult(handler.handleNoResourceFound(mock(NoResourceFoundException.class)),
                404, "接口不存在");
        assertEquals(HttpStatus.NOT_FOUND, statusOf("handleNoResourceFound"));

        assertResult(handler.handleNoHandlerFound(mock(NoHandlerFoundException.class)),
                404, "接口不存在");
        assertEquals(HttpStatus.NOT_FOUND, statusOf("handleNoHandlerFound"));
    }

    @Test
    @DisplayName("兜底异常：500 + 统一文案，不外露细节")
    void testHandleException() {
        assertResult(handler.handleException(new IllegalStateException("boom")),
                500, "系统繁忙，请稍后重试");
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, statusOf("handleException"));
    }
}
