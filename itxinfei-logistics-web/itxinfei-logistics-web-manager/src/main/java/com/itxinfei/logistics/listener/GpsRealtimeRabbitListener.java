package com.itxinfei.logistics.listener;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 微服务版实时 GPS 业务帧接收端（《89》§4.2 / 《134》拍板 4）。
 *
 * <p>队列声明与 netty {@code RabbitConfig} 同属性幂等，保证任一端先启动都可建队列；
 * 收到后重新发布 ApplicationEvent 给 {@code GpsSseBroadcaster}，与单体的进程内链路同逻辑。
 * 单体版配置 {@code xinfei.gps.realtime.rabbit.enabled=false}，本类不加载，避免重复消费。</p>
 */
@Slf4j
@Component
@Configuration
@ConditionalOnProperty(name = "xinfei.gps.realtime.rabbit.enabled", havingValue = "true", matchIfMissing = true)
public class GpsRealtimeRabbitListener {

    public static final String EXCHANGE = "xinfei.gps.realtime.exchange";
    public static final String QUEUE = "xinfei.gps.realtime.queue";
    public static final String ROUTING_KEY = "gps.realtime";

    private final ApplicationEventPublisher eventPublisher;

    public GpsRealtimeRabbitListener(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    @Bean
    public TopicExchange gpsRealtimeBffExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean
    public Queue gpsRealtimeBffQueue() {
        return QueueBuilder.durable(QUEUE).autoDelete().build();
    }

    @Bean
    public Binding gpsRealtimeBffBinding(Queue gpsRealtimeBffQueue, TopicExchange gpsRealtimeBffExchange) {
        return BindingBuilder.bind(gpsRealtimeBffQueue).to(gpsRealtimeBffExchange).with(ROUTING_KEY);
    }

    @RabbitListener(queues = QUEUE)
    public void onMessage(Message message) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            GpsLocationUpdatedEvent event = JSON.parseObject(json, GpsLocationUpdatedEvent.class);
            if (event == null || event.truckId() == null) {
                return;
            }
            eventPublisher.publishEvent(event);
        } catch (Exception e) {
            log.warn("[GPS实时] 业务帧解析失败，丢弃本帧: {}", e.getMessage());
        }
    }
}
