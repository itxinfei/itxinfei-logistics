package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.rabbitmq.RabbitMQConfig;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.event.DriverStatusChangedEvent;
import com.itxinfei.logistics.event.VehicleStatusChangedEvent;
import com.itxinfei.logistics.service.IReassignService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

/**
 * 车辆/司机状态变更 → 自动改派编排监听器（《85》批 16 · CAP-02）
 *
 * <p>与 work 侧 {@code VehicleDriverStatusMQListener} 并行消费同一交换机：work 挂起任务，
 * 本监听器决定「自动换车/换人」或「登记异常单转人工」。两者互不知晓，靠各自的幂等收敛。</p>
 *
 * <p><b>幂等</b>：去重键独立命名空间（{@code dispatch:event:dedupe:...}），避免与 work 侧
 * 同键互相顶掉；窗口 60s，只挡 MQ 重投，业务层还有 outcome=SKIPPED_NO_CHANGE / 异常单按 orderId 幂等兜底。</p>
 *
 * <p><b>失败语义</b>：解析或编排异常一律抛给死信（不 requeue），不允许静默丢失——
 * 自动改派漏一次就等于故障车继续挂在调度里无人处理。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class VehicleDriverReassignMQListener {

    /** 事件去重窗口：只用于挡住 MQ 重投，远小于人工处理时长 */
    private static final Duration DEDUPE_TTL = Duration.ofSeconds(60);

    /** 与 work 侧监听器隔离的命名空间，防止同一事件被对方先占窗口导致本侧跳过 */
    private static final String DEDUPE_PREFIX = "dispatch:event:dedupe:";

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private IReassignService reassignService;

    /**
     * 车辆状态变更：故障标记/停用 → 自动改派编排；解除故障/启用 → work 已清挂起，这里只记日志。
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_DISPATCH_VEHICLE_STATUS)
    public void handleVehicleStatusChanged(String message) {
        log.info("[MQ监听] 收到车辆状态变更(改派): {}", message);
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
                    int handled = reassignService.reassignByTruck(truckId, event.getReason());
                    log.warn("[事件处理] 车辆[{}]变更类型[{}]，自动改派处理 {} 个任务",
                            truckId, event.getChangeType(), handled);
                } else if (event.isResume()) {
                    log.info("[事件处理] 车辆[{}]变更类型[{}]，恢复类事件无需改派（work 已解除挂起）",
                            truckId, event.getChangeType());
                } else {
                    log.debug("[事件处理] 车辆[{}]变更类型[{}]无需处理", truckId, event.getChangeType());
                }
            }, truckId);
        } catch (Exception e) {
            log.error("[MQ监听] 车辆状态事件改派处理失败: message={}", message, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * 司机状态变更：离岗/停用 → 自动换人编排；上岗/启用 → work 已清宽限，这里只记日志。
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_DISPATCH_DRIVER_STATUS)
    public void handleDriverStatusChanged(String message) {
        log.info("[MQ监听] 收到司机状态变更(改派): {}", message);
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
                    int handled = reassignService.reassignByDriver(
                            driverId, event.getTruckId(), event.getReason());
                    log.warn("[事件处理] 司机[{}]变更类型[{}]，自动改派处理 {} 个任务",
                            driverId, event.getChangeType(), handled);
                } else if (event.isResume()) {
                    log.info("[事件处理] 司机[{}]变更类型[{}]，恢复类事件无需改派（work 已解除宽限）",
                            driverId, event.getChangeType());
                } else {
                    log.debug("[事件处理] 司机[{}]变更类型[{}]无需处理", driverId, event.getChangeType());
                }
            }, driverId);
        } catch (Exception e) {
            log.error("[MQ监听] 司机状态事件改派处理失败: message={}", message, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * 幂等闸门 + 租户上下文包裹：去重键 = 消费者命名空间 + 事件类型 + 主体ID。
     *
     * <p>先查后做：只有成功处理完才占窗口；异常进死信后重投不被自己挡住。</p>
     */
    private void runWithTenant(DomainEvent event, Runnable action, Object dedupeKeyBody) {
        String dedupeKey = DEDUPE_PREFIX + event.getEventType() + ":" + dedupeKeyBody;
        if (isProcessed(dedupeKey)) {
            log.info("[MQ监听] 改派事件在去重窗口内已成功处理，跳过: type={}, key={}",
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

    private boolean isProcessed(String key) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        } catch (Exception e) {
            log.warn("[MQ监听] Redis 去重不可用，本次降级直接处理: key={}", key, e);
            return false;
        }
    }

    private void markProcessed(String key) {
        try {
            redisTemplate.opsForValue().setIfAbsent(key, "1", DEDUPE_TTL);
        } catch (Exception e) {
            log.warn("[MQ监听] 回写去重键失败（不影响本次结果）: key={}", key, e);
        }
    }
}
