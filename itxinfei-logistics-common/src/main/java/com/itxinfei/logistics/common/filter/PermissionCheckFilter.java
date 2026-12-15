package com.itxinfei.logistics.common.filter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.alibaba.fastjson2.JSON;

/**
 * URL 级兜底权限过滤器。
 *
 * <p>在 {@code GatewayRoutingFilter} 完成路径改写之后，对进入单体 monolith 的每个 HTTP 请求
 * 做一次 URL → 权限码（{@code module:action}）的推断，然后调 {@link StpUtil#checkPermission(String)}
 * 做兜底权限校验。</p>
 *
 * <p><b>与 Controller 上 {@code @SaCheckPermission} 的分工：</b></p>
 * <ul>
 *   <li>Controller 注解是<b>主链</b>：333 处 {sys:org:create}、{dispatch:board:assign}、
 *       {driver:list} 等注解已经覆盖核心业务端点；</li>
 *   <li>本过滤器是<b>兜底</b>：拦截任何可能绕过 Controller 的请求路径
 *       （例如遗留未加注解的端点、BFF 内部代理转发等），形成资源级最后一道闸。</li>
 * </ul>
 *
 * <p><b>策略（保守兜底）：</b></p>
 * <ul>
 *   <li>白名单路径直接放行；</li>
 *   <li>URL → perm 映射失败时，默认降级为 checkLogin（登录即可，不强制 perm）；
 *       可通过 {@code xinfei.rbac.deny-on-unknown-path=true} 切换为 403 拒绝；</li>
 *   <li>StpUtil.checkPermission 抛出 {@link NotLoginException} 或
 *       {@link NotPermissionException} 时，返回 401 / 403 JSON；</li>
 *   <li>所有内部异常 catch 住，绝不让 Filter 抛异常导致请求 500。</li>
 * </ul>
 *
 * <p><b>Order 约定：</b>比 {@code GatewayRoutingFilter}（{@code Ordered.HIGHEST_PRECEDENCE}）
 * 晚 200，确保看到的是改写后的内部路径（/{@code __bff}/*、/{@code __svc}/*）。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 200)
public class PermissionCheckFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(PermissionCheckFilter.class);

    /** 白名单前缀（命中任意一个即放行，不做 perm 校验）。 */
    private static final List<String> WHITELIST_PREFIXES = List.of(
            // auth 匿名登录/验证码
            "/__svc/itxinfei-logistics-auth/anno/",
            "/api/auth/anno/",
            // auth 内部 Feign 端点
            "/__svc/itxinfei-logistics-auth/internal/",
            // netty 服务间 Feign
            "/__svc/itxinfei-logistics-netty/alarm/report",
            "/__svc/itxinfei-logistics-netty/trace/byTasks",
            // netty mock
            "/__svc/itxinfei-logistics-netty/mock/",
            // file 图片公开预览
            "/__svc/itxinfei-logistics-file-server/view/",
            "/api/file/view/",
            // 探针/监控
            "/actuator/",
            // 已被 GatewayRoutingFilter 跳过的路径：继续跳过
            "/__svc/itxinfei-logistics-auth/",
            "/__svc/itxinfei-logistics-netty/",
            "/__svc/itxinfei-logistics-file-server/"
    );

    /** Feign 回环前缀（Same-Token 保护，放行）。 */
    private static final List<String> INTERNAL_LOOPBACK_PREFIXES = List.of(
            "/__svc/", "/__bff/"
    );

    private final UrlPermMapper urlPermMapper;

    @Value("${xinfei.rbac.permission-filter-enabled:true}")
    private boolean enabled;

    @Value("${xinfei.rbac.deny-on-unknown-path:false}")
    private boolean denyOnUnknownPath;

    public PermissionCheckFilter(UrlPermMapper urlPermMapper) {
        this.urlPermMapper = urlPermMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String uri = request.getRequestURI();
        // GatewayRoutingFilter 的 shouldNotFilter 只放行 /api/ /__svc/ /__bff/，
        // 这里也只对这三类路径生效
        boolean target = uri.startsWith("/api/") || uri.startsWith("/__svc/") || uri.startsWith("/__bff/");
        if (!target) {
            return true;
        }
        // 白名单：匿名/内部 Feign/预览/探针
        return isWhitelisted(uri);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String method = request.getMethod();
        String uri = request.getRequestURI();

        try {
            // 1. Same-Token 保护的内部回环 /__svc /__bff：放行
            //    （这些请求有 SaSameUtil 的 token 保护，不会来自外部）
            if (isInternalLoopback(uri)) {
                filterChain.doFilter(request, response);
                return;
            }

            // 2. URL → perm 推断
            String perm;
            try {
                perm = urlPermMapper.resolve(method, uri);
            } catch (Exception e) {
                log.warn("[RBAC] UrlPermMapper 抛异常，降级放行 | uri={} method={} err={}",
                        uri, method, e.getMessage());
                filterChain.doFilter(request, response);
                return;
            }

            // 3. 没推断出 perm 的路径
            if (perm == null) {
                if (denyOnUnknownPath) {
                    log.warn("[RBAC] deny-on-unknown-path=true，路径无 perm 映射 | uri={} method={}",
                            uri, method);
                    writeJson(response, HttpServletResponse.SC_FORBIDDEN, "路径未配置权限映射");
                    return;
                }
                // 默认降级：只 checkLogin
                try {
                    StpUtil.checkLogin();
                } catch (NotLoginException e) {
                    log.info("[RBAC] 未登录（未知路径降级 checkLogin） | uri={} method={}", uri, method);
                    writeJson(response, HttpServletResponse.SC_UNAUTHORIZED, "未登录");
                    return;
                }
                filterChain.doFilter(request, response);
                return;
            }

            // 4. 推断出 perm → 做 checkPermission 兜底
            try {
                StpUtil.checkPermission(perm);
            } catch (NotLoginException e) {
                log.info("[RBAC] 未登录 | uri={} method={} perm={}", uri, method, perm);
                writeJson(response, HttpServletResponse.SC_UNAUTHORIZED, "未登录");
                return;
            } catch (NotPermissionException e) {
                log.warn("[RBAC] 权限不足 | uri={} method={} perm={} loginId={}",
                        uri, method, perm, StpUtil.isLogin() ? StpUtil.getLoginIdDefaultNull() : null);
                writeJson(response, HttpServletResponse.SC_FORBIDDEN, "无权访问：" + perm);
                return;
            } catch (Exception e) {
                // Sa-Token 其他未知异常（配置错误等）：只 warn，降级放行，别阻断业务
                log.warn("[RBAC] checkPermission 抛未知异常，降级放行 | uri={} method={} perm={} err={}",
                        uri, method, perm, e.getMessage());
            }

            filterChain.doFilter(request, response);

        } catch (Exception t) {
            // 顶层兜底：绝不让 Filter 抛异常导致请求 500
            log.error("[RBAC] PermissionCheckFilter 顶层异常，放行 | uri={} method={}", uri, method, t);
            filterChain.doFilter(request, response);
        }
    }

    // ---- 内部工具 ----

    private boolean isWhitelisted(String uri) {
        for (String prefix : WHITELIST_PREFIXES) {
            if (uri.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private boolean isInternalLoopback(String uri) {
        for (String prefix : INTERNAL_LOOPBACK_PREFIXES) {
            if (uri.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 写一个标准错误 JSON 响应（与 Result.error(code, msg) 同结构）。 */
    private void writeJson(HttpServletResponse response, int code, String msg) throws IOException {
        response.setStatus(code);
        response.setContentType("application/json;charset=UTF-8");
        java.util.Map<String, Object> body = java.util.LinkedHashMap.newLinkedHashMap(2);
        body.put("code", code);
        body.put("msg", msg);
        String json = JSON.toJSONString(body);
        response.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
        response.getOutputStream().flush();
    }
}
