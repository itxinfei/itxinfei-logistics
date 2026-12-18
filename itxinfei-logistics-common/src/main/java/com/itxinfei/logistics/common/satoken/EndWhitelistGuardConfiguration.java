package com.itxinfei.logistics.common.satoken;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 端级白名单 fail-fast 装配（C4 Step 1）。
 *
 * <p>仅当服务用 {@code xinfei.auth.end-kind} 显式声明自己是四个 BFF 之一时才生效，
 * 启动即校验 {@code xinfei.auth.required-roles} 非空，避免
 * {@link RequiredRoleInterceptor} 因缺配置而静默不注册（详见 {@link EndWhitelistGuard}）。</p>
 */
@AutoConfiguration
@ConditionalOnProperty(name = EndWhitelistGuard.END_KIND_KEY)
public class EndWhitelistGuardConfiguration {

    @Bean
    public InitializingBean endWhitelistGuard(Environment environment) {
        return () -> EndWhitelistGuard.validate(environment);
    }
}
