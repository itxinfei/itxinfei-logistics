package com.itxinfei.logistics.config;

import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.feign.OrgFeign;
import lombok.extern.slf4j.Slf4j;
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

    @Bean
    public OrgScopeResolver orgScopeResolver(OrgFeign orgFeign) {
        return userId -> {
            try {
                return orgFeign.scopeOrgIds(userId);
            } catch (Exception e) {
                log.warn("查询可见机构失败，本次请求不做机构过滤（fail-open）: userId={}, err={}", userId, e.getMessage());
                return null;
            }
        };
    }
}
