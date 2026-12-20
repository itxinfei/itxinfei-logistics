package com.itxinfei.logistics.common.interceptor;

import com.itxinfei.logistics.common.context.OrgScopeHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * FEAT-022：请求结束清理组织数据范围线程上下文。
 *
 * <p>Tomcat/线程池会复用线程，而 {@link OrgScopeHolder} 是 ThreadLocal：不清则下一个复用同一线程的
 * 请求可能读到上一位用户的可见机构，造成越权可见。故每个 HTTP 请求结束后必须清理。</p>
 */
public class OrgScopeCleanupInterceptor implements HandlerInterceptor {

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        OrgScopeHolder.clear();
    }
}
