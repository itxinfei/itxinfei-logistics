package com.itxinfei.logistics.common.satoken;

import com.itxinfei.logistics.common.context.TenantResolver;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 严格模式下 HTTP 请求入口的租户强校验（C4 Step 3）。
 *
 * <p>只在 {@code xinfei.tenant.strict=true} 时由
 * {@link SaTokenPermissionAutoConfiguration} 注册。缺租户/租户非法时在<b>控制器执行前</b>
 * 抛 {@code MissingTenantException}（业务 code=403），由全局异常处理收口成
 * 「缺少租户上下文，拒绝访问」，避免落到数据层被 MyBatis 包成 PersistenceException 变 500。
 *
 * <p>只拦 {@link HandlerMethod}：静态资源、探针等非控制器请求放行；匿名认证入口
 * （登录/验证码）与 {@code /actuator/**}、{@code /mock/**} 在注册处排除——
 * 这些请求没有登录态、网关注入不了租户，拦它们会让严格模式直接登不进来。</p>
 */
public class TenantStrictInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        // 解析成功返回租户ID；缺失/非法在严格模式下抛 XfException(code=403)
        TenantResolver.getTenantId();
        return true;
    }
}
