package com.itxinfei.logistics.config.rabbitmq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.amqp.autoconfigure.RabbitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * work 侧 RabbitMQ 配置（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>work 此前没有任何 MQ 基础设施：这里从零声明领域事件交换机、两条业务队列与死信队列。
 * 队列与死信一律带 {@code work.} 前缀，与 dispatch 的同名队列隔离——RabbitMQ 的队列是
 * 全局实体，同名同参会被多应用共用，消息会跨服务被抢走或死信无人处理。</p>
 *
 * <p>交换机与 {@code common/mq/EventPublisher.EXCHANGE_DOMAIN_EVENT} 保持一致（topic、durable），
 * routingKey = eventType。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Configuration
public class RabbitMQConfig {

    /** 领域事件交换机（与 common EventPublisher 约定一致） */
    public static final String EXCHANGE_DOMAIN_EVENT = "xinfei.domain.event.exchange";

    /** 车辆状态变更队列 */
    public static final String QUEUE_VEHICLE_STATUS_CHANGED = "xinfei.domain.event.queue.work.vehicle.status";

    /** 司机状态变更队列 */
    public static final String QUEUE_DRIVER_STATUS_CHANGED = "xinfei.domain.event.queue.work.driver.status";

    /** work 侧死信队列（与 dispatch 各自独立，避免跨服务串队列） */
    public static final String QUEUE_WORK_DEAD_LETTER = "xinfei.domain.event.queue.work.dead.letter";

    @Bean
    public TopicExchange domainEventExchange() {
        return new TopicExchange(EXCHANGE_DOMAIN_EVENT, true, false);
    }

    @Bean
    public Queue vehicleStatusQueue() {
        return QueueBuilder.durable(QUEUE_VEHICLE_STATUS_CHANGED)
                .withArgument("x-dead-letter-exchange", "")
                .withArgument("x-dead-letter-routing-key", QUEUE_WORK_DEAD_LETTER)
                .build();
    }

    @Bean
    public Queue driverStatusQueue() {
        return QueueBuilder.durable(QUEUE_DRIVER_STATUS_CHANGED)
                .withArgument("x-dead-letter-exchange", "")
                .withArgument("x-dead-letter-routing-key", QUEUE_WORK_DEAD_LETTER)
                .build();
    }

    @Bean
    public Queue workDeadLetterQueue() {
        return QueueBuilder.durable(QUEUE_WORK_DEAD_LETTER).build();
    }

    @Bean
    public Binding vehicleStatusBinding() {
        return BindingBuilder.bind(vehicleStatusQueue())
                .to(domainEventExchange())
                .with("VEHICLE_STATUS_CHANGED");
    }

    @Bean
    public Binding driverStatusBinding() {
        return BindingBuilder.bind(driverStatusQueue())
                .to(domainEventExchange())
                .with("DRIVER_STATUS_CHANGED");
    }

    /**
     * 消息转换器（JSON）。work 的监听器以 String 接收再自行反序列化，
     * 与 dispatch OrderEventMQListener 保持同一口径，避免两套解码风格。
     */
    @Bean
    public JacksonJsonMessageConverter jacksonJsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    /**
     * 监听器容器工厂：并发数取配置，消费失败不进死信重排（避免毒消息无限循环）。
     */
    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            JacksonJsonMessageConverter messageConverter,
            RabbitProperties rabbitProperties) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(messageConverter);
        factory.setConcurrentConsumers(rabbitProperties.getListener().getSimple().getConcurrency());
        factory.setMaxConcurrentConsumers(rabbitProperties.getListener().getSimple().getMaxConcurrency());
        factory.setPrefetchCount(rabbitProperties.getListener().getSimple().getPrefetch());
        factory.setDefaultRequeueRejected(false);
        return factory;
    }
}
