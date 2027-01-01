package com.itxinfei.logistics.service;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessagePropertiesBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 用于操作 RabbitMQ
 * 所有业务事件 + 轨迹数据都走RabbitMQ
 *
 * <p>发送统一走 {@link #sendExecutor} 专用线程池，调用方分两种：</p>
 * <ul>
 *   <li>{@link #sendGpsTrace}（同步）：HTTP 入口等可阻塞调用方，带超时返回是否成功；</li>
 *   <li>{@link #sendGpsTraceAsync}（异步）：Netty EventLoop 用，立即返回不阻塞，
 *       结果经回调回填，调用方据此回 OK/ERR——不再出现「发送失败也回 OK」的静默丢轨迹。</li>
 * </ul>
 * <p>线程池满时快速失败返回 false（宁可让设备收到 ERR 重传，也不让 EventLoop 卡在 MQ IO 上）。</p>
 */
@Slf4j
@Component
public class RabbitSender {

    public final static String GPS_EXCHANGE = "xinfei.gps.exchange";//GPS轨迹交换机
    public final static String GPS_QUEUE = "xinfei.gps.queue";//GPS轨迹队列
    public final static String GPS_ROUTING_KEY = "gps.#";//GPS轨迹路由键

    /** 同步发送的等待上限（秒）：超出按失败处理，避免调用线程被 broker 拖死 */
    private static final long SEND_TIMEOUT_SECONDS = 5L;

    /**
     * 轨迹消息专用发送线程池（核心 2 / 最大 8 / 队列 2000）。
     * 独立于 Netty EventLoop 与 Tomcat 线程，MQ 抖动只积压在这里，不反噬网络线程。
     */
    private final ThreadPoolExecutor sendExecutor = new ThreadPoolExecutor(
            2, 8, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(2000),
            r -> {
                Thread t = new Thread(r, "gps-mq-sender");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    @Autowired
    private RabbitTemplate rabbitTemplate;

    /**
     * 同步发送 GPS 轨迹消息（HTTP 入口等可阻塞场景）。
     *
     * @return 是否成功投递到 RabbitMQ；失败不抛异常，由调用方决定提示口径
     */
    public boolean sendGpsTrace(String truckId, String message) {
        try {
            return Boolean.TRUE.equals(sendExecutor.submit(() -> doSend(truckId, message))
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } catch (RejectedExecutionException e) {
            log.error("发送RabbitMQ GPS轨迹消息失败（发送线程池已满）: truckId={}, 消息将被丢弃", truckId);
            return false;
        } catch (Exception e) {
            log.error("发送RabbitMQ GPS轨迹消息失败: truckId={}", truckId, e);
            return false;
        }
    }

    /**
     * 异步发送 GPS 轨迹消息（Netty EventLoop 专用）：提交后立即返回，绝不阻塞网络线程。
     *
     * @return 投递结果（线程池满时为 false）
     */
    public CompletableFuture<Boolean> sendGpsTraceAsync(String truckId, String message) {
        try {
            return CompletableFuture.supplyAsync(() -> doSend(truckId, message), sendExecutor);
        } catch (RejectedExecutionException e) {
            log.error("发送RabbitMQ GPS轨迹消息失败（发送线程池已满）: truckId={}, 消息将被丢弃", truckId);
            return CompletableFuture.completedFuture(false);
        }
    }

    private boolean doSend(String truckId, String message) {
        try {
            String routingKey = "gps." + truckId;
            // message 本身已是 JSON 文本：必须发原始 UTF-8 字节，不能用 convertAndSend(String)。
            // Spring Boot 的 Jackson2JsonMessageConverter 会把 String 再序列化成带引号的 JSON 字符串
            // （如 "{\"businessId\":...}"），导致消费端 JSON.parseObject(body, LocationEntity.class) 解析失败（2026-12-30 实推复现）。
            Message amqpMessage = new Message(
                    message.getBytes(StandardCharsets.UTF_8),
                    MessagePropertiesBuilder.newInstance()
                            .setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN)
                            .setContentEncoding("UTF-8")
                            .build());
            rabbitTemplate.send(GPS_EXCHANGE, routingKey, amqpMessage);
            log.debug("RabbitMQ GPS轨迹消息发送成功: truckId={}", truckId);
            return true;
        } catch (Exception e) {
            log.error("发送RabbitMQ GPS轨迹消息失败: truckId={}", truckId, e);
            return false;
        }
    }

    @PreDestroy
    public void destroy() {
        // 等在途投递排空再退，避免发布时把已提交的轨迹消息丢掉
        sendExecutor.shutdown();
        try {
            if (!sendExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                sendExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            sendExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
