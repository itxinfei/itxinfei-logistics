package com.itxinfei.logistics.mq;

import tools.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.TimeUnit;

/**
 * 领域事件发布器
 *
 * 使用RabbitMQ发送领域事件
 * 支持异步处理，提高系统响应速度
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-07-01
 */
@Slf4j
@Component
public class EventPublisher {

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    /**
     * 交换机名称
     */
    public static final String EXCHANGE_DOMAIN_EVENT = "xinfei.domain.event.exchange";

    /**
     * 最大重试次数
     */
    private static final int MAX_RETRY_COUNT = 3;

    /**
     * 重试间隔（秒）
     */
    private static final long RETRY_INTERVAL_SECONDS = 2;

    /**
     * 发布领域事件
     *
     * @param event 领域事件
     * @param <T> 事件类型
     */
    public <T extends DomainEvent> void publish(T event) {
        String eventId = event.getEventId();
        // 多租户补齐：MQ 消费线程没有请求上下文，事件必须自带租户，
        // 否则下游按 tenant_id=0 过滤恒空（结算/短信静默丢失）。
        if (event.getTenantId() == null) {
            Long tenantId = resolvePublishTenantId();
            if (tenantId != null) {
                event.setTenantId(tenantId);
            } else {
                log.warn("[事件发布] 事件未携带租户且当前线程无租户上下文，消费端将回落租户0: type={}, eventId={}",
                        event.getEventType(), eventId);
            }
        }
        for (int attempt = 1; attempt <= MAX_RETRY_COUNT; attempt++) {
            try {
                String routingKey = event.getEventType();
                String message = objectMapper.writeValueAsString(event);

                log.info("[事件发布] 发布事件: type={}, eventId={}, tenantId={}, routingKey={}, attempt={}/{}",
                        event.getEventType(), eventId, event.getTenantId(), routingKey, attempt, MAX_RETRY_COUNT);

                rabbitTemplate.convertAndSend(EXCHANGE_DOMAIN_EVENT, routingKey, message);

                log.info("[事件发布] 事件发布成功: eventId={}", eventId);
                return;
            } catch (Exception e) {
                log.error("[事件发布] 事件发布失败: eventId={}, attempt={}/{}",
                    eventId, attempt, MAX_RETRY_COUNT, e);
                if (attempt < MAX_RETRY_COUNT) {
                    try {
                        TimeUnit.SECONDS.sleep(RETRY_INTERVAL_SECONDS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        log.error("[事件发布] 重试等待被中断: eventId={}", eventId, ie);
                        break;
                    }
                }
            }
        }
        log.error("[事件发布] 事件发布最终失败（已重试{}次）: eventId={}", MAX_RETRY_COUNT, eventId);
    }
    /**
     * 单次发送原始事件负载（D13 outbox 专用发送原语）。
     *
     * <p>与 {@link #publish(DomainEvent)} 的区别：不做进程内 3 次重试——重试语义统一由
     * itxinfei-logistics-dispatch 的 outbox 补偿任务承担，避免「进程内重试 + 表重发」双口径；
     * 返回是否成功，供调用方决定 outbox 状态流转。</p>
     *
     * @param routingKey 路由键（= eventType）
     * @param payload    事件负载 JSON
     * @return true=已交给 RabbitMQ；false=发送异常（broker 未收到）
     */
    public boolean sendRaw(String routingKey, String payload) {
        try {
            rabbitTemplate.convertAndSend(EXCHANGE_DOMAIN_EVENT, routingKey, payload);
            return true;
        } catch (Exception e) {
            log.error("[事件发布] 原始负载发送失败: routingKey={}", routingKey, e);
            return false;
        }
    }

    /**
     * 解析发布线程的租户ID：① 当前 HTTP 请求头 tenantId（网关登录后注入）；
     * ② 系统态线程上下文 {@link TenantContextHolder}（定时任务等）。
     * 两者都缺失返回 null，由消费端按自身兜底策略处理。
     */
    private Long resolvePublishTenantId() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            String header = attributes.getRequest().getHeader("tenantId");
            if (header != null && !header.trim().isEmpty()) {
                try {
                    return Long.parseLong(header.trim());
                } catch (NumberFormatException ignored) {
                    // 非法头值落到下一级
                }
            }
        }
        return TenantContextHolder.getTenantId();
    }

    /**
     * 发布订单确认事件
     *
     * @param event 订单确认事件
     */
    public void publishOrderConfirmed(com.itxinfei.logistics.event.OrderConfirmedEvent event) {
        publish((DomainEvent) event);
    }

    /**
     * 发布揽收完成事件
     *
     * @param event 揽收完成事件
     */
    public void publishPickupCompleted(com.itxinfei.logistics.event.PickupCompletedEvent event) {
        publish((DomainEvent) event);
    }

    /**
     * 发布订单交付事件
     *
     * @param event 订单交付事件
     */
    public void publishOrderDelivered(com.itxinfei.logistics.event.OrderDeliveredEvent event) {
        publish((DomainEvent) event);
    }

    /**
     * 发布到自提点事件（A-6 /《108》到件通知触发源）
     *
     * @param event 到自提点事件
     */
    public void publishOrderPickupArrived(com.itxinfei.logistics.event.OrderPickupArrivedEvent event) {
        publish((DomainEvent) event);
    }
}
