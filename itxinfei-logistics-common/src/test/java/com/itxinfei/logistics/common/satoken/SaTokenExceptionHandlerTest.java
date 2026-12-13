package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotRoleException;
import com.itxinfei.logistics.common.utils.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * Sa-Token 鉴权异常收口单测：401/403 语义、消息文案、类级最高优先级。
 */
@DisplayName("Sa-Token 鉴权异常处理")
class SaTokenExceptionHandlerTest {

    private final SaTokenExceptionHandler handler = new SaTokenExceptionHandler();

    private HttpStatus statusOf(String methodName) {
        for (Method m : SaTokenExceptionHandler.class.getDeclaredMethods()) {
            if (m.getName().equals(methodName)) {
                ResponseStatus rs = m.getAnnotation(ResponseStatus.class);
                return rs == null ? null : rs.value();
            }
        }
        throw new IllegalStateException("no such handler method: " + methodName);
    }

    @Test
    @DisplayName("未登录 → 401 Result")
    void testHandleNotLogin() {
        Result result = handler.handleNotLogin(mock(NotLoginException.class));
        assertEquals(Integer.valueOf(HttpStatus.UNAUTHORIZED.value()), result.get("code"));
        assertEquals("未登录或登录已过期，请重新登录", result.get("msg"));
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf("handleNotLogin"));
    }

    @Test
    @DisplayName("角色不符 → 403 Result")
    void testHandleNotRole() {
        Result result = handler.handleNotRole(mock(NotRoleException.class));
        assertEquals(Integer.valueOf(HttpStatus.FORBIDDEN.value()), result.get("code"));
        assertEquals("无权访问该端功能", result.get("msg"));
        assertEquals(HttpStatus.FORBIDDEN, statusOf("handleNotRole"));
    }

    @Test
    @DisplayName("类级 @Order = 最高优先级")
    void testHighestPrecedence() {
        Order order = SaTokenExceptionHandler.class.getAnnotation(Order.class);
        assertEquals(Ordered.HIGHEST_PRECEDENCE, order.value());
    }
}
