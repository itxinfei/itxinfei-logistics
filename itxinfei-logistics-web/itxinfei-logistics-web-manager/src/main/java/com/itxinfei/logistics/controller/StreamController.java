package com.itxinfei.logistics.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.service.GpsSseBroadcaster;
import com.itxinfei.logistics.service.SseTokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 实时推送流入口（《100-百度API与SSE安全规格》§SPEC-4.2，M2《89》前置依赖）。
 *
 * <p>两段式鉴权：先 {@code GET /stream-manager/gps/token}（走网关正常登录态）换 5 分钟短 token，
 * 再 {@code GET /stream-manager/gps?token=xxx} 建 SSE 连接。后者在网关 SaTokenConfigure 白名单放行
 * （EventSource 带不了 header），鉴权下沉到本控制器的 query token + Redis 校验。</p>
 *
 * <p>路径口径遵循项目路由约定：前端 {@code /api/manager/stream-manager/**} → 网关 StripPrefix=2
 * → 本服务 {@code /stream-manager/**}。切勿写成 {@code /api/stream/**}（与网关 predicate 不匹配，会 404）。</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@Tag(name = "实时推送流")
@RequestMapping("stream-manager")
public class StreamController {

    /** SSE 连接超时默认毫秒，与 nginx proxy_read_timeout 目标值对齐（《100》§SPEC-6 A-07） */
    private static final long EMITTER_TIMEOUT_MS = 300_000L;

    /** 可由 xinfei.gps.sse.emitter-timeout-ms / Nacos 覆盖；直接 new 时保留默认值 */
    @Value("${xinfei.gps.sse.emitter-timeout-ms:300000}")
    private long emitterTimeoutMs = EMITTER_TIMEOUT_MS;

    /**
     * Resilience4j 限流实例名（《100》A-06：SSE 建流端点 5 次/秒）。
     * 配置见 application.yml {@code resilience4j.ratelimiter.instances.sseGps}。
     */
    private static final String RATE_LIMITER_NAME = "sseGps";

    private final SseTokenService sseTokenService;
    private final GpsSseBroadcaster gpsSseBroadcaster;

    /**
     * 出参 VO（POJO 而非 Map：{@link GlobalResponseAdvice} 包装壳时 Jackson 对 Map 的 Integer 强转有 500 前科）。
     */
    @Data
    public static class SseTokenVO {
        private String token;
        private long expireIn;
    }

    @Operation(summary = "签发 SSE 短 token（5 分钟有效，EventSource 无法携带 header 故走 query 传参）")
    @GetMapping("/gps/token")
    public SseTokenVO issueToken() {
        Long userId = StpUtil.getLoginIdAsLong();
        SseTokenService.IssuedToken issued = sseTokenService.issue(userId);
        SseTokenVO vo = new SseTokenVO();
        vo.setToken(issued.token());
        vo.setExpireIn(issued.expireIn());
        return vo;
    }

    @Operation(summary = "建立 GPS 实时推送 SSE 连接（凭 query token 鉴权；每用户并发连接数上限 3，超限 429）")
    @GetMapping(value = "/gps", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimiter(name = RATE_LIMITER_NAME, fallbackMethod = "streamRateLimitFallback")
    public SseEmitter stream(@RequestParam(value = "token", required = false) String token,
                             @RequestParam(value = "truckIds", required = false) String truckIds,
                             HttpServletResponse response) {
        Long userId = sseTokenService.validate(token);
        if (userId == null) {
            return reject(response, HttpStatus.UNAUTHORIZED, "无效或已过期的 SSE token");
        }
        String connectionId = sseTokenService.newConnectionId();
        if (!sseTokenService.tryAcquireConnection(userId, connectionId)) {
            return reject(response, HttpStatus.TOO_MANY_REQUESTS, "too many connections");
        }

        SseEmitter emitter = new SseEmitter(emitterTimeoutMs);
        emitter.onCompletion(() -> {
            gpsSseBroadcaster.unregister(connectionId);
            sseTokenService.releaseConnection(userId, connectionId);
        });
        emitter.onTimeout(() -> {
            emitter.complete();
            gpsSseBroadcaster.unregister(connectionId);
            sseTokenService.releaseConnection(userId, connectionId);
        });
        emitter.onError(e -> {
            gpsSseBroadcaster.unregister(connectionId);
            sseTokenService.releaseConnection(userId, connectionId);
        });
        try {
            // 首帧确认链路可用；业务轨迹帧由 GpsSseBroadcaster 以 event: gps 推送
            emitter.send(SseEmitter.event().name("connected").id(connectionId).data("ok"));
            gpsSseBroadcaster.register(userId, connectionId, emitter, parseTruckIds(truckIds));
        } catch (Exception e) {
            log.warn("[SSE] 首帧发送失败，关闭连接 userId={}: {}", userId, e.getMessage());
            emitter.complete();
            gpsSseBroadcaster.unregister(connectionId);
            sseTokenService.releaseConnection(userId, connectionId);
        }
        return emitter;
    }

    /** "1,2,3" → truckIds 集合；空白返回空集合（订阅全部车辆） */
    private static Collection<Long> parseTruckIds(String truckIds) {
        List<Long> ids = new ArrayList<>();
        if (truckIds == null || truckIds.isBlank()) {
            return ids;
        }
        for (String part : truckIds.split(",")) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignore) {
                // 非法片段跳过
            }
        }
        return ids;
    }

    /**
     * 限流 fallback（A-06）：5 QPS 打满时走这里，与连接数超限同返回 429。
     *
     * <p>方法签名必须与 {@link #stream} 一一对应并追加 {@code Throwable}，
     * 否则 Spring Cloud CircuitBreaker 找不到 fallback 会把 RateLimitExceededException 直接抛给客户端。</p>
     */
    public SseEmitter streamRateLimitFallback(String token, String truckIds, HttpServletResponse response, Throwable ex) {
        log.warn("[SSE] 触发限流（5 QPS 打满），拒绝建流: {}", ex.getMessage());
        return reject(response, HttpStatus.TOO_MANY_REQUESTS, "too many requests");
    }

    /**
     * 拒绝建流：写状态码 + 提示后返回 null（SSE 客户端只关心 HTTP 状态与 onerror）。
     */
    private SseEmitter reject(HttpServletResponse response, HttpStatus status, String message) {
        log.warn("[SSE] 建流被拒 {}: {}", status.value(), message);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        try {
            response.getWriter().write("{\"code\":" + status.value() + ",\"msg\":\"" + message + "\"}");
        } catch (Exception ignore) {
            // 响应已提交或无 writer，忽略——状态码已足够客户端判定
        }
        return null;
    }
}
