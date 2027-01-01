package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.rabbitmq.RabbitMQConfig;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.event.DriverStatusChangedEvent;
import com.itxinfei.logistics.event.VehicleStatusChangedEvent;
import com.itxinfei.logistics.service.loadplan.ITransportTaskReassignFlagService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

/**
 * 车辆/司机状态变更事件监听器（《85》批 15/16 · CAP-02 车辆司机状态联动）
 *
 * <p>消费 base 发布的 VEHICLE_STATUS_CHANGED / DRIVER_STATUS_CHANGED：把受影响的任务打上
 * 「改派待处理」标志（由 dispatch 编排层决定自动换车或转人工）。本监听器不做改派决策，
 * 只做「挂起/解除挂起」，失败即抛给死信，不允许静默丢失。</p>
 *
 * <p><b>幂等</b>：MQ 是 at-least-once，崩溃重投会重复挂起。以
 * {@code event:dedupe:{eventType}:{entityId}} 做 Redis SETNX，TTL 60s——同一条事件（同一 eventId）
 * 在窗口内只处理一次。Redis 不可用时降级为不去重继续处理：宁可重复执行（挂起本身是幂等的），
 * 也不能把消息扔掉。</p>
 *
 * <p><b>多租户</b>：消费线程无请求头，事件体 tenantId 由发布端补齐；入口建立
 * {@link TenantContextHolder} 系统态上下文供 MP 租户插件命中数据，finally 清理防线程复用串租户。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class VehicleDriverStatusMQListener {

    /** 事件去重窗口：远小于人工处理时长，只用于挡住 MQ 重投 */
    private static final Duration DEDUPE_TTL = Duration.ofSeconds(60);

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private ITransportTaskReassignFlagService reassignFlagService;

    /**
     * 车辆状态变更：故障标记/停用 → 挂起；解除故障/启用 → 恢复。
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_VEHICLE_STATUS_CHANGED)
    public void handleVehicleStatusChanged(String message) {
        log.info("[MQ监听] 收到车辆状态变更: {}", message);
        try {
            VehicleStatusChangedEvent event =
                    objectMapper.readValue(message, VehicleStatusChangedEvent.class);
            Long truckId = event.getTruckId();
            if (truckId == null) {
                log.warn("[MQ监听] 车辆状态事件缺少 truckId，跳过: {}", message);
                return;
            }
            runWithTenant(event, () -> {
                if (event.isNeedReassign()) {
                    int rows = reassignFlagService.pauseByTruck(truckId, event.getReason());
                    log.warn("[事件处理] 车辆[{}]变更类型[{}]，挂起 {} 个任务",
                            truckId, event.getChangeType(), rows);
                } else if (event.isResume()) {
                    int rows = reassignFlagService.resumeByTruck(truckId);
                    log.info("[事件处理] 车辆[{}]变更类型[{}]，解除 {} 个任务挂起",
                            truckId, event.getChangeType(), rows);
                } else {
                    log.debug("[事件处理] 车辆[{}]变更类型[{}]无需处理", truckId, event.getChangeType());
                }
            }, truckId);
        } catch (Exception e) {
            log.error("[MQ监听] 车辆状态事件处理失败: message={}", message, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * 司机状态变更：下班/停用 → 挂起；上班/启用 → 恢复。
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_DRIVER_STATUS_CHANGED)
    public void handleDriverStatusChanged(String message) {
        log.info("[MQ监听] 收到司机状态变更: {}", message);
        try {
            DriverStatusChangedEvent event =
                    objectMapper.readValue(message, DriverStatusChangedEvent.class);
            Long driverId = event.getDriverId();
            if (driverId == null) {
                log.warn("[MQ监听] 司机状态事件缺少 driverId，跳过: {}", message);
                return;
            }
            runWithTenant(event, () -> {
                if (event.isNeedReassign()) {
                    int rows = reassignFlagService.pauseByDriver(
                            driverId, event.getTruckId(), event.getReason());
                    log.warn("[事件处理] 司机[{}]变更类型[{}]，挂起 {} 个任务",
                            driverId, event.getChangeType(), rows);
                } else if (event.isResume()) {
                    int rows = reassignFlagService.resumeByDriver(driverId);
                    log.info("[事件处理] 司机[{}]变更类型[{}]，解除 {} 个任务挂起",
                            driverId, event.getChangeType(), rows);
                } else {
                    log.debug("[事件处理] 司机[{}]变更类型[{}]无需处理", driverId, event.getChangeType());
                }
            }, driverId);
        } catch (Exception e) {
            log.error("[MQ监听] 司机状态事件处理失败: message={}", message, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * 幂等闸门 + 租户上下文包裹：去重键 = 事件类型 + 主体ID。
     *
     * @param dedupeKeyBody 参与去重键的主体ID（车/司机）
     */
    private void runWithTenant(DomainEvent event, Runnable action, Object dedupeKeyBody) {
        String dedupeKey = "event:dedupe:" + event.getEventType() + ":" + dedupeKeyBody;
        // 先查后做：只有「已成功处理」才占用窗口——否则消费异常进死信、重投时会被自己挡住，丢掉重试机会
        if (isProcessed(dedupeKey)) {
            log.info("[MQ监听] 事件在去重窗口内已成功处理，跳过: type={}, key={}",
                    event.getEventType(), dedupeKey);
            return;
        }

        boolean systemContext = false;
        if (event.getTenantId() != null) {
            TenantContextHolder.setTenantId(event.getTenantId());
            systemContext = true;
        } else {
            log.warn("[MQ监听] 事件未携带租户，本条按租户0处理: type={}, eventId={}",
                    event.getEventType(), event.getEventId());
        }
        try {
            action.run();
        } finally {
            if (systemContext) {
                TenantContextHolder.clear();
            }
        }
        markProcessed(dedupeKey);
    }

    /**
     * 是否已在去重窗口内成功处理过；Redis 异常时视为「未处理」，继续往下走。
     */
    private boolean isProcessed(String key) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        } catch (Exception e) {
            log.warn("[MQ监听] Redis 去重不可用，本次降级直接处理: key={}", key, e);
            return false;
        }
    }

    /**
     * 处理成功后占用去重窗口；Redis 异常只告警，不影响本次结果。
     */
    private void markProcessed(String key) {
        try {
            redisTemplate.opsForValue().setIfAbsent(key, "1", DEDUPE_TTL);
        } catch (Exception e) {
            log.warn("[MQ监听] 回写去重键失败（不影响本次结果）: key={}", key, e);
        }
    }
}
