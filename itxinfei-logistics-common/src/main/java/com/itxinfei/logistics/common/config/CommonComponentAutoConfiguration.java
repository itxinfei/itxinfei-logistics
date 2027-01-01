package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.security.WeakCredentialGuard;
import com.itxinfei.logistics.common.utils.PropertyGenius;
import com.itxinfei.logistics.common.utils.SpringApplicationContextUtils;
import com.itxinfei.logistics.common.utils.SpringContextUtils;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * common 无行为风险组件的显式装配（A-001，2026-12-25 拍板）。
 *
 * <p><b>为什么需要</b>：这 5 个组件原先只标 {@code @Component}，只能被「启动类扫描根恰好覆盖
 * {@code com.itxinfei.logistics.common}」的服务装配（oms/base/work/dispatch/netty/aggregation/
 * file-server/user 与四 BFF 的启动类在 {@code com.itxinfei.logistics} 根下）；
 * {@code itxinfei-logistics-auth}(.auth)、{@code gateway}(.gateway)、{@code optimizer}(.optimizer)
 * 的启动类在子包下，扫不到，Bean 静默缺失。挪一次启动类就会复现，属隐式约定隐患。</p>
 *
 * <p><b>为什么不走 scanBasePackages</b>：gateway 是 WebFlux 且未引入 {@code spring-boot-starter-web}，
 * 整包扫描会把 Servlet 语义的组件也带进响应式应用；而自动配置可按类型精确控制、天然跳过不需要的服务。
 * 与 {@link CommonFeignAutoConfiguration} 同一模式。</p>
 *
 * <p><b>范围边界（有意取舍）</b>：本自动配置只收口「纯能力型」组件。
 * {@code PermissionCheckFilter}/{@code UrlPermMapper} 不在其中——它们是 Servlet 过滤器，
 * 语义面向 BFF/monolith（配合 GatewayRoutingFilter 改写后的 {@code /__svc}、{@code /__bff} 路径），
 * 装进 auth/optimizer 这类微服务会让 {@code /api/**} 多一层权限兜底（未知路径降级 checkLogin），
 * 可能误拦匿名公开端点；这两者维持现状，仅按需在 BFF 侧装配。
 * 详见《128-Java审查问题台账与修复清单》A-001。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@AutoConfiguration
public class CommonComponentAutoConfiguration {

    /**
     * 百度地图地理服务（全仓百度 Web 服务外呼唯一出口）。
     * 服务自带 {@code GeoClient} 实现时优先用服务的，跳过默认实现。
     */
    @Bean(name = "baiduGeoClient")
    @ConditionalOnMissingBean(GeoClient.class)
    public BaiduGeoClient baiduGeoClient() {
        return new BaiduGeoClient();
    }

    /**
     * ApplicationContext 静态访问器（netty MQ 消费线程等拿 Spring Bean 用）。
     */
    @Bean
    @ConditionalOnMissingBean(SpringContextUtils.class)
    public SpringContextUtils springContextUtils() {
        return new SpringContextUtils();
    }

    /**
     * ApplicationContext 访问器（带 {@code @Primary} 语义的版本）。
     * 容器会自动完成其 {@code @Autowired} 字段注入并触发 {@code @PostConstruct}。
     */
    @Bean
    @ConditionalOnMissingBean(SpringApplicationContextUtils.class)
    public SpringApplicationContextUtils springApplicationContextUtils() {
        return new SpringApplicationContextUtils();
    }

    /**
     * 属性读取工具（环境属性源浏览）。
     */
    @Bean
    @ConditionalOnMissingBean(PropertyGenius.class)
    public PropertyGenius propertyGenius() {
        return new PropertyGenius();
    }

    /**
     * 弱默认凭据启动守卫：dev/test 仅告警，prod profile 或
     * {@code xf.security.weakCredentialCheck=strict} 时命中即拒绝启动。
     */
    @Bean
    @ConditionalOnMissingBean(WeakCredentialGuard.class)
    public WeakCredentialGuard weakCredentialGuard(Environment environment) {
        return new WeakCredentialGuard(environment);
    }
}
