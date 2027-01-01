package com.itxinfei.logistics.mq;

import com.itxinfei.logistics.common.utils.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Function;

/**
 * 领域事件发布网关（D13 outbox 的 BFF 侧兜底）。
 *
 * <p>BFF 无数据源、不能自建待发箱，正常路径是 Feign 调 itxinfei-logistics-dispatch 内部端点
 * 「先落箱再投递」。但 dispatch 不可达时 Feign 会抛异常，事件就此丢失。
 * 本网关把这段调用编排成：最多 {@value #REMOTE_MAX_ATTEMPTS} 次尝试，全部失败
 * （连接/超时类异常）后降级用 {@link EventPublisher#sendRaw} 直发 MQ，把“丢事件”
 * 变成“多一次可观测的降级”。</p>
 *
 * <p>语义约定：</p>
 * <ul>
 *   <li>dispatch 明确拒绝（返回 code != 0，如参数非法）：不重试也不直发，
 *       避免非法 payload 污染 MQ；</li>
 *   <li>调用异常（连接被拒/超时/响应丢失）：重试，最终降级直发；</li>
 *   <li>降级直发可能与 outbox 已投递的同 eventId 重复，由下游幂等兜底
 *       （结算消费者支持幂等重放），并在日志打 [降级直发] 便于人工核对。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Slf4j
@Component
public class EventPublishGateway {

    /** 调用 dispatch 的最大尝试次数（含首次） */
    private static final int REMOTE_MAX_ATTEMPTS = 3;

    /** 重试间隔（毫秒）：失败路径才等待，正常发布零延迟 */
    private static final long RETRY_INTERVAL_MS = 300L;

    /** 降级直发的最大尝试次数（RabbitMQ 短暂抖动时自愈） */
    private static final int FALLBACK_MAX_ATTEMPTS = 3;

    private static final int SUCCESS_CODE = 0;

    private final EventPublisher eventPublisher;

    public EventPublishGateway(EventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    /**
     * 经 dispatch 发布领域事件，dispatch 不可达时降级直发 MQ。
     *
     * @param cmd          事件命令（eventId/eventType/payload/tenantId）
     * @param remotePublish 远程发布实现（BFF 传入自己的 {@code DispatchEventFeign::publish}）
     * @return true=确认接收（或降级直发成功）；false=明确拒绝或降级亦失败（事件可能丢失，需查日志）
     */
    public boolean publishViaDispatch(EventPublishCmd cmd, Function<EventPublishCmd, Result> remotePublish) {
        for (int attempt = 1; attempt <= REMOTE_MAX_ATTEMPTS; attempt++) {
            Result result;
            try {
                result = remotePublish.apply(cmd);
            } catch (Exception e) {
                log.warn("[事件发布] 第 {}/{} 次调用 dispatch 异常: eventType={}, eventId={}, err={}",
                        attempt, REMOTE_MAX_ATTEMPTS, cmd.getEventType(), cmd.getEventId(), e.getMessage());
                sleepBeforeNextAttempt();
                continue;
            }
            if (result != null && Integer.valueOf(SUCCESS_CODE).equals(result.get("code"))) {
                return true;
            }
            if (result != null) {
                // 服务端确定性拒绝：重试与直发都无意义（直发只会让下游消费非法消息）
                log.error("[事件发布] dispatch 拒绝接收: eventType={}, eventId={}, result={}",
                        cmd.getEventType(), cmd.getEventId(), result);
                return false;
            }
            // 响应为空：按失败处理，走重试
            log.warn("[事件发布] 第 {}/{} 次调用 dispatch 无响应: eventType={}, eventId={}",
                    attempt, REMOTE_MAX_ATTEMPTS, cmd.getEventType(), cmd.getEventId());
            sleepBeforeNextAttempt();
        }

        log.error("[事件发布][降级直发] dispatch {} 次不可达，改直发 MQ: eventType={}, eventId={}",
                REMOTE_MAX_ATTEMPTS, cmd.getEventType(), cmd.getEventId());
        for (int attempt = 1; attempt <= FALLBACK_MAX_ATTEMPTS; attempt++) {
            if (eventPublisher.sendRaw(cmd.getEventType(), cmd.getPayload())) {
                return true;
            }
            sleepBeforeNextAttempt();
        }
        log.error("[事件发布][降级直发] MQ 直发 {} 次仍失败，事件丢失: eventType={}, eventId={}",
                FALLBACK_MAX_ATTEMPTS, cmd.getEventType(), cmd.getEventId());
        return false;
    }

    private void sleepBeforeNextAttempt() {
        try {
            Thread.sleep(RETRY_INTERVAL_MS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}