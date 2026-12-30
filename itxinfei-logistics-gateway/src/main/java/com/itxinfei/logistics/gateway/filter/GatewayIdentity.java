package com.itxinfei.logistics.gateway.filter;

import cn.dev33.satoken.stp.StpUtil;
import org.springframework.web.server.ServerWebExchange;

/**
 * 网关侧「token → 登录用户ID」的一次性解析入口（R-gateway-001）。
 *
 * <p>背景：{@code RateLimitFilter}、{@code ForwardSameTokenFilter}、{@code RequestLogFilter}
 * 各自独立调用 {@code StpUtil.getLoginIdByToken(token)}，同一请求最多查三次会话存储。
 * 过滤器执行顺序为 {@code RateLimit(-250) → ForwardSameToken(-100) → RequestLog(-50)}
 * （ip 黑名单 -255 更早），因此由**最先触达的过滤器**解析一次并把结果挂到
 * exchange 属性上，后续过滤器直接读缓存，全链路每请求只解析一次。</p>
 *
 * <p>语义与原先各自解析完全一致：无 token / 空 token / 解析异常一律返回 null（匿名），
 * 不抛异常、不影响转发；解析结果为 null 也会写入属性（区分「未解析」与「解析为空」）。</p>
 *
 * <p>exchange 属性底层是 ConcurrentHashMap，不允许 null 值：匿名结果用 {@link #ANONYMOUS} 哨兵写入，
 * 读取时再翻译回 null（2026-12-30 修复：原实现 put(key, null) 导致匿名请求——登录/验证码等
 * 白名单接口——在 RequestLogFilter 触发 NPE，网关返回 500）。</p>
 */
public final class GatewayIdentity {

    /** 解析结果在 exchange 属性中的键；值为 String 或 {@link #ANONYMOUS}（已解析但非登录态） */
    public static final String ATTR_LOGIN_ID = "xinfei.gateway.loginId";

    private static final Object UNRESOLVED = new Object();
    private static final Object ANONYMOUS = new Object();

    private GatewayIdentity() {
    }

    /** 当前请求的登录用户ID（字符串）；无 token / 解析失败返回 null。每请求至多真实解析一次。 */
    public static String resolveUserId(ServerWebExchange exchange) {
        Object cached = exchange.getAttributeOrDefault(ATTR_LOGIN_ID, UNRESOLVED);
        if (cached != UNRESOLVED) {
            return cached == ANONYMOUS ? null : String.valueOf(cached);
        }
        String userId = resolveFromToken(exchange.getRequest().getHeaders().getFirst("token"));
        // 写入属性：即使结果为匿名也标记「已解析」，后续过滤器不再重复查会话存储（不能用 null 值）
        exchange.getAttributes().put(ATTR_LOGIN_ID, userId == null ? ANONYMOUS : userId);
        return userId;
    }

    private static String resolveFromToken(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        try {
            Object loginId = StpUtil.getLoginIdByToken(token);
            return loginId == null ? null : String.valueOf(loginId);
        } catch (Exception e) {
            return null;
        }
    }
}
