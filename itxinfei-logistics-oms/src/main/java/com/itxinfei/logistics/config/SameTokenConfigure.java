package com.itxinfei.logistics.config;

import com.itxinfei.logistics.common.interceptor.OrgScopeCleanupInterceptor;
import com.itxinfei.logistics.common.interceptor.SameTokenAuthInterceptor;
import com.itxinfei.logistics.interceptor.OperLogInterceptor;
import com.itxinfei.logistics.mapper.SysOperationLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Same-Token 入站鉴权配置（T-SEC-04：堵住绕过网关/BFF 直连服务端口的漏洞）。
 *
 * <p>凭证由网关 ForwardSameTokenFilter 或调用方 Feign 出站拦截器（itxinfei-logistics-common
 * SameTokenRequestInterceptor）注入；Same-Token 走 Redis 共享变量模式，键前缀 =
 * sa-token.token-name（全端统一 token，教训见 itxinfei-logistics-dispatch application.yml 注释）。</p>
 *
 * <p>放行清单：/actuator/**（compose HTTP 探活无凭证——《12》§8 部署红线，恒放行）、
 * favicon/error/swagger 文档、/pay/callback/**（支付渠道回调无法携带 Same-Token，
 * 防伪造由渠道回调验签保障，见《08》支付回调契约）、/mock/**（dev 测试数据生成器
 * 手动直调入口，MockGuardCondition 三把锁守门、生产 Bean 不装配即 404，
 * 见 com.itxinfei.logistics.mock 包注释）；其余路径校验失败返回 401
 * （见 SameTokenAuthInterceptor）。</p>
 */
@Configuration
@RequiredArgsConstructor
public class SameTokenConfigure implements WebMvcConfigurer {

    private final SysOperationLogMapper sysOperationLogMapper;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SameTokenAuthInterceptor())
                .addPathPatterns("/**")
                .excludePathPatterns("/actuator/**", "/favicon.ico", "/error",
                        "/swagger-ui/**", "/v3/api-docs/**", "/webjars/**",
                        "/pay/callback/**", "/mock/**");
        // FEAT-022：请求结束清理组织数据范围 ThreadLocal，防止线程复用串号（必须在最后一次 DB 访问之后）
        registry.addInterceptor(new OrgScopeCleanupInterceptor()).addPathPatterns("/**");
        // 写请求审计（FEAT-023）：POST/PUT/DELETE 落 OPER 日志，失败不影响业务
        registry.addInterceptor(new OperLogInterceptor(sysOperationLogMapper))
                .addPathPatterns("/**")
                .excludePathPatterns("/actuator/**", "/**/internal/**", "/error");
    }
}
