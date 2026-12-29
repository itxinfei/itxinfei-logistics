package com.itxinfei.logistics.service.geo;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.itxinfei.logistics.common.geo.DrivingRoute;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 驾车路线 L1 本地缓存编排（《88》§3.3.1 订正：独立 bean，只标 {@code @Cacheable}）。
 *
 * <p>本类只做 L1 缓存与编排，L2/L3 在独立 bean {@link RouteClient} 中，
 * 批量调用方须经 Spring 代理调入本类的 {@link #route}，禁止同类自调用导致 AOP 失效。</p>
 */
@Service("routeService")
public class RouteService {

    private final RouteClient routeClient;
    private final RouteCacheStats stats;
    private final CacheManager caffeineCacheManager;

    /**
     * 按 bean 名精确注入路线专用 Caffeine 缓存：单体里 auth 也有一个 CacheManager（区划/机构缓存），
     * 不指定名会因多实例歧义启动失败（monolith.md 双形态同步：同名 Bean 不能启动歧义）。
     */
    public RouteService(RouteClient routeClient,
                        RouteCacheStats stats,
                        @Qualifier("caffeineCacheManager") CacheManager caffeineCacheManager) {
        this.routeClient = routeClient;
        this.stats = stats;
        this.caffeineCacheManager = caffeineCacheManager;
    }

    @Cacheable(cacheNames = "route", key = "#key", cacheManager = "caffeineCacheManager")
    public DrivingRoute route(String key, String origin, String destination, String waypoints) {
        return routeClient.fetch(key, origin, destination, waypoints);
    }

    /** (L1 ∪ L2) 命中 / 总请求；Caffeine stats 提供 L1 命中，无请求时返回 0 */
    public double hitRate() {
        org.springframework.cache.Cache springCache = caffeineCacheManager.getCache("route");
        CacheStats caffeineStats = springCache != null
                && springCache.getNativeCache() instanceof com.github.benmanes.caffeine.cache.Cache<?, ?> nativeCache
                ? nativeCache.stats() : null;
        long l1Hit = caffeineStats == null ? 0L : caffeineStats.hitCount();
        long l1Miss = caffeineStats == null ? 0L : caffeineStats.missCount();
        long total = l1Hit + l1Miss;
        if (total == 0) {
            return 0.0;
        }
        long l2Hit = Math.min(stats.getL2Hit(), l1Miss);
        return (double) (l1Hit + l2Hit) / total;
    }
}
