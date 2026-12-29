package com.itxinfei.logistics.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 驾车路线 L1 本地缓存配置（《88》§3.3.1：1000 条、1min TTL、recordStats）。
 *
 * <p>{@link GeoCacheConfig} 只负责 L1；L2 Redis 与 L3 百度外呼在独立 bean
 * {@code RouteClient} 中，避免 {@code @Cacheable} 与手写 Redis 混写在同一 bean 内
 * 或同类自调用导致 AOP 代理失效。</p>
 */
@Configuration
@EnableCaching
public class GeoCacheConfig {

    public static final String ROUTE_CACHE = "route";

    @Bean("caffeineCacheManager")
    public CacheManager caffeineCacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(ROUTE_CACHE);
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(Duration.ofMinutes(1))
                .recordStats());
        return manager;
    }
}
