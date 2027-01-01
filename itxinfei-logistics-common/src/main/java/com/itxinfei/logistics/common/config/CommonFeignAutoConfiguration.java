package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.feign.SameTokenRequestInterceptor;
import com.itxinfei.logistics.common.interceptors.RequestHeaderInterceptor;
import feign.RequestInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * 服务间 Feign 出站基础设施自动装配（上下文与凭证透传）。
 *
 * <p><b>为什么必须走自动配置：</b>两个拦截器原先都只标 {@code @Component}，只能被「启动类扫描根覆盖
 * {@code com.itxinfei.logistics.common}」的服务装配（oms/base/work/dispatch/netty/aggregation/file-server
 * 与四 BFF 的启动类在 {@code com.itxinfei.logistics} 根下）；而 {@code itxinfei-logistics-auth}、
 * gateway、optimizer 的启动类分别在 {@code com.itxinfei.logistics.auth} / {@code .gateway} /
 * {@code .optimizer}，扫不到 common，Bean 静默缺失。2026-12-24 Java 全量审查发现，此前无端到端环境未能暴露。</p>
 *
 * <ul>
 *   <li>{@link SameTokenRequestInterceptor}：注入 Same-Token + 透传 token/tenantId。
 *       缺失时 auth 的 {@code OmsOrderInternalFeign}（离线核销）、{@code DispatchSmsFeign}（短信下发）
 *       出站无凭证，被下游 {@code SameTokenAuthInterceptor} 一律拦成 401（{@code /internal/**}
 *       不在放行清单内），链路整体不可用 —— <b>P0</b>。</li>
 *   <li>{@link RequestHeaderInterceptor}：透传网关注入的 userid/tenantId/orgid。
 *       缺失时 auth 发起的内部调用在下游操作审计中 operatorId/operatorName 落空
 *       （OperLogInterceptor 直接读 {@code userid} 头），组织范围头也缺失 —— <b>P1</b>。</li>
 * </ul>
 *
 * <p>改为自动配置后，凡 classpath 存在 openfeign 的服务（含 auth）都注册，口径唯一；
 * {@code @ConditionalOnMissingBean} 保证服务自定义同类型 Bean 时不被覆盖。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-24
 */
@AutoConfiguration
@ConditionalOnClass(RequestInterceptor.class)
public class CommonFeignAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(SameTokenRequestInterceptor.class)
    public SameTokenRequestInterceptor sameTokenRequestInterceptor() {
        return new SameTokenRequestInterceptor();
    }

    @Bean
    @ConditionalOnMissingBean(RequestHeaderInterceptor.class)
    public RequestHeaderInterceptor requestHeaderInterceptor() {
        return new RequestHeaderInterceptor();
    }
}
