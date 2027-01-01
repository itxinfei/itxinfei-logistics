package com.itxinfei.logistics.task;

import com.itxinfei.logistics.service.IAutoDispatchFallbackService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 取派件任务自动派兜底定时任务（D-43）。
 *
 * <p>扫描「超时未分配 / 待人工分配」的任务，按网点+负载指派给负载最低的快递员（详见
 * {@code AutoDispatchFallbackServiceImpl}）。多实例并发由条件写（CAS）防重复指派，无需分布式锁。</p>
 *
 * <p>开关默认 false：先随版本发布观察，再在 Nacos 打开（{@code pickup.auto-dispatch.enabled=true}），
 * 与《12》「开关默认 false」的灰度口径一致；超时阈值、扫描间隔、每轮条数均可经 Nacos 覆盖。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class PickupAutoDispatchTask {

    private final IAutoDispatchFallbackService autoDispatchFallbackService;

    @Value("${pickup.auto-dispatch.enabled:false}")
    private boolean enabled;

    /** 每轮最多处理条数 */
    @Value("${pickup.auto-dispatch.batch-limit:50}")
    private int batchLimit;

    public PickupAutoDispatchTask(IAutoDispatchFallbackService autoDispatchFallbackService) {
        this.autoDispatchFallbackService = autoDispatchFallbackService;
    }

    /**
     * 兜底扫描：默认 60 秒一轮。
     */
    @Scheduled(fixedDelayString = "${pickup.auto-dispatch.interval-ms:60000}")
    public void autoAssign() {
        if (!enabled) {
            return;
        }
        try {
            autoDispatchFallbackService.scanAndAssign(batchLimit);
        } catch (Exception e) {
            // 单轮异常不影响下一轮；下轮仍会扫到这些未分配任务
            log.error("[自动派兜底] 本轮执行异常", e);
        }
    }
}
