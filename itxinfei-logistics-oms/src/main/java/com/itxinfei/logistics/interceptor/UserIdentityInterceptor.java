package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.common.context.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * 用户身份兜底拦截器（oms 域，R-oms-authz-002）。
 *
 * <p>背景：oms 鉴权口径是「只到登录态」，原先依赖各控制器私有 {@code denyIfNoIdentity()}——
 * 37 个 {@code @RestController} 里只有 19 个有（122 处调用、19 份复制粘贴），其余 18 个无兜底；
 * 而 SameTokenAuthInterceptor 校验的是<b>服务凭证</b>（Same-Token），不是用户身份，
 * 直连端口 + 有效 Same-Token 即可绕过（如 /share/link/** 曾经完全无校验）。</p>
 *
 * <p>本拦截器统一要求 {@code RequestContext.getUserId()}（网关注入的 userid 头）非空，
 * 缺身份一律 401。系统态路径（/internal/**、支付回调、mock、匿名分享页、actuator 等）走
 * {@link #EXCLUDE_PATH_PATTERNS} 白名单放行，避免打断 XXL-Job/内部 Feign/回调链路。</p>
 *
 * <p>完整方法级权限模型（角色/数据归属）不在此处实现，仍由 BFF 侧 {@code @SaCheckPermission}
 * 与 auth 角色数据承担；本拦截器只补「身份存在性」这一层。</p>
 */
public class UserIdentityInterceptor implements HandlerInterceptor {

    /**
     * 允许无用户身份的路径（系统态/匿名设计端点）。
     * 新增条目必须说明理由，禁止把业务接口加进来。
     */
    public static final List<String> EXCLUDE_PATH_PATTERNS = List.of(
            // 容器探活 / 文档
            "/actuator/**", "/favicon.ico", "/error",
            "/swagger-ui/**", "/v3/api-docs/**", "/webjars/**",
            // 支付渠道回调：渠道服务器发起，无登录态，防伪造由验签保障
            "/pay/callback/**",
            // dev mock 数据生成器（生产 Bean 不装配）
            "/mock/**",
            // 运单分享页免登录只读视图（凭 32 位随机 token 鉴权，只暴露脱敏字段）
            "/share/public/**",
            // 服务间内部 Feign 端点：只有服务凭证（Same-Token），没有用户身份
            "/**/internal/**");

    /** 401 响应体（与 Result.error(401, msg) 同构，避免为此引入 JSON 序列化依赖） */
    private static final String UNAUTHORIZED_BODY = "{\"code\":401,\"msg\":\"未登录或身份信息缺失\"}";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String userId = RequestContext.getUserId();
        if (userId != null && !userId.isBlank()) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(UNAUTHORIZED_BODY);
        return false;
    }
}
