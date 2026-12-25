package com.itxinfei.logistics.service;

import com.itxinfei.logistics.common.utils.IdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * SSE 短 Token 与连接配额（《100-百度API与SSE安全规格》§SPEC-3.3 / §SPEC-6 A-03~A-05，M2《89》前置依赖）。
 *
 * <p>为什么需要短 Token：EventSource（浏览器原生 SSE 客户端）无法自定义请求头，
 * 拿不到网关注入的登录 token，故 GPS 推送端点必须走「先换一次性短 token、再凭 query 建流」的两段式。
 * 长 JWT（7200s）一旦泄漏可长期冒用，故 SSE token 有效期收敛到 5 分钟且只存 Redis，不落库、不进前端仓库。</p>
 *
 * <p>Redis 契约（与 Sa-Token 的 token: 前缀不冲突）：
 * <ul>
 *   <li>{@code sse:active:{userId}} = 32 位随机串，TTL 300s。重签即覆盖，旧 token 立刻失效（等效单设备）。</li>
 *   <li>{@code sse:conn:{userId}} = 该用户当前活跃连接的 connectionId 集合，TTL 300s，用于「每用户连接数 ≤ 3」。</li>
 * </ul>
 * 校验 = {@code GET sse:active:{userId}} 与 token 中的随机段比对（O(1)），伪造/过期/被他处重签均不通过。</p>
 */
@Service
@RequiredArgsConstructor
public class SseTokenService {

    /** 已签发 token 的 Redis key 前缀 */
    private static final String KEY_ACTIVE = "sse:active:";
    /** 活跃连接集合的 Redis key 前缀 */
    private static final String KEY_CONN = "sse:conn:";
    /** token 分隔符：明文 token = {userId}:{random}，便于 O(1) 反查 Redis，无需额外索引 */
    private static final String SEPARATOR = ":";

    /** SSE token 有效期（秒），口径见《100》§SPEC-3.2 */
    public static final long TOKEN_TTL_SECONDS = 300L;
    /** 每用户最大并发 SSE 连接数，口径见《100》§SPEC-3.3（超限返回 429） */
    public static final int MAX_CONNECTIONS_PER_USER = 3;

    /**
     * 原子占位脚本：先 SCARD 判额度，未满才 SADD 并续期。
     *
     * <p>原实现是「SCARD 读一次 + SADD」两步，同一用户多端同时建流时会双双读到 size=2 &lt; 3，
     * 都写进第 4 个连接，配额形同虚设；合并为单个 Lua 在 Redis 内原子完成。
     * KEYS[1]=连接集合 key；ARGV[1]=上限；ARGV[2]=connectionId；ARGV[3]=TTL 秒；返回 1=占用成功 0=已满。</p>
     */
    private static final RedisScript<Long> ACQUIRE_CONNECTION_SCRIPT = new DefaultRedisScript<>(
            "local size = redis.call('SCARD', KEYS[1]); "
          + "if size >= tonumber(ARGV[1]) then return 0 end; "
          + "redis.call('SADD', KEYS[1], ARGV[2]); "
          + "redis.call('EXPIRE', KEYS[1], ARGV[3]); "
          + "return 1;", Long.class);

    private final StringRedisTemplate redis;

    /**
     * 签发 SSE 短 token（同一用户重复签发会覆盖旧值，旧 token 立即失效）。
     *
     * @param userId 登录用户 id（Sa-Token loginId）
     * @return 明文 token 与有效期
     */
    public IssuedToken issue(Long userId) {
        String random = UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set(KEY_ACTIVE + userId, random, Duration.ofSeconds(TOKEN_TTL_SECONDS));
        return new IssuedToken(encode(userId, random), TOKEN_TTL_SECONDS);
    }

    /**
     * 校验 token 并返回所属用户 id；token 为空/格式错/已过期/已被重签覆盖一律返回 {@code null}。
     *
     * @param token 明文 token（{@code {userId}:{random}}）
     * @return 合法时返回 userId，否则 null
     */
    public Long validate(String token) {
        Long userId = parseUserId(token);
        if (userId == null) {
            return null;
        }
        String random = token.substring(token.indexOf(SEPARATOR) + 1);
        String stored = redis.opsForValue().get(KEY_ACTIVE + userId);
        return stored != null && stored.equals(random) ? userId : null;
    }

    /**
     * 申请一个 SSE 连接名额。超过 {@link #MAX_CONNECTIONS_PER_USER} 返回 false（调用方应回 429）。
     * 计数存 Redis Set 而非本地 Map：多实例部署下同一用户的连接分散在不同 Pod，本地计数会失效；
     * 判额度与占位由 Lua 原子完成，杜绝并发建流击穿配额。
     *
     * @return true=占用成功；false=已满
     */
    public boolean tryAcquireConnection(Long userId, String connectionId) {
        Long acquired = redis.execute(ACQUIRE_CONNECTION_SCRIPT,
                List.of(KEY_CONN + userId),
                String.valueOf(MAX_CONNECTIONS_PER_USER),
                connectionId,
                String.valueOf(TOKEN_TTL_SECONDS));
        return acquired != null && acquired > 0;
    }

    /**
     * 释放连接名额（连接完成/超时/异常时调用，缺失调用由 TTL 兜底）。
     */
    public void releaseConnection(Long userId, String connectionId) {
        redis.opsForSet().remove(KEY_CONN + userId, connectionId);
    }

    /** 生成 connectionId（每次建流唯一，用于计数集合去重） */
    public String newConnectionId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 明文 token = {@code {userId}:{random}}。
     *
     * <p>不放签名而是依赖 Redis 值比对：伪造者需同时猜中 128bit 随机段且该值已在 Redis 中，
     * 与 HMAC 方案相比省一套密钥管理，安全性等价（《100》§SPEC-3.3 的判定口径即「Redis 值匹配」）。</p>
     */
    public static String encode(Long userId, String random) {
        return userId + SEPARATOR + random;
    }

    /**
     * 从明文 token 解析 userId；格式非法返回 {@code null}。
     */
    public static Long parseUserId(String token) {
        if (token == null) {
            return null;
        }
        int idx = token.indexOf(SEPARATOR);
        if (idx <= 0 || idx == token.length() - 1) {
            return null;
        }
        // 统一走 IdUtils：非数字返回 null，再由正数校验兜底
        Long userId = IdUtils.parseOrNull(token.substring(0, idx));
        return userId != null && userId > 0 ? userId : null;
    }

    /**
     * 签发结果。
     *
     * @param token    明文 token（前端拼到 EventSource url 的 query 上）
     * @param expireIn 有效秒数（300）
     */
    public record IssuedToken(String token, long expireIn) {
    }
}
