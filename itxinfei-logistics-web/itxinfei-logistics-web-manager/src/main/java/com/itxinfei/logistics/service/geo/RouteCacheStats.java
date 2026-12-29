package com.itxinfei.logistics.service.geo;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 驾车路线缓存命中率统计（《88》§3.3.1 口径：(L1 ∪ L2) 命中 / 总请求）。
 *
 * <p>L1 命中由 Caffeine recordStats 提供（见 {@code RouteService#hitRate()}）；
 * 本类记录 L2 命中、L3 百度出网与降级次数，供配额监控与日志观测。</p>
 */
@Component
public class RouteCacheStats {

    private final AtomicLong l2Hit = new AtomicLong();
    private final AtomicLong l3Call = new AtomicLong();
    private final AtomicLong fallback = new AtomicLong();

    public void recordL2Hit() {
        l2Hit.incrementAndGet();
    }

    public void recordL3Call() {
        l3Call.incrementAndGet();
    }

    public void recordFallback() {
        fallback.incrementAndGet();
    }

    public long getL2Hit() {
        return l2Hit.get();
    }

    public long getL3Call() {
        return l3Call.get();
    }

    public long getFallback() {
        return fallback.get();
    }

    public void reset() {
        l2Hit.set(0);
        l3Call.set(0);
        fallback.set(0);
    }
}
