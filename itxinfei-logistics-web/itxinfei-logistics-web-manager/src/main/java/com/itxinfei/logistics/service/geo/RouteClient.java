package com.itxinfei.logistics.service.geo;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

/**
 * 驾车路线 L2 Redis + L3 百度外呼 + 限流熔断降级（《88》§3.3.1，独立 bean）。
 *
 * <p>由 {@link RouteService} 经 AOP 代理调入，本类不持有 L1 本地缓存，职责不重叠。
 * 百度调用计数写 Redis {@code baidu:api:calls:yyyyMMdd}，配额监控 Job 按日汇总告警；
 * 配额闸 {@code baidu:api:quota-open} 命中时直接走直线降级，双形态（微服务/单体）共享同一 Redis 状态。</p>
 */
@Slf4j
@Component("routeClient")
public class RouteClient {

    /** L2 成功结果 TTL（24h，《88》§3.3.1） */
    private static final Duration L2_TTL = Duration.ofHours(24);
    /** 降级结果防穿透 TTL（1min，《88》§3.3.1） */
    private static final Duration FALLBACK_TTL = Duration.ofMinutes(1);
    /** 配额告警时由监控 Job 写入的熔断闸 */
    public static final String QUOTA_OPEN_KEY = "baidu:api:quota-open";
    /** 本地固定窗口 QPS 上限（与 {@code resilience4j.ratelimiter.instances.baiduApi} 同口径，5 次/秒） */
    private static final int QPS_LIMIT = 5;
    /** 限流窗口长度（1 秒） */
    private static final long QPS_WINDOW_NANOS = 1_000_000_000L;

    private final Object qpsLock = new Object();
    private long qpsWindowStartNanos = System.nanoTime();
    private int qpsWindowCount = 0;

    private final StringRedisTemplate redis;
    private final RouteCacheStats stats;
    private final GeoClient baiduGeoClient;

    /** 计费/路线源显式注入百度实现（D-66 ②：批4 切换展示厂商不得静默改变路线源） */
    public RouteClient(StringRedisTemplate redis, RouteCacheStats stats,
                       @Qualifier("baiduGeoClient") GeoClient baiduGeoClient) {
        this.redis = redis;
        this.stats = stats;
        this.baiduGeoClient = baiduGeoClient;
    }

    /**
     * 查 L2 → 调 L3 百度（限流 5 QPS + 失败 5 次熔断 30s）→ 回写 L2；
     * 任一异常/限流/熔断统一走 {@link #straightLineFallback} 直线近似。
     */
    @RateLimiter(name = "baiduApi", fallbackMethod = "straightLineFallback")
    @CircuitBreaker(name = "baiduApi", fallbackMethod = "straightLineFallback")
    public DrivingRoute fetch(String key, String origin, String destination, String waypoints) {
        // Redis 故障不视为百度失败，避免误触发熔断计数
        DrivingRoute cachedFallback = readFallback(key);
        if (cachedFallback != null) {
            stats.recordFallback();
            return cachedFallback;
        }
        DrivingRoute cached = readL2(key);
        if (cached != null) {
            stats.recordL2Hit();
            return cached;
        }
        if (isQuotaOpen()) {
            throw new IllegalStateException("百度 API 日配额告警熔断已打开");
        }
        // 本地 QPS 闸：Resilience4j 注解切面在单体运行态实测未生效（《88》M1.5 / 《136》N-1），
        // 这里用同口径的 5 次/秒固定窗口兜底，超限直接走直线降级，保证百度配额不被瞬时打爆。
        if (!tryAcquireQps()) {
            log.warn("[百度限流] 超出 {} 次/秒，走直线降级 key={}", QPS_LIMIT, key);
            return straightLineFallback(key, origin, destination, waypoints,
                    new IllegalStateException("百度 QPS 超过 " + QPS_LIMIT + " 次/秒（本地固定窗口限流）"));
        }
        // 百度异常/空结果必须向上抛，让 Resilience4j 统计失败并在达到阈值时熔断；降级统一由 fallbackMethod 处理
        DrivingRoute route = baiduGeoClient.drivingRoute(origin, destination, waypoints);
        if (route == null) {
            throw new IllegalStateException("百度驾车路线返回空");
        }
        route.setIsFallback(false);
        route.syncPolylinePoints();
        stats.recordL3Call();
        incrementDailyCallCount();
        writeL2(key, route);
        return route;
    }

