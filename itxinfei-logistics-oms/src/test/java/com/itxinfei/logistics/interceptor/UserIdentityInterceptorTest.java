package com.itxinfei.logistics.interceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UserIdentityInterceptor} 单测（R-oms-authz-002）。
 *
 * <p>锁定三件事：无 userid 头一律 401（含 18 个无私有 denyIfNoIdentity 的控制器场景）；
 * 有 userid 头放行；系统态路径白名单常量确实覆盖 /internal/**、回调、mock、匿名分享页。</p>
 */
class UserIdentityInterceptorTest {

    private final UserIdentityInterceptor interceptor = new UserIdentityInterceptor();

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("缺 userid 头：返回 401，不进入控制器")
    void missingUserIdRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/share/link");
        MockHttpServletResponse response = new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("未登录或身份信息缺失"));
    }

    @Test
    @DisplayName("空白 userid 头：同样 401")
    void blankUserIdRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/order/page");
        request.addHeader("userid", "   ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
    }

    @Test
    @DisplayName("有 userid 头：放行")
    void withUserIdPassed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/order/page");
        request.addHeader("userid", "1000");
        MockHttpServletResponse response = new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertTrue(interceptor.preHandle(request, response, new Object()));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("系统态白名单覆盖内部 Feign / 回调 / mock / 匿名分享页")
    void systemPathsWhitelisted() {
        var patterns = UserIdentityInterceptor.EXCLUDE_PATH_PATTERNS;
        assertTrue(patterns.contains("/**/internal/**"), "内部 Feign 端点必须放行");
        assertTrue(patterns.contains("/pay/callback/**"), "支付回调必须放行");
        assertTrue(patterns.contains("/mock/**"), "dev mock 必须放行");
        assertTrue(patterns.contains("/share/public/**"), "免登录分享页必须放行");
        assertTrue(patterns.contains("/actuator/**"), "容器探活必须放行");
    }
}
