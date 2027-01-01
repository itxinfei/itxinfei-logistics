package com.itxinfei.logistics.config.rabbitmq;

import com.itxinfei.logistics.mq.EventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.amqp.autoconfigure.RabbitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ配置
 *
 * 配置交换机、队列、绑定关系
 * 配置消息转换器
 * 配置监听器容器
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-07-01
 */
@Slf4j
@Configuration
public class RabbitMQConfig {

    /**
     * 领域事件交换机
     */
    public static final String EXCHANGE_DOMAIN_EVENT = "xinfei.domain.event.exchange";

    /**
     * 订单确认队列
     */
    public static final String QUEUE_ORDER_CONFIRMED = "xinfei.domain.event.queue.order.confirmed";

    /**
     * 揽收完成队列
     */
    public static final String QUEUE_PICKUP_COMPLETED = "xinfei.domain.event.queue.pickup.completed";

    /**
     * 订单交付队列
     */
    public static final String QUEUE_ORDER_DELIVERED = "xinfei.domain.event.queue.order.delivered";

    /**
     * 到自提点队列（A-6 /《108》§3.1：到件通知触发源 ORDER_PICKUP_ARRIVED）
     */
    public static final String QUEUE_ORDER_PICKUP_ARRIVED = "xinfei.domain.event.queue.order.pickup.arrived";

    /**
     * 死信队列
     */
    public static final String QUEUE_DEAD_LETTER = "xinfei.domain.event.queue.dead.letter";

    /**
     * 车辆状态变更队列（《85》批 16 · CAP-02：dispatch 自动改派编排）
     */
    public static final String QUEUE_DISPATCH_VEHICLE_STATUS = "xinfei.domain.event.queue.dispatch.vehicle.status";

    /**
     * 司机状态变更队列（《85》批 16 · CAP-02：dispatch 自动改派编排）
     */
    public static final String QUEUE_DISPATCH_DRIVER_STATUS = "xinfei.domain.event.queue.dispatch.driver.status";

    /**
     * 路径重算触发队列（M3 智能路径重算，《113》§SPEC-2/§SPEC-3）：
     * netty 的 DEVIATE_ROUTE / ETA_DEVIATION 告警落库后发 {@code ROUTE_RECALC_REQUIRED}，本队列消费并做机构级线路重选。
     */
    public static final String QUEUE_ROUTE_RECALC_REQUIRED = "xinfei.domain.event.queue.route.recalc.required";

    /**
     * 快递员偏离计划路线队列（《109》§SPEC-3 / M3 缺口 6）：
     * netty 判定连续 N 个轨迹点离末端计划走廊 &gt; 500m 后发 {@code COURIER_ROUTE_DEVIATE}，
     * 本队列消费并做末端 TSP 重排（直接回写 work_pickup_dispatch_task.route_seq）。
     */
    public static final String QUEUE_COURIER_ROUTE_DEVIATE = "xinfei.domain.event.queue.courier.route.deviate";

    /**
     * 交换机
     */
    @Bean
    public TopicExchange domainEventExchange() {
        return new TopicExchange(EXCHANGE_DOMAIN_EVENT, true, false);
    }

