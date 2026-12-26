package com.itxinfei.logistics.config;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import feign.Target;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * 本地独立运行装配（仅 {@code standalone} profile 生效），四个 BFF 模块共用。
 *
 * <p>背景：{@code itxinfei-logistics-monolith} 将全部模块打进单个 fat jar 时，
 * 各业务服务与 BFF 存在同 FQN 控制器（如 {@code com.itxinfei.logistics.controller.ManagerOrderController}），
 * 单 JVM 类加载只保留一个（业务侧胜出），BFF 控制器整体缺失，页面接口全部 404。
 * 因此本地开发采用双进程：monolith(8080) 提供全部下游服务，本 BFF 独立进程接管移动端/管理端入口。</p>
 *
 * <p>本配置复刻网关两项行为，不改动任何业务代码：</p>
 * <ol>
 *   <li>入站 StripPrefix：把 {@code /api/<bff>} 两段剥掉后继续走原过滤器链，与微服务版
 *       {@code GatewayRoutingFilter} 一致；同时按 token 注入 {@code userid}/{@code tenantId} 头，
 *       供 {@code TokenAuthInterceptor} 与多租户插件使用；</li>
 *   <li>Feign 回环前缀：把 {@code @FeignClient} 目标改写为 monolith 内部前缀
 *       （{@code /__svc/<服务名>/<类级路径>/<方法路径>}），与单体版
 *       {@code ModulePrefixResolver#prefixForService} 口径一致。</li>
 * </ol>
 */
@Configuration
@Profile("standalone")
public class ManagerStandaloneModeConfig {

    private static final String SVC_PREFIX = "/__svc/";

    @Bean
    public RequestInterceptor standaloneLoopbackPrefixInterceptor() {
        return new RequestInterceptor() {
            @Override
            public void apply(RequestTemplate template) {
                Target<?> target = template.feignTarget();
                if (target == null) {
                    return;
                }
                String serviceName = target.name();
                if (serviceName == null || serviceName.isBlank()) {
                    return;
                }

                URI targetUri = URI.create(target.url());
                String origin = targetUri.getScheme() + "://" + targetUri.getAuthority();
                String classPath = targetUri.getRawPath() == null ? "" : targetUri.getRawPath();
                while (classPath.endsWith("/")) {
                    classPath = classPath.substring(0, classPath.length() - 1);
                }

                String methodPath = template.path();
                // @GetMapping("") 这类空方法路径在 Feign 里会呈现为 "/"，与类级 path 拼接后
                // 产生 "/cargo/" 尾斜杠，monolith 侧路由不匹配返回 404 → 熔断走 fallback
                if (methodPath == null || methodPath.isBlank() || "/".equals(methodPath.trim())) {
                    methodPath = "";
                }

                String fullPath = SVC_PREFIX + serviceName + classPath + methodPath;
                // 已带前缀的请求（重试/重入）不再重复拼接
                if (template.path() != null && template.path().startsWith(SVC_PREFIX)) {
                    return;
                }

                template.target(origin);
                template.uri(fullPath);
            }
        };
    }

    /**
     * 入站路径改写 + 身份头注入。前缀列表由各模块的 {@code application-standalone.yml}
     * 通过 {@code standalone.bff-prefixes} 指定（默认 {@code /api/manager}）。
     */
    @Bean
    public FilterRegistrationBean<BffGatewayEmulatorFilter> bffGatewayEmulatorFilter(
            @Value("${standalone.bff-prefixes:/api/manager}") List<String> prefixes) {
        FilterRegistrationBean<BffGatewayEmulatorFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new BffGatewayEmulatorFilter(prefixes));
        registration.addUrlPatterns("/*");
        registration.setOrder(Integer.MIN_VALUE);
        return registration;
    }

    /** 剥 BFF 前缀并按登录 token 注入身份头；其余请求原样放行。 */
    static final class BffGatewayEmulatorFilter extends OncePerRequestFilter {

        private final List<String> prefixes;

        private BffGatewayEmulatorFilter(List<String> prefixes) {
            this.prefixes = prefixes;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String uri = request.getRequestURI();
            for (String p : prefixes) {
                if (uri.equals(p) || uri.startsWith(p + "/")) {
                    return false;
                }
            }
            return true;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain filterChain) throws ServletException, IOException {
            String prefix = matchPrefix(request.getRequestURI());

            StringBuilder target = new StringBuilder();
            String path = request.getRequestURI();
            String contextPath = request.getContextPath();
            if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
                target.append(contextPath);
                path = path.substring(contextPath.length());
            }
            target.append(path.substring(prefix.length()));

            RewrittenRequest rewritten = new RewrittenRequest(request, target.toString(),
                    resolveUserId(request), resolveTenantId(request));
            ServletRequestPathUtils.parseAndCache(rewritten);
            filterChain.doFilter(rewritten, response);
        }

        private String matchPrefix(String uri) {
            for (String p : prefixes) {
                if (uri.equals(p) || uri.startsWith(p + "/")) {
                    return p;
                }
            }
            return "";
        }

        /** 按共享 Redis 会话解析登录用户ID，无 token/失效时返回 null（下游按未登录处理）。 */
        private String resolveUserId(HttpServletRequest request) {
            String tokenValue = request.getHeader("token");
            if (tokenValue == null || tokenValue.isBlank()) {
                return null;
            }
            try {
                Object loginId = cn.dev33.satoken.stp.StpUtil.getLoginIdByToken(tokenValue);
                return loginId == null ? null : String.valueOf(loginId);
            } catch (Exception ignored) {
                return null;
            }
        }

        /** 从 token 会话读取租户ID（多租户插件口径），缺失返回 null。 */
        private String resolveTenantId(HttpServletRequest request) {
            String tokenValue = request.getHeader("token");
            if (tokenValue == null || tokenValue.isBlank()) {
                return null;
            }
            try {
                Object tid = cn.dev33.satoken.stp.StpUtil.getTokenSessionByToken(tokenValue).get("tenantId");
                return tid == null ? null : String.valueOf(tid);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    /** 覆写路径并追加网关注入的身份头。 */
    private static final class RewrittenRequest extends HttpServletRequestWrapper {

        private final String targetPath;
        private final String userId;
        private final String tenantId;

        private RewrittenRequest(HttpServletRequest request, String targetPath, String userId, String tenantId) {
            super(request);
            this.targetPath = targetPath;
            this.userId = userId;
            this.tenantId = tenantId;
        }

        @Override
        public String getServletPath() {
            return targetPath;
        }

        @Override
        public String getPathInfo() {
            return null;
        }

        @Override
        public String getRequestURI() {
            return targetPath;
        }

        @Override
        public String getHeader(String name) {
            String injected = injectedValue(name);
            return injected != null ? injected : super.getHeader(name);
        }

        /**
         * R-web-courier-005：批量读头同样生效——下游若经 getHeaders/getHeaderNames 遍历请求头，
         * 网关注入的 userid/tenantId 不再「看不见」（此前只覆写了 getHeader(String)）。
         */
        @Override
        public java.util.Enumeration<String> getHeaders(String name) {
            java.util.List<String> values = new java.util.ArrayList<>();
            java.util.Enumeration<String> parentValues = super.getHeaders(name);
            if (parentValues != null) {
                while (parentValues.hasMoreElements()) {
                    values.add(parentValues.nextElement());
                }
            }
            String injected = injectedValue(name);
            if (injected != null && !values.contains(injected)) {
                values.add(injected);
            }
            return java.util.Collections.enumeration(values);
        }

        @Override
        public java.util.Enumeration<String> getHeaderNames() {
            java.util.Set<String> names = new java.util.LinkedHashSet<>();
            java.util.Enumeration<String> parentNames = super.getHeaderNames();
            if (parentNames != null) {
                while (parentNames.hasMoreElements()) {
                    names.add(parentNames.nextElement());
                }
            }
            if (userId != null) {
                names.add("userid");
            }
            if (tenantId != null) {
                names.add("tenantId");
            }
            return java.util.Collections.enumeration(names);
        }

        /** 注入头取值（名字大小写不敏感）；未注入返回 null。 */
        private String injectedValue(String name) {
            if (name == null) {
                return null;
            }
            if (userId != null && "userid".equalsIgnoreCase(name)) {
                return userId;
            }
            if (tenantId != null && "tenantId".equalsIgnoreCase(name)) {
                return tenantId;
            }
            return null;
        }
    }
}
