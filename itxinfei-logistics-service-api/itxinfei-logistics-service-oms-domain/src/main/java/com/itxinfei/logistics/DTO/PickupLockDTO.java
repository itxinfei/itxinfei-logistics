package com.itxinfei.logistics.DTO;

import lombok.Data;

/**
 * 自取核销失败锁定状态（《108》Q-V25 人工解封入口）
 *
 * <p>口径唯一来源 {@code PickupVerifyAttemptGuard}：客户自取（取件码 + 手机尾号）连续校验失败
 * 达阈值后，按订单维度与会员维度在 Redis 计数并锁定，锁定期内不再比对取件码直接拒绝。
 * 本 DTO 供网点端/管理端查看锁定状态并执行人工解除，避免只能等 30 分钟自动到期。</p>
 *
 * <p>解锁范围＝该订单 + 该订单所属会员两个维度：只清订单维度的话，会员维度仍达阈值，
 * 同一会员换单也取不出件，现场等于没解开。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
public class PickupLockDTO {

    /**
     * 订单id（String 遗留口径）
     */
    private String orderId;

    /**
     * 订单号
     */
    private String orderNo;

    /**
     * 是否处于锁定中（处理后为 false 表示已解除）
     */
    private boolean locked;

    /**
     * 当前失败计数（订单维度与会员维度取最大值）
     */
    private int failCount;

    /**
     * 剩余可试次数（已锁定为 0）
     */
    private int remainingAttempts;

    /**
     * 锁定剩余分钟（未锁定为 0；按服务端 TTL 精确到分钟向上取整）
     */
    private long remainMinutes;

    /**
     * 本次操作前是否处于锁定中（仅解锁接口有意义，便于前端提示「本来就没锁」）
     */
    private boolean lockedBefore;

    /**
     * 锁定保护是否启用（{@code itxinfei-logistics.pickup-verify.max-fail-count <= 0} 时关闭，
     * 此时不计数也不锁定，前端不必再引导「解除锁定」）
     */
    private boolean protectionEnabled;

    /**
     * Redis 不可用导致本次按降级口径处理（放行、不计数）；此时状态不可信，需人工确认后到店核验
     */
    private boolean degraded;
}