    private DrivingRoute readFallback(String key) {
        try {
            String json = redis.opsForValue().get(key + ":fallback");
            if (json == null) {
                return null;
            }
            DrivingRoute route = JSON.parseObject(json, DrivingRoute.class);
            if (route != null) {
                route.syncPolylinePoints();
                route.setIsFallback(true);
            }
            return route;
        } catch (Exception e) {
            log.warn("[路线L2] 读降级缓存失败: {}", e.getMessage());
            return null;
        }
    }

    private DrivingRoute readL2(String key) {
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return null;
            }
            DrivingRoute route = JSON.parseObject(json, DrivingRoute.class);
            if (route != null) {
                route.syncPolylinePoints();
                route.setIsFallback(false);
            }
            return route;
        } catch (Exception e) {
            log.warn("[路线L2] 读缓存失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 本地固定窗口限流：每秒最多放行 {@link #QPS_LIMIT} 次真实百度调用。
     * 只在 L1/L2 未命中、真正要出网时调用，缓存命中不消耗额度。
     */
    private boolean tryAcquireQps() {
        synchronized (qpsLock) {
            long now = System.nanoTime();
            if (now - qpsWindowStartNanos >= QPS_WINDOW_NANOS) {
                qpsWindowStartNanos = now;
                qpsWindowCount = 0;
            }
            if (qpsWindowCount >= QPS_LIMIT) {
                return false;
            }
            qpsWindowCount++;
            return true;
        }
    }

    private boolean isQuotaOpen() {
        try {
            return Boolean.TRUE.equals(redis.hasKey(QUOTA_OPEN_KEY));
        } catch (Exception e) {
            log.warn("[百度配额] 读配额闸失败: {}", e.getMessage());
            return false;
        }
    }

    private void writeL2(String key, DrivingRoute route) {
        try {
            redis.opsForValue().set(key, JSON.toJSONString(route), L2_TTL);
        } catch (Exception e) {
            log.warn("[路线L2] 写缓存失败: {}", e.getMessage());
        }
    }

    /** 限流/熔断/百度不可达统一降级：Haversine 直线 + 1min 防穿透缓存 */
    public DrivingRoute straightLineFallback(String key, String origin, String destination,
                                             String waypoints, Throwable ex) {
        log.warn("[路线降级] 改用直线近似 key={} reason={}", key, ex == null ? "unknown" : ex.getMessage());
        DrivingRoute fallback = RouteCacheKey.straightLineFallback(origin, destination);
        stats.recordFallback();
        try {
            redis.opsForValue().set(key + ":fallback", JSON.toJSONString(fallback), FALLBACK_TTL);
        } catch (Exception redisEx) {
            // Redis 不可用时降级仍需返回，不把缓存故障放大成路线失败
            log.warn("[路线降级] 写防穿透缓存失败: {}", redisEx.getMessage());
        }
        return fallback;
    }

    /** 当日百度出网调用计数（配额监控 Job 分母由配置给出，不硬编码） */
    public void incrementDailyCallCount() {
        String key = "baidu:api:calls:" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofHours(48));
            }
        } catch (Exception e) {
            log.warn("[百度配额] 调用计数写入失败: {}", e.getMessage());
        }
    }

    /** 读当日百度出网调用量，供配额监控 Job 与验收查询 */
    public long dailyCallCount() {
        String key = "baidu:api:calls:" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? 0L : Long.parseLong(value);
        } catch (Exception e) {
            log.warn("[百度配额] 调用计数读取失败: {}", e.getMessage());
            return 0L;
        }
    }
}
