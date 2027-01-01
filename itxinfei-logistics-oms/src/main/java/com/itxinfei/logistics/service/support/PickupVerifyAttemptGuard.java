package com.itxinfei.logistics.service.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 自取核销失败计数与锁定（《108》Q-V25 落地：双因子防爆破）。
 *
 * <p>背景：客户自取用「取件码 + 收件人手机号后 4 位」双因子，原实现只抛「取件码不正确」，
 * 无失败计数、无锁定，6 位码 + 4 位尾号的组合空间可以被反复枚举。本类提供计数窗口与锁定，
 * 口径集中在 oms 侧（{@code OrderServiceImpl#verifyPickupArrive}），客户端自取、快递员端、
 * 网点代取（PROXY）等所有入口共用同一份计数，避免从其它入口绕过。</p>
 *
 * <h3>计数维度（两项同时生效，任一维度达阈值即锁定）</h3>
 * <ul>
 *   <li><b>订单维度</b> {@code order:<id>}：挡住对同一件包裹的连续试错；</li>
 *   <li><b>会员维度</b> {@code member:<id>}：挡住同一账号跨订单扫单（换单不重置计数）。</li>
 * </ul>
 * <p>不按 IP 计数：IP 在多级代理/移动网络下不稳定，且真实客户常与邻里共用出口，误锁代价高于收益；
 * 需要时可在网关层补，不在业务服务内做。</p>
 *
 * <h3>策略参数（可配置，不改代码即可调整）</h3>
 * <ul>
 *   <li>{@code itxinfei-logistics.pickup-verify.max-fail-count}：锁定阈值，默认 5 次（&le;0 表示关闭本保护）；</li>
 *   <li>{@code itxinfei-logistics.pickup-verify.fail-window-minutes}：计数窗口，默认 30 分钟；</li>
 *   <li>{@code itxinfei-logistics.pickup-verify.lock-minutes}：锁定时长，默认 30 分钟，到期自动解锁。</li>
 * </ul>
 *
 * <h3>降级与审计</h3>
 * <p>Redis 不可用时<b>放行</b>并告警：锁定是增值保护，不能因缓存故障让真实客户取不了件；
 * 每次锁定与超限拒绝打 warn 日志（含订单ID/会员ID/计数），供审计与网点排查。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class PickupVerifyAttemptGuard {

    /** 计数 Redis key 前缀（口径唯一，禁止第二处拼写） */
    public static final String KEY_PREFIX = "tms:pickup:verify:fail:";

    /** 订单维度键名片段 */
    private static final String ORDER_DIM = "order:";

    /** 会员维度键名片段 */
    private static final String MEMBER_DIM = "member:";

    private final StringRedisTemplate redisTemplate;

    @Value("${itxinfei-logistics.pickup-verify.max-fail-count:5}")
    private int maxFailCount;

    @Value("${itxinfei-logistics.pickup-verify.fail-window-minutes:30}")
    private long failWindowMinutes;

    @Value("${itxinfei-logistics.pickup-verify.lock-minutes:30}")
    private long lockMinutes;

    public PickupVerifyAttemptGuard(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 校验前查询是否处于锁定状态（按当前配置）
     *
     * @param orderId  订单ID
     * @param memberId 会员ID（可空：非会员下单/后台代操作时为 null，仅订单维度生效）
     * @return 锁定状态与剩余可试次数
     */
    public PickupAttemptState check(Long orderId, Long memberId) {
        return check(KEY_PREFIX, orderId, memberId, maxFailCount, failWindowMinutes, lockMinutes);
    }

    /**
     * 记录一次校验失败，返回失败后的状态（是否已达阈值锁定、还剩几次）
     *
     * @param orderId  订单ID
     * @param memberId 会员ID（可空）
     * @return 本次失败后的计数与锁定状态
     */
    public PickupAttemptState recordFailure(Long orderId, Long memberId) {
        return recordFailure(KEY_PREFIX, orderId, memberId, maxFailCount, failWindowMinutes, lockMinutes);
    }

    /**
     * 核销成功后清空两个维度的计数（不残留历史失败，避免正常客户被上一轮的计数影响）
     *
     * @param orderId  订单ID
     * @param memberId 会员ID（可空）
     */
    public void clear(Long orderId, Long memberId) {
        for (String key : keys(KEY_PREFIX, orderId, memberId)) {
            try {
                redisTemplate.delete(key);
            } catch (Exception e) {
                log.warn("[自取核销] 失败计数清理失败，忽略: key={}", key, e);
            }
        }
    }

    /**
     * 显式参数的查询入口（供单测直接锁语义；参数 &le;0 回落到本类注入的配置值）。
     */
    public PickupAttemptState check(String keyPrefix, Long orderId, Long memberId,
                                    int limit, long windowMinutes, long lockTimeMinutes) {
        int effectiveLimit = limit > 0 ? limit : maxFailCount;
        if (effectiveLimit <= 0) {
            return PickupAttemptState.unlimited();
        }
        long effectiveLock = lockTimeMinutes > 0 ? lockTimeMinutes : lockMinutes;
        int worstCount = 0;
        long worstLockSeconds = 0;
        for (String key : keys(keyPrefix, orderId, memberId)) {
            try {
                int count = parseCount(redisTemplate.opsForValue().get(key));
                if (count > worstCount) {
                    worstCount = count;
                }
                if (count >= effectiveLimit) {
                    Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
                    // -1 无过期 / -2 已消失 / null 未知：都按「锁满一轮」兜底，宁可多问一句也不能提前放行
                    long seconds = (ttl == null || ttl <= 0) ? effectiveLock * 60 : ttl;
                    worstLockSeconds = Math.max(worstLockSeconds, seconds);
                }
            } catch (Exception e) {
                log.warn("[自取核销] 失败计数读取失败，本次按未锁定处理: key={}", key, e);
                return PickupAttemptState.degradedAllow();
            }
        }
        if (worstLockSeconds > 0) {
            long remainMinutes = Math.max(1L, (worstLockSeconds + 59) / 60);
            return new PickupAttemptState(true, worstCount, 0, remainMinutes, false);
        }
        return new PickupAttemptState(false, worstCount, Math.max(0, effectiveLimit - worstCount), 0, false);
    }

    /**
     * 显式参数的失败登记入口（供单测直接锁语义；参数 &le;0 回落到本类注入的配置值）。
     */
    public PickupAttemptState recordFailure(String keyPrefix, Long orderId, Long memberId,
                                            int limit, long windowMinutes, long lockTimeMinutes) {
        int effectiveLimit = limit > 0 ? limit : maxFailCount;
        if (effectiveLimit <= 0) {
            return PickupAttemptState.unlimited();
        }
        long effectiveWindow = windowMinutes > 0 ? windowMinutes : failWindowMinutes;
        long effectiveLock = lockTimeMinutes > 0 ? lockTimeMinutes : lockMinutes;
        int worstCount = 0;
        boolean locked = false;
        for (String key : keys(keyPrefix, orderId, memberId)) {
            try {
                Long count = redisTemplate.opsForValue().increment(key);
                if (count == null) {
                    continue;
                }
                int c = count.intValue();
                if (c > worstCount) {
                    worstCount = c;
                }
                if (c == 1) {
                    redisTemplate.expire(key, Duration.ofMinutes(effectiveWindow));
                }
                if (c >= effectiveLimit) {
                    locked = true;
                    // 首次达阈值：把窗口改造成锁定期；后续命中不续期，避免持续试错把锁定无限延长
                    if (c == effectiveLimit) {
                        redisTemplate.expire(key, Duration.ofMinutes(effectiveLock));
                        log.warn("[自取核销] 校验失败达阈值已锁定: orderId={}, memberId={}, count={}, lockMinutes={}",
                                orderId, memberId, c, effectiveLock);
                    }
                }
            } catch (Exception e) {
                log.warn("[自取核销] 失败计数写入失败，本次按未锁定处理: key={}", key, e);
                return PickupAttemptState.degradedAllow();
            }
        }
        if (locked) {
            return new PickupAttemptState(true, worstCount, 0, effectiveLock, false);
        }
        return new PickupAttemptState(false, worstCount, Math.max(0, effectiveLimit - worstCount), 0, false);
    }

    private static List<String> keys(String keyPrefix, Long orderId, Long memberId) {
        String prefix = (keyPrefix == null || keyPrefix.isBlank()) ? KEY_PREFIX : keyPrefix;
        List<String> keys = new ArrayList<>(2);
        if (orderId != null) {
            keys.add(prefix + ORDER_DIM + orderId);
        }
        if (memberId != null) {
            keys.add(prefix + MEMBER_DIM + memberId);
        }
        return keys;
    }

    private static int parseCount(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 失败计数状态
     *
     * @param locked             是否处于锁定中
     * @param failCount          当前计数（取两维度中的最大值）
     * @param remainingAttempts  剩余可试次数（已锁定时为 0）
     * @param remainMinutes      锁定剩余分钟（未锁定时为 0）
     * @param degraded           是否因 Redis 故障降级放行
     */
    public record PickupAttemptState(boolean locked, int failCount, int remainingAttempts,
                                     long remainMinutes, boolean degraded) {

        /** 本保护已关闭（阈值 &le;0）：不计数、不锁定 */
        public static PickupAttemptState unlimited() {
            return new PickupAttemptState(false, 0, Integer.MAX_VALUE, 0, false);
        }

        /** Redis 不可用：放行并留痕 */
        public static PickupAttemptState degradedAllow() {
            return new PickupAttemptState(false, 0, 0, 0, true);
        }
    }
}
