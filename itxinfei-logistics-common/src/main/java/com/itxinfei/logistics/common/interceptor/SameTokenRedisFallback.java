package com.itxinfei.logistics.common.interceptor;

/**
 * Same-Token 在 Redis 不可用时的本地兜底（《110》§3.3 场景 4，2026-12-31）。
 *
 * <p>背景：Same-Token 常量存在 Redis 里，Redis 不可用时
 * {@code SaSameUtil.checkToken(...)} / {@code checkCurrentRequestToken()} 会抛
 * {@code io.lettuce.core.RedisConnectionException}，请求先干等约 2.5 秒连接超时，
 * 随后被各自的上层兜成 500（auth）或 401（各服务拦截器）—— 内部调用链整体中断。</p>
 *
 * <p>做法：<b>成功路径顺手记快照</b>（每次校验通过就把当前 Same-Token 值存进内存，
 * 天然保持最新，不需要定时任务或额外线程）；校验因 <b>Redis 类异常</b>失败时，
 * 拿来客凭证与快照比对，一致则放行并打 WARN；不一致或没有快照一律拒绝（fail-close 不变）。
 * 另加 10 秒熔断窗口：已知 Redis 挂了就不再让每个请求都赔一次连接超时。</p>
 *
 * <p><b>为什么放 common</b>：微服务 auth 的 {@code /internal/**} 走
 * {@code SaTokenConfigure}，单体版走 {@code MonolithSecurityConfig} 注册的
 * {@link SameTokenAuthInterceptor}。降级口径必须两处一致，否则双形态行为不同。</p>
 *
 * <p><b>安全边界</b>：只有异常链里出现 {@code org.springframework.data.redis.*} 或
 * {@code io.lettuce.core.*} 才走兜底；真正的 Same-Token 不匹配
 * （{@code SameTokenInvalidException}）照旧拒绝，不会被兜底变成放行口子。</p>
 *
 * <p>非 Spring 组件（静态工具，同 {@link SameTokenAuthInterceptor} 的显式使用模式）。
 * sa-token-core 在 common 中为 optional 依赖，本类只在调用方确有 sa-token 时才被加载。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public final class SameTokenRedisFallback {

    /** 熔断窗口长度：Redis 报错后先歇这么久，期间全部走本地快照，不再尝试远程读 */
    private static final long BREAKER_WINDOW_MS = 10_000L;

    /** Redis 类异常包前缀。用类名前缀而非 instanceof：lettuce 属运行期依赖，编译期未必可见 */
    private static final String[] REDIS_EXCEPTION_PACKAGES = {
            "org.springframework.data.redis.", "io.lettuce.core."
    };

    /** 最近一次成功校验到的 Same-Token 值；null 表示还没拿到过（冷启动即挂时无法兜底） */
    private static volatile String snapshot;

    /** 熔断窗口截止时间（epoch ms） */
    private static volatile long breakerUntil;

    private SameTokenRedisFallback() {
    }

    /** 成功路径调用：记下当前有效凭证 */
    public static void recordSnapshot(String token) {
        if (token != null && !token.isBlank()) {
            snapshot = token;
        }
    }

    /** 是否已有可用快照（用于日志与 503 判断，不用于放行判定本身） */
    public static boolean hasSnapshot() {
        return snapshot != null;
    }

    /** 取本地快照（可能为 null）。出站侧注入 Same-Token 头时用：Redis 挂了就复用最后一次有效值 */
    public static String snapshotOrNull() {
        return snapshot;
    }

    /** 来客凭证是否与本地快照一致 */
    public static boolean matchesSnapshot(String presented) {
        String local = snapshot;
        return local != null && local.equals(presented);
    }

    /** 异常链里是否含 Redis 客户端异常 */
    public static boolean redisUnavailable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String name = t.getClass().getName();
            for (String prefix : REDIS_EXCEPTION_PACKAGES) {
                if (name.startsWith(prefix)) {
                    return true;
                }
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /** 是否处于熔断窗口内（窗口内不必再访问 Redis） */
    public static boolean inBreakerWindow() {
        return System.currentTimeMillis() < breakerUntil;
    }

    /** 触发熔断：接下来 10 秒直接走快照判定 */
    public static void tripBreaker() {
        breakerUntil = System.currentTimeMillis() + BREAKER_WINDOW_MS;
    }

    /** 恢复正常：校验成功时清掉熔断 */
    public static void resetBreaker() {
        breakerUntil = 0L;
    }

    /** 仅测试用：清空快照与熔断状态，避免用例间互相污染 */
    public static void clearForTest() {
        snapshot = null;
        breakerUntil = 0L;
    }

    /** 熔断窗口长度（秒），给日志用 */
    public static long breakerWindowSeconds() {
        return BREAKER_WINDOW_MS / 1000;
    }
}
