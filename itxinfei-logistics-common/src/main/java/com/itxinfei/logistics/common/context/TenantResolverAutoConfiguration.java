package com.itxinfei.logistics.common.context;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 租户解析自动装配（C4 Step 3）：启动时把 {@code xinfei.tenant.strict} 读进 {@link TenantResolver}。
 *
 * <p>严格开关默认 false：先让各模块无感切换，dev/test 灰度验证后再打开。</p>
 */
@AutoConfiguration
public class TenantResolverAutoConfiguration {

    public static final String STRICT_KEY = "xinfei.tenant.strict";

    @Bean
    public InitializingBean tenantResolverInitializer(Environment environment) {
        return () -> TenantResolver.init(
                environment.getProperty(STRICT_KEY, Boolean.class, Boolean.FALSE));
    }
}
