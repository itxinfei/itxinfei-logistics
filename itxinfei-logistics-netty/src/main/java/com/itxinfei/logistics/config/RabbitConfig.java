package com.itxinfei.logistics.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 配置类
 * 自动声明 GPS 轨迹相关的交换机、队列和绑定
 */
@Configuration
public class RabbitConfig {

    public static final String GPS_EXCHANGE = "xinfei.gps.exchange";
    public static final String GPS_QUEUE = "xinfei.gps.queue";
    public static final String GPS_ROUTING_KEY = "gps.#";
    /**
     * GPS 死信队列：消费重试耗尽的消息经主队列 DLX（默认交换机）落入这里，
     * 避免一条永远处理不了的毒消息在主队列里无限重投、把单消费者卡死。
     */
    public static final String GPS_DLQ = "xinfei.gps.dlq";

    /**
     * 实时 GPS 业务帧分发（《89》§4.2 / 《134》AC-2）：独立交换机，
     * 不复用 {@link #GPS_EXCHANGE}（其 {@code gps.#} 绑定会误投主落库队列）。
     */
    public static final String GPS_REALTIME_EXCHANGE = "xinfei.gps.realtime.exchange";
    public static final String GPS_REALTIME_QUEUE = "xinfei.gps.realtime.queue";
    public static final String GPS_REALTIME_ROUTING_KEY = "gps.realtime";

    /**
     * GPS 轨迹交换机
     */
    @Bean
    public TopicExchange gpsExchange() {
        return ExchangeBuilder.topicExchange(GPS_EXCHANGE)
                .durable(true)
                .build();
    }

    /**
     * GPS 轨迹队列：绑定死信交换机（默认交换机），重试耗尽的消息按 {@link #GPS_DLQ} 路由进死信队列
     */
    @Bean
    public Queue gpsQueue() {
        return QueueBuilder.durable(GPS_QUEUE)
                .withArgument("x-dead-letter-exchange", "")
                .withArgument("x-dead-letter-routing-key", GPS_DLQ)
                .build();
    }

    /**
     * GPS 死信队列：毒消息最终落点，人工排查后可重新投回主队列
     */
    @Bean
    public Queue gpsDeadLetterQueue() {
        return QueueBuilder.durable(GPS_DLQ).build();
    }

    /**
     * GPS 轨迹队列绑定到交换机
     */
    @Bean
    public Binding gpsBinding(Queue gpsQueue, TopicExchange gpsExchange) {
        return BindingBuilder.bind(gpsQueue)
                .to(gpsExchange)
                .with(GPS_ROUTING_KEY);
    }

    /** 实时 GPS 业务帧交换机（微服务跨进程；单体不启用 Rabbit 转发） */
    @Bean
    public TopicExchange gpsRealtimeExchange() {
        return ExchangeBuilder.topicExchange(GPS_REALTIME_EXCHANGE)
                .durable(true)
                .build();
    }

    /** 实时 GPS 业务帧队列（auto-delete：消费者断开即清理，避免单体/停机时堆积历史帧） */
    @Bean
    public Queue gpsRealtimeQueue() {
        return QueueBuilder.durable(GPS_REALTIME_QUEUE).autoDelete().build();
    }

    @Bean
    public Binding gpsRealtimeBinding(Queue gpsRealtimeQueue, TopicExchange gpsRealtimeExchange) {
        return BindingBuilder.bind(gpsRealtimeQueue)
                .to(gpsRealtimeExchange)
                .with(GPS_REALTIME_ROUTING_KEY);
    }
}
