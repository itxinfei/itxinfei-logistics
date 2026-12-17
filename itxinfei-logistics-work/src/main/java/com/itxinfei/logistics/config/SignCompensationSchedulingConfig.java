package com.itxinfei.logistics.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 签收补偿重试调度开关（C2）
 *
 * <p>只有 {@code sign.compensation.enabled=true} 时才装配调度器；
 * 关闭态不注册任何定时任务，避免对存量部署产生额外线程与 SQL 扫描。</p>
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sign.compensation.enabled", havingValue = "true")
public class SignCompensationSchedulingConfig {
}
