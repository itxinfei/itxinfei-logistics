package com.itxinfei.logistics.auth.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.same.SaSameUtil;
import com.itxinfei.logistics.auth.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Same-Token 校验的 Redis 故障降级守卫（《110》§3.3 场景 4）。
 *
 * <p>背景：本服务 {@code /internal/**} 端点只受 Same-Token 一道保护（登录校验对该前缀放行），
 * 而 Same-Token 常量存在 Redis 里。2026-12-31 实测：Redis 不可用时
 * {@code SaSameUtil.checkCurrentRequestToken()} 直接抛 {@code RedisConnectionException}，
 * 请求干等 2.5 秒连接超时后由兜底处理器转成 HTTP 500「系统繁忙」——既是业务中断，也没有可识别的语义。</p>
 *
 * <p>做法：<b>成功路径顺手记快照</b>（每次通过校验就把当前 Same-Token 值存进内存，天然保持最新，
 * 不需要定时任务或额外线程）；校验因<b>Redis 类异常</b>失败时，拿请求头与快照比对，
 * 一致则放行并打 WARN（内部调用链在缓存故障时继续可用），不一致或没有快照则返回 503 明确语义。</p>
 *
 * <p><b>安全边界</b>：只有异常链里出现 {@code org.springframework.data.redis.*} 或
 * {@code io.lettuce.core.*} 才走兜底；真正的 Same-Token 不匹配（{@code SameTokenInvalidException}）
 * 照旧按 401 拒掉，不会被这个兜底变成放行口子。</p>
 *
 * <p>同一套降级口径在单体版同样生效（单体也走 auth 的 jar 与拦截器配置）。</p>
 *
 * @author itxinfei
 * @since 2026-12-31
 */
@Slf4j
@Component
public class SameTokenFallbackGuard {

    /** 与 R.fail 的 code 口径一致：缓存不可用用 503，别混成 500「系统繁忙」或 401「非法来源」 */
    private static final int SERVICE_UNAVAILABLE = 503;

    /** Redis 最近一次成功读到的 Same-Token 值；空表示还没拿到过（冷启动就挂时无法兜底） */
    private volatile String snapshot;

    /** 熔断窗口截止时间（epoch ms）：窗口内不再尝试 Redis，直接用快照，避免每个请求都干等连接超时 */
    private volatile long fastFailUntil;

    /** 熔断窗口长度：Redis 报错后先歇这么久，期间全部走本地快照 */
    private static final long FAST_FAIL_WINDOW_MS = 10_000L;

    /**
     * 网关来源校验（替代直接调用 {@code SaSameUtil.checkCurrentRequestToken()}）。
     *
     * @throws BizException 缓存不可用且无法用本地快照放行时抛 503
     */
    public void check() {
        if (System.currentTimeMillis() < fastFailUntil) {
            // 熔断窗口内：已知 Redis 不可用，不再等一次连接超时
            if (matchSnapshot()) {
                log.debug("[降级] 熔断窗口内，Same-Token 按本地快照放行 uri={}", requestPath());
                return;
            }
            throw new BizException(SERVICE_UNAVAILABLE, "鉴权缓存不可用，请稍后重试");
        }
        try {
            SaSameUtil.checkCurrentRequestToken();
            cacheSnapshot();
            fastFailUntil = 0L;
        } catch (Exception e) {
            if (!isCacheUnavailable(e)) {
                // Same-Token 真不匹配等业务异常：原样上抛，由 SameTokenInvalidException handler 转 401
                throw e;
            }
            // 已知是缓存故障：短路后续 10 秒，别让每个请求都赔一次连接超时
            fastFailUntil = System.currentTimeMillis() + FAST_FAIL_WINDOW_MS;
            if (matchSnapshot()) {
                log.warn("[降级] Redis 不可用，Same-Token 按本地快照放行 uri={} err={}（{} 秒内短路）",
                        requestPath(), rootMessage(e), FAST_FAIL_WINDOW_MS / 1000);
                return;
            }
            log.error("[降级] Redis 不可用且无可放行的本地快照 uri={} hasSnapshot={} err={}",
                    requestPath(), snapshot != null, rootMessage(e));
            throw new BizException(SERVICE_UNAVAILABLE, "鉴权缓存不可用，请稍后重试");
        }
    }

    /** 请求头里的 Same-Token 是否与本地快照一致 */
    private boolean matchSnapshot() {
        String cached = snapshot;
        String given = headerValue();
        return cached != null && given != null && cached.equals(given);
    }

    /** 成功路径顺手刷新快照；读不到（dao 异常或值空）就保持旧值，不影响本次请求 */
    private void cacheSnapshot() {
        try {
            String current = SaSameUtil.getTokenNh();
            if (current != null && !current.isBlank()) {
                snapshot = current;
            }
        } catch (Exception ignore) {
            // 快照只用于故障兜底，拿不到就算了，不能影响正常请求
        }
    }

    /**
     * 异常链里是否有 Redis 客户端异常。
     *
     * <p>用类名前缀而不是 {@code instanceof}：{@code io.lettuce.core} 是运行期依赖，
     * 编译期未必可见（与网关 {@code GatewayOverloadExceptionHandler} 同一技法）。</p>
     */
    private static boolean isCacheUnavailable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String name = t.getClass().getName();
            if (name.startsWith("org.springframework.data.redis.") || name.startsWith("io.lettuce.core.")) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }

    private static String headerValue() {
        try {
            return SaHolder.getRequest().getHeader(SaSameUtil.SAME_TOKEN);
        } catch (Exception e) {
            return null;
        }
    }

    private static String requestPath() {
        try {
            return SaHolder.getRequest().getRequestPath();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