    /**
     * 订单确认队列
     */
    @Bean
    public Queue orderConfirmedQueue() {
        return QueueBuilder.durable(QUEUE_ORDER_CONFIRMED)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 揽收完成队列
     */
    @Bean
    public Queue pickupCompletedQueue() {
        return QueueBuilder.durable(QUEUE_PICKUP_COMPLETED)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 订单交付队列
     */
    @Bean
    public Queue orderDeliveredQueue() {
        return QueueBuilder.durable(QUEUE_ORDER_DELIVERED)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 到自提点队列（A-6 /《108》§3.1）
     */
    @Bean
    public Queue orderPickupArrivedQueue() {
        return QueueBuilder.durable(QUEUE_ORDER_PICKUP_ARRIVED)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 死信队列
     */
    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(QUEUE_DEAD_LETTER).build();
    }

    /**
     * 车辆状态变更队列（dispatch 自动改派）
     */
    @Bean
    public Queue dispatchVehicleStatusQueue() {
        return QueueBuilder.durable(QUEUE_DISPATCH_VEHICLE_STATUS)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 司机状态变更队列（dispatch 自动改派）
     */
    @Bean
    public Queue dispatchDriverStatusQueue() {
        return QueueBuilder.durable(QUEUE_DISPATCH_DRIVER_STATUS)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 路径重算触发队列（M3）：失败进统一死信，不无限重投
     */
    @Bean
    public Queue routeRecalcRequiredQueue() {
        return QueueBuilder.durable(QUEUE_ROUTE_RECALC_REQUIRED)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 快递员偏离计划路线队列（《109》§SPEC-3）：失败进统一死信，不无限重投
     */
    @Bean
    public Queue courierRouteDeviateQueue() {
        return QueueBuilder.durable(QUEUE_COURIER_ROUTE_DEVIATE)
            .withArgument("x-dead-letter-exchange", "")
            .withArgument("x-dead-letter-routing-key", QUEUE_DEAD_LETTER)
            .build();
    }

    /**
     * 绑定：订单确认队列 -> 交换机
     */
    @Bean
    public Binding orderConfirmedBinding() {
        return BindingBuilder.bind(orderConfirmedQueue())
            .to(domainEventExchange())
            .with("ORDER_CONFIRMED");
    }

    /**
     * 绑定：揽收完成队列 -> 交换机
     */
    @Bean
    public Binding pickupCompletedBinding() {
        return BindingBuilder.bind(pickupCompletedQueue())
            .to(domainEventExchange())
            .with("PICKUP_COMPLETED");
    }

    /**
     * 绑定：订单交付队列 -> 交换机
     */
    @Bean
    public Binding orderDeliveredBinding() {
        return BindingBuilder.bind(orderDeliveredQueue())
            .to(domainEventExchange())
            .with("ORDER_DELIVERED");
    }

    /**
     * 绑定：到自提点队列 -> 交换机（A-6 /《108》§3.1）
     */
    @Bean
    public Binding orderPickupArrivedBinding() {
        return BindingBuilder.bind(orderPickupArrivedQueue())
            .to(domainEventExchange())
            .with("ORDER_PICKUP_ARRIVED");
    }

    /**
     * 绑定：车辆状态变更队列 -> 交换机（CAP-02 /《85》批 16）
     */
    @Bean
    public Binding dispatchVehicleStatusBinding() {
        return BindingBuilder.bind(dispatchVehicleStatusQueue())
            .to(domainEventExchange())
            .with("VEHICLE_STATUS_CHANGED");
    }

    /**
     * 绑定：司机状态变更队列 -> 交换机（CAP-02 /《85》批 16）
     */
    @Bean
    public Binding dispatchDriverStatusBinding() {
        return BindingBuilder.bind(dispatchDriverStatusQueue())
            .to(domainEventExchange())
            .with("DRIVER_STATUS_CHANGED");
    }

    /**
     * 绑定：路径重算触发队列 -> 交换机（M3）
     */
    @Bean
    public Binding routeRecalcRequiredBinding() {
        return BindingBuilder.bind(routeRecalcRequiredQueue())
            .to(domainEventExchange())
            .with("ROUTE_RECALC_REQUIRED");
    }

    /**
     * 绑定：快递员偏离计划路线队列 -> 交换机（《109》§SPEC-3）
     */
    @Bean
    public Binding courierRouteDeviateBinding() {
        return BindingBuilder.bind(courierRouteDeviateQueue())
            .to(domainEventExchange())
            .with("COURIER_ROUTE_DEVIATE");
    }

    /**
     * 消息转换器
     * 使用JSON格式序列化/反序列化
     */
    @Bean
    public JacksonJsonMessageConverter jacksonJsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    /**
     * RabbitTemplate配置
     *
     * <p>开启 publisher confirm（correlated）+ mandatory/returns：{@code convertAndSend} 同步返回
     * 只代表「已交给客户端」，不代表 broker 已接收或已路由到队列；未确认/不可路由时在此告警，
     * 避免 outbox 把实际丢失的消息记成「已发送」（R-dispatch-003）。回调为异步，不改变 sendRaw 的同步返回语义。</p>
     */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         JacksonJsonMessageConverter messageConverter) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        rabbitTemplate.setMessageConverter(messageConverter);
        rabbitTemplate.setMandatory(true);
        rabbitTemplate.setConfirmCallback((correlationData, ack, cause) -> {
            if (ack) {
                log.debug("[MQ] broker 已确认接收: {}", correlationData == null ? null : correlationData.getId());
            } else {
                log.error("[MQ] broker 未确认接收（消息可能已丢失，需人工核查 outbox 补偿）: " +
                                "correlationData={}, cause={}",
                        correlationData == null ? null : correlationData.getId(), cause);
            }
        });
        rabbitTemplate.setReturnsCallback(returned -> log.error(
                "[MQ] 消息不可路由（mandatory 触发 returns，未进任何队列）: exchange={}, routingKey={}, " +
                        "replyCode={}, replyText={}",
                returned.getExchange(), returned.getRoutingKey(),
                returned.getReplyCode(), returned.getReplyText()));
        return rabbitTemplate;
    }

    /**
     * 监听器容器工厂配置
     * 配置并发数、预取数量等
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
        factory.setDefaultRequeueRejected(false); // 消费失败不重新入队，进入死信队列
        return factory;
    }
}
