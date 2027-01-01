package com.itxinfei.logistics.mq;

import lombok.Data;

import java.io.Serializable;

/**
 * 领域事件发布命令（跨服务内部接口契约，D13）
 *
 * <p>事件发布不再由 BFF 直连 RabbitMQ，统一经 itxinfei-logistics-dispatch 的内部端点
 * {@code POST /internal/event/publish} 落 outbox 后再投递：
 * BFF 侧只负责把事件序列化进 {@link #payload}，投递可靠性（不丢、可补发、可查询）
 * 由 outbox 承担。</p>
 *
 * <p>字段口径：{@code payload} 必须与 {@code DomainEvent} 的 JSON 序列化契约一致，
 * 消费端按原契约解析，发布链路改造对下游透明。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Data
public class EventPublishCmd implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 事件ID（全局唯一，用于 outbox 幂等去重）
     */
    private String eventId;

    /**
     * 事件类型（= MQ routingKey，如 ORDER_CONFIRMED）
     */
    private String eventType;

    /**
     * 事件负载 JSON
     */
    private String payload;

    /**
     * 发布方租户ID（多租户；缺失时由服务端回落当前上下文，再缺失记 0 并告警）
     */
    private Long tenantId;
}