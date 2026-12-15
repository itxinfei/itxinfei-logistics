package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 端级角色绑定拦截器（X-01 下沉落点，《12》§8.5）。
 *
 * <p>角色校验必须在<b>持有角色数据的下游</b>做：角色来自 itxinfei-logistics-auth 登录时写入
 * token-session 的 {@code roles}（同一 Redis），本拦截器经
 * {@link SharedSessionStpInterface} 零查库读取。网关只做登录态校验（d6c2a08 教训：
 * 网关 classpath 无 StpInterface，checkRole 恒空、全员 403）。</p>
 *
 * <p>由 {@link SaTokenPermissionAutoConfiguration} 在服务配置
 * {@code xinfei.auth.required-roles} 时装配，多角色 OR 关系（任一命中即放行，
 * 通常写"本端角色,ADMIN"）。</p>
 */
public class RequiredRoleInterceptor implements HandlerInterceptor {

    /**
     * 默认匿名放行清单：认证匿名入口。
     *
     * <p>两个前缀并存是因为两种链路的 URI 不同：
     * BFF（standalone）侧 {@code BffGatewayEmulatorFilter} 先剥掉 {@code /api/<端>} 前缀，
     * 拦截器看到的是 {@code /auth/anno/captcha}；生产链路经网关直达 auth 时 URI 仍是
     * {@code /api/auth/anno/captcha}。可用 {@code xinfei.auth.anonymous-paths} 覆盖。</p>
     */
    public static final String DEFAULT_ANONYMOUS_PATHS = "/auth/anno/**,/api/auth/anno/**";

    private static final String[] BUILTIN_EXCLUDES = {"/actuator/**", "/favicon.ico"};

    private final String[] requiredRoles;

    public RequiredRoleInterceptor(String... requiredRoles) {
        this.requiredRoles = requiredRoles;
    }

    /**
     * 解析排除清单：内置探针/静态资源 + 匿名路径配置（空白时回落默认值）。
     */
    public static String[] resolveExcludes(String anonymousPaths) {
        List<String> excludes = new ArrayList<>(Arrays.asList(BUILTIN_EXCLUDES));
        String raw = (anonymousPaths == null || anonymousPaths.isBlank())
                ? DEFAULT_ANONYMOUS_PATHS : anonymousPaths;
        for (String path : raw.split(",")) {
            String trimmed = path.trim();
            if (!trimmed.isEmpty()) {
                excludes.add(trimmed);
            }
        }
        return excludes.toArray(new String[0]);
    }

    /**
     * 供 {@code extends WebMvcConfigurationSupport} 的服务在
     * {@code addInterceptors} 中显式注册——WebMvcConfigurationSupport 会使 Boot MVC
     * 自动装配退避，itxinfei-logistics-common 经 {@code WebMvcConfigurer} 注册的本拦截器不被收集
     * （driver/courier/customer 三端实测失效的根因）。属性空/空白则不注册。
     */
    public static void registerIfConfigured(InterceptorRegistry registry, String requiredRoles) {
        registerIfConfigured(registry, requiredRoles, null);
    }

    /**
     * 同上，另支持显式传入匿名放行清单（空白回落 {@link #DEFAULT_ANONYMOUS_PATHS}）。
     */
    public static void registerIfConfigured(InterceptorRegistry registry, String requiredRoles, String anonymousPaths) {
        if (requiredRoles == null || requiredRoles.isBlank()) {
            return;
        }
        String[] roles = Arrays.stream(requiredRoles.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        registry.addInterceptor(new RequiredRoleInterceptor(roles))
                .addPathPatterns("/**")
                .excludePathPatterns(resolveExcludes(anonymousPaths));
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (requiredRoles == null || requiredRoles.length == 0) {
            return true;
        }
        StpUtil.checkRoleOr(requiredRoles);
        return true;
    }
}
