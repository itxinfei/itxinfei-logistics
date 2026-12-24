package com.itxinfei.logistics.common.context;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.satoken.SaSessionAuthKeys;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * RequestContext 单测：请求头口径、非 Web 上下文返回 null、缺头时回退 sa-token 共享 session。
 */
@DisplayName("请求上下文")
class RequestContextTest {

    private HttpServletRequest requestWithHeaders(String userid, String name, String stationid) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("userid")).thenReturn(userid);
        when(request.getHeader("name")).thenReturn(name);
        when(request.getHeader("stationid")).thenReturn(stationid);
        return request;
    }

    private void bindRequest(HttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    @DisplayName("getUserId 读取 userid 请求头")
    void testUserIdFromHeader() {
        bindRequest(requestWithHeaders("1001", null, null));
        assertEquals("1001", RequestContext.getUserId());
    }

    @Test
    @DisplayName("非 Web 上下文 → getUserId/getStationId 返回 null")
    void testNoRequestContext() {
        RequestContextHolder.resetRequestAttributes();
        assertNull(RequestContext.getUserId());
        assertNull(RequestContext.getStationId());
    }

    @Test
    @DisplayName("getUserName 优先取 name 请求头，不触发 session 回退")
    void testUserNameFromHeader() {
        bindRequest(requestWithHeaders(null, "张三", null));
        assertEquals("张三", RequestContext.getUserName());
    }

    @Test
    @DisplayName("name 头缺失/空白 → 回退 sa-token 共享 session")
    void testUserNameFallbackToSession() {
        bindRequest(requestWithHeaders(null, "   ", null));
        SaSession session = mock(SaSession.class);
        when(session.get("name")).thenReturn("李四");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            assertEquals("李四", RequestContext.getUserName());
        }
    }

    @Test
    @DisplayName("getStationId 解析数字；非法格式返回 null")
    void testStationIdParse() {
        bindRequest(requestWithHeaders(null, null, "88"));
        assertEquals(88L, RequestContext.getStationId());

        bindRequest(requestWithHeaders(null, null, "abc"));
        assertNull(RequestContext.getStationId());
    }

    @Test
    @DisplayName("stationid 头缺失 → 回退 session（键 stationId，与 auth 登录写入一致）；session 也无值返回 null")
    void testStationIdFallbackToSession() {
        bindRequest(requestWithHeaders(null, null, null));
        SaSession session = mock(SaSession.class);
        when(session.get(SaSessionAuthKeys.STATION_ID)).thenReturn("99");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            assertEquals(99L, RequestContext.getStationId());
        }

        when(session.get(SaSessionAuthKeys.STATION_ID)).thenReturn(null);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            assertNull(RequestContext.getStationId());
        }
    }
}
