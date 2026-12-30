package com.itxinfei.logistics.service;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import com.itxinfei.logistics.event.RouteRecalculatedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 实时 GPS 业务帧 SSE 广播（《89》§3.1 / §3.3.1；《134》AC-2）。
 *
 * <p>500ms 窗口聚合同一辆车的多条上报（只保留最新一帧，避免高频 GPS 打满 SSE 带宽），
 * 按每个连接订阅的 truckIds 过滤后发送 {@code event: gps} 业务帧；15s keepalive 防代理断流；
 * 连接释放/异常时立即注销，防止内存泄漏。每帧约 1~2KB（单帧 10 辆车以内）。</p>
 */
@Slf4j
@Service
public class GpsSseBroadcaster {

    /**
     * SSE 广播专用调度线程池（4 线程）：默认单线程 {@code scheduling-1} 会被慢定时任务
     * （如 GPS 心跳扫描调用不可用的 base 服务、超时 30s）阻塞，导致 500ms 窗口聚合与
     * keepalive 饿死、前端收不到业务帧（2026-12-30 实推复现）。
     */
    @Bean("gpsSseTaskScheduler")
    public static TaskScheduler gpsSseTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("gps-sse-");
        scheduler.setDaemon(true);
        scheduler.initialize();
        return scheduler;
    }

    /** 聚合窗口默认毫秒（《89》§4.2），可由 xinfei.gps.sse.window-ms / Nacos 覆盖 */
    public static final long WINDOW_MS = 500L;
    /** keepalive 默认间隔（毫秒），可由 xinfei.gps.sse.keepalive-ms / Nacos 覆盖 */
    public static final long KEEPALIVE_MS = 15_000L;

    /** 路线重算生效帧事件名（M3《113》§SPEC-3.2.1 ROUTE_UPDATED） */
    public static final String ROUTE_EVENT_NAME = "route_updated";

    @Value("${xinfei.gps.sse.window-ms:500}")
    private long windowMs = WINDOW_MS;
    @Value("${xinfei.gps.sse.keepalive-ms:15000}")
    private long keepaliveMs = KEEPALIVE_MS;

    public long getWindowMs() {
        return windowMs;
    }

    public long getKeepaliveMs() {
        return keepaliveMs;
    }

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, GpsLocationUpdatedEvent> pending = new ConcurrentHashMap<>();
    /** 进程内最近一帧缓存，供 SSE 降级端点在 Feign 不可达时兜底 */
    private final ConcurrentHashMap<Long, GpsLocationUpdatedEvent> latest = new ConcurrentHashMap<>();

    private static final class Session {
        final String connectionId;
        final Long userId;
        final SseEmitter emitter;
        volatile Set<Long> truckIds;

        Session(String connectionId, Long userId, SseEmitter emitter, Set<Long> truckIds) {
            this.connectionId = connectionId;
            this.userId = userId;
            this.emitter = emitter;
            this.truckIds = truckIds;
        }
    }

    /** 注册 SSE 连接；truckIds 为空表示订阅全部车辆（管理端调度视图） */
    public void register(Long userId, String connectionId, SseEmitter emitter, Collection<Long> truckIds) {
        Set<Long> subscribed = truckIds == null ? Set.of() : new HashSet<>(truckIds);
        sessions.put(connectionId, new Session(connectionId, userId, emitter, subscribed));
        log.info("[GPS-SSE] 注册业务帧连接 userId={}, connectionId={}, trucks={}",
                userId, connectionId, subscribed.isEmpty() ? "ALL" : subscribed.size());
    }

    /** 更新连接订阅车辆集合（重连幂等，不重复注册 emitter） */
    public void subscribe(String connectionId, Collection<Long> truckIds) {
        Session session = sessions.get(connectionId);
        if (session != null) {
            session.truckIds = truckIds == null ? Set.of() : new HashSet<>(truckIds);
        }
    }

    /** 注销连接（onCompletion/onError/onTimeout 均调用） */
    public void unregister(String connectionId) {
        Session removed = sessions.remove(connectionId);
        if (removed != null) {
            log.info("[GPS-SSE] 注销连接 userId={}, connectionId={}", removed.userId, connectionId);
        }
    }

    public int activeSessionCount() {
        return sessions.size();
    }

    /** 单进程 ApplicationEvent（单体直达；微服务由 GpsRealtimeRabbitListener 转发到此） */
    @EventListener
    public void onLocationUpdated(GpsLocationUpdatedEvent event) {
        if (event != null && event.truckId() != null) {
            pending.put(event.truckId(), event);
            latest.put(event.truckId(), event);
        }
    }

    /** 内存最近一帧（SSE 降级端点兜底用） */
    public Collection<GpsLocationUpdatedEvent> latestOf(Collection<Long> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return List.copyOf(latest.values());
        }
        List<GpsLocationUpdatedEvent> result = new ArrayList<>(truckIds.size());
        for (Long truckId : truckIds) {
            GpsLocationUpdatedEvent event = latest.get(truckId);
            if (event != null) {
                result.add(event);
            }
        }
        return result;
    }

    /** 500ms 窗口聚合 flush：同车多条只发最新一帧 */
    @Scheduled(fixedDelayString = "${xinfei.gps.sse.window-ms:500}", scheduler = "gpsSseTaskScheduler")
    public void flush() {
        if (pending.isEmpty() || sessions.isEmpty()) {
            pending.clear();
            return;
        }
        List<GpsLocationUpdatedEvent> batch = new ArrayList<>(pending.values());
        pending.clear();
        for (Session session : sessions.values()) {
            List<GpsLocationUpdatedEvent> matched = new ArrayList<>(batch.size());
            for (GpsLocationUpdatedEvent event : batch) {
                if (session.truckIds.isEmpty() || session.truckIds.contains(event.truckId())) {
                    matched.add(event);
                }
            }
            if (matched.isEmpty()) {
                continue;
            }
            try {
                String payload = JSON.toJSONString(Map.of("items", matched));
                session.emitter.send(SseEmitter.event().name("gps").data(payload));
            } catch (Exception e) {
                log.warn("[GPS-SSE] 发送业务帧失败，注销连接 connectionId={}: {}", session.connectionId, e.getMessage());
                unregister(session.connectionId);
            }
        }
    }

    /**
     * 路线重算生效帧（M3《113》§SPEC-3.2.1 Step 5）：向全部连接推 {@code route_updated}。
     *
     * <p>与 gps 帧分开处理、不走进 500ms 聚合窗口：路线改道是低频强提示事件，需要即时送达；
     * 发送失败即注销连接（与 gps 帧同口径）。</p>
     */
    public void broadcastRouteUpdated(RouteRecalculatedEvent event) {
        if (event == null || sessions.isEmpty()) {
            return;
        }
        String payload = JSON.toJSONString(event);
        for (Session session : sessions.values()) {
            try {
                session.emitter.send(SseEmitter.event().name(ROUTE_EVENT_NAME).data(payload));
            } catch (Exception e) {
                log.warn("[GPS-SSE] 发送路线变更帧失败，注销连接 connectionId={}: {}",
                        session.connectionId, e.getMessage());
                unregister(session.connectionId);
            }
        }
    }

    /** 15s keepalive，防 nginx/代理空闲断流 */
    @Scheduled(fixedDelayString = "${xinfei.gps.sse.keepalive-ms:15000}", scheduler = "gpsSseTaskScheduler")
    public void keepalive() {
        for (Session session : sessions.values()) {
            try {
                session.emitter.send(SseEmitter.event().comment("keepalive"));
            } catch (Exception e) {
                unregister(session.connectionId);
            }
        }
    }
}
