package com.itxinfei.logistics.listener;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.event.RouteRecalculatedEvent;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.service.GpsSseBroadcaster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 路线重算生效帧接收端（M3《113》§SPEC-3 / §SPEC-3.2.1 Step 5）
 *
 * <p>消费 dispatch 经 outbox 发出的 {@code ROUTE_RECALCULATED}（routingKey 同名），
 * 转手交给 {@link GpsSseBroadcaster#broadcastRouteUpdated}，向管理端调度视图推
 * {@code route_updated} 帧。复用域事件交换机 {@code xinfei.domain.event.exchange}，
 * 不另开 exchange。</p>
 *
 * <p>可靠性口径：本帧是提示性推送，丢失时调度刷新排线列表仍能看到已生效的新线路；
 * 因此解析/发送失败只记 warn 丢弃，不进死信、不影响别的事件。</p>
 *
 * <p>加载开关跟随本服务既有 MQ 消费总开关（与 {@code GpsRealtimeRabbitListener} 同条件），
 * 单体或主动关闭 MQ 消费的环境不加载。</p>
 */
@Slf4j
@Component
@Configuration
@ConditionalOnProperty(name = "xinfei.gps.realtime.rabbit.enabled", havingValue = "true", matchIfMissing = true)
public class RouteRecalcRabbitListener {

    public static final String QUEUE = "xinfei.domain.event.queue.route.recalculated";
    public static final String ROUTING_KEY = RouteRecalculatedEvent.EVENT_TYPE;

    private final GpsSseBroadcaster gpsSseBroadcaster;

    public RouteRecalcRabbitListener(GpsSseBroadcaster gpsSseBroadcaster) {
        this.gpsSseBroadcaster = gpsSseBroadcaster;
    }

    @Bean
    public TopicExchange domainEventBffExchange() {
        return new TopicExchange(EventPublisher.EXCHANGE_DOMAIN_EVENT, true, false);
    }

    @Bean
    public Queue routeRecalculatedBffQueue() {
        return QueueBuilder.durable(QUEUE).autoDelete().build();
    }

    @Bean
    public Binding routeRecalculatedBffBinding(Queue routeRecalculatedBffQueue, TopicExchange domainEventBffExchange) {
        return BindingBuilder.bind(routeRecalculatedBffQueue)
                .to(domainEventBffExchange)
                .with(ROUTING_KEY);
    }

    @RabbitListener(queues = QUEUE)
    public void onMessage(Message message) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            RouteRecalculatedEvent event = JSON.parseObject(json, RouteRecalculatedEvent.class);
            if (event == null || event.getRoutePlanId() == null) {
                return;
            }
            log.info("[路线变更帧] 收到重算生效事件: planId={}, version={}, line {} -> {}",
                    event.getRoutePlanId(), event.getRouteVersion(),
                    event.getOldLineId(), event.getNewLineId());
            gpsSseBroadcaster.broadcastRouteUpdated(event);
        } catch (Exception e) {
            log.warn("[路线变更帧] 处理失败，丢弃本帧: {}", e.getMessage());
        }
    }
}
