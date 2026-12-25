package com.itxinfei.logistics.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 凭据守卫（R-netty-018，2026-12-25 拍板「分层收口」）。
 *
 * <p>口径：dev/local profile 保留默认弱口令，本地与共享 dev 栈不受影响；
 * 一旦以 {@code prod} 或 {@code docker} profile 启动，凡连中间件的凭据仍是默认弱口令
 * 123456 就<b>拒绝启动</b>——生产不允许静默降级到弱凭据（原来会安静地连上默认口令的中间件）。</p>
 *
 * <p>只检查本服务实际使用的凭据键；未配置的键（值为 null）跳过，不误伤。</p>
 */
@Slf4j
@Component
public class CredentialGuard implements ApplicationRunner {

    /** 与 yml 兜底值一致的默认弱口令 */
    private static final String DEFAULT_WEAK_PASSWORD = "123456";

    /** 需要检查的中间件凭据键（与 application.yml 的 ${ENV:123456} 一一对应） */
    private static final String[] PASSWORD_KEYS = {
            "spring.rabbitmq.password",
            "spring.cloud.nacos.discovery.password",
            "spring.cloud.nacos.config.password",
            "spring.datasource.password",
            "spring.datasource.druid.password",
            "spring.data.redis.password"
    };

    private final Environment environment;

    public CredentialGuard(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String profiles = String.join(",", environment.getActiveProfiles());
        if (!profiles.contains("prod") && !profiles.contains("docker")) {
            return;
        }
        for (String key : PASSWORD_KEYS) {
            String value = environment.getProperty(key);
            if (value != null && DEFAULT_WEAK_PASSWORD.equals(value.trim())) {
                throw new IllegalStateException("[启动自检] profile=" + profiles + " 下 " + key
                        + " 仍为默认弱口令 " + DEFAULT_WEAK_PASSWORD + "，拒绝启动；"
                        + "请通过对应环境变量（RABBITMQ_PASSWORD / NACOS_PASSWORD / MYSQL_PASSWORD / REDIS_PASSWORD）注入强口令");
            }
        }
        log.info("[启动自检] 凭据检查通过: profiles={}", profiles);
    }
}
