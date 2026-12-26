package com.itxinfei.logistics.config;

import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.feign.OrgFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * FEAT-022 组织行级隔离（work 域）：把「可见机构集合」解析成线程级数据范围。
 *
 * <p>解析唯一入口是 auth {@code /internal/org/scope-org-ids}（主机构 + 全部下级），不在本服务用
 * 请求头 orgid 自行推导；调用失败返回 null＝不可判定，由 MP 拦截器按不加条件放行并告警（fail-open）。</p>
 */
@Slf4j
@Configuration
public class OrgScopeResolverConfig {

    /**
     * {@code ObjectProvider}：本 Bean 会被 MP 自动配置在构造期急切创建的 MybatisPlusInterceptor 拉取，
     * 改为首次调用才取用 OrgFeign，移除创建期依赖（比 {@code @Lazy} 代理更显式）。
     *
     * <p>2026-12-26 复核订正：原注释所述「OrgFeign → WebMvcAutoConfiguration → SameTokenConfigure」
     * 一环不成立（openfeign 客户端创建与 Spring MVC 无关），该闭环为静态图误报；保留延迟取用是
     * 廉价保险——若将来 resolver 引入持久层依赖，可避免真的 BeanCurrentlyInCreationException。</p>
     */
    @Bean
    public OrgScopeResolver orgScopeResolver(ObjectProvider<OrgFeign> orgFeign) {
        return userId -> {
            try {
                return orgFeign.getObject().scopeOrgIds(userId);
            } catch (Exception e) {
                log.warn("查询可见机构失败，本次请求不做机构过滤（fail-open）: userId={}, err={}", userId, e.getMessage());
                return null;
            }
        };
    }
}
