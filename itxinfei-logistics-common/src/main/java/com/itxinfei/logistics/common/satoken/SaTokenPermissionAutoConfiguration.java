package com.itxinfei.logistics.common.satoken;

import cn.dev33.satoken.stp.StpInterface;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 共享 Sa-Token 权限装配（#9 草稿）。
 *
 * <p>仅当 classpath 存在 sa-token（即服务引了 sa-token-spring-boot3-starter，如 itxinfei-logistics-web-manager、
 * itxinfei-logistics-auth）时生效；itxinfei-logistics-common 被 23 个模块依赖，但绝大多数业务服务未引 sa-token，
 * 此 {@code @ConditionalOnClass} 保证对它们零影响。</p>
 *
 * <p>{@code @ConditionalOnMissingBean(StpInterface.class)}：itxinfei-logistics-auth 自己提供了查库的
 * StpInterfaceImpl，本 Bean 不会覆盖它；BFF 未自定义时才装配共享会话版。</p>
 *
 * <p><b>启用方式</b>：已加入 META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports，
 * 凡引 sa-token 的服务自动生效；端级角色绑定需服务显式配置 {@code xinfei.auth.required-roles}。</p>
 */
@Slf4j
@AutoConfiguration
@ConditionalOnClass(StpInterface.class)
public class SaTokenPermissionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(StpInterface.class)
    public StpInterface sharedSessionStpInterface() {
        return new SharedSessionStpInterface();
    }

    /**
     * 严格租户拦截（C4 Step 3）：仅当 {@code xinfei.tenant.strict=true} 时注册。
     *
     * <p>在控制器执行前解析租户，缺失/非法即抛 {@code MissingTenantException}（业务 403），
     * 避免异常从 MyBatis 租户插件深层抛出被包成 PersistenceException → 500「系统繁忙」。
     * 匿名认证入口与探针必须排除，否则严格模式下登录/验证码请求无租户头会被一起拦死。</p>
     */
    @Bean
    @ConditionalOnProperty(name = "xinfei.tenant.strict", havingValue = "true")
    public WebMvcConfigurer tenantStrictInterceptorConfigurer() {
        List<String> excludes = new ArrayList<>(Arrays.asList(RequiredRoleInterceptor.resolveExcludes(null)));
        excludes.add("/mock/**");
        String[] excludePatterns = excludes.toArray(new String[0]);
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new TenantStrictInterceptor())
                        .addPathPatterns("/**")
                        .excludePathPatterns(excludePatterns);
            }
        };
    }

    /**
     * 端级角色绑定（X-01 下沉落点）：仅当服务显式配置 {@code xinfei.auth.required-roles}
     * 时注册，多角色逗号分隔、OR 关系（通常写"本端角色,ADMIN"）。
     *
     * <p>拦截 /**（登录态已由网关校验，此处只做角色）， actuator 探针与认证匿名入口必须排除——
     * actuator 不放行会被 HTTP 探针 401 打成 unhealthy，触发 auto-deploy 全量回滚（两次教训）；
     * 认证匿名入口不放行则登录页拿不到验证码/无法登录（{@code /auth/anno/**} 是 BFF 剥前缀后的 URI，
     * {@code /api/auth/anno/**} 是网关直达 auth 的 URI，清单见
     * {@link RequiredRoleInterceptor#DEFAULT_ANONYMOUS_PATHS}）。</p>
     *
     * <p>匿名放行清单可由 {@code xinfei.auth.anonymous-paths} 覆盖（逗号分隔，空白则用内置默认）。</p>
     *
     * <p>{@link SaTokenExceptionHandler} 走类级条件组件扫描注册（见其类注释），
     * 此处不再用 @Bean 注册以免 BFF 内重复 Bean 定义。</p>
     */
    @Bean
    @ConditionalOnProperty(name = "xinfei.auth.required-roles")
    public WebMvcConfigurer requiredRoleInterceptorConfigurer(
            @Value("${xinfei.auth.required-roles}") String requiredRoles,
            @Value("${xinfei.auth.anonymous-paths:}") String anonymousPaths) {
        String[] roles = Arrays.stream(requiredRoles.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        // 配置了键但值全空白/空串时，RequiredRoleInterceptor.preHandle 的
        // requiredRoles.length == 0 分支会直接 return true（等于角色校验整体失效），
        // 与其静默放行不如告警并不注册，避免「配了等于没配」的假安全感。
        if (roles.length == 0) {
            log.warn("[端级角色] {} 未解析出任何角色（原始值: '{}'），不注册角色拦截器；"
                    + "如需启用请配置逗号分隔的角色码", "xinfei.auth.required-roles", requiredRoles);
            return new WebMvcConfigurer() {
            };
        }
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new RequiredRoleInterceptor(roles))
                        .addPathPatterns("/**")
                        .excludePathPatterns(RequiredRoleInterceptor.resolveExcludes(anonymousPaths));
            }
        };
    }
}
