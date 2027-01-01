package com.itxinfei.logistics.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * 业务统一时钟（2026-12-26 拍板 Q-X39）。
 *
 * <p>证件到期扫描、配载资格校验等「按日判定」的链路共用同一个 {@link Clock}，
 * 默认固定东八区，避免各处直接 {@code LocalDate.now()} 跟着宿主机时区走，
 * 跨零点或容器时区不一致时出现漏扫/重扫、临界日口径漂移。</p>
 *
 * <p>时区可用 {@code itxinfei-logistics.clock.zone} 覆盖；测试可注入固定 Clock 断言边界。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Configuration(proxyBeanMethods = false)
public class BusinessClockAutoConfiguration {

    /** 业务时钟 Bean 名，使用方按此名注入 */
    public static final String BEAN_NAME = "bizClock";

    @Bean(BEAN_NAME)
    public Clock bizClock(@Value("${itxinfei-logistics.clock.zone:Asia/Shanghai}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
