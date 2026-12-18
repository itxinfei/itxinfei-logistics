package com.itxinfei.logistics.task;

import com.itxinfei.logistics.service.IWorkSignCompensationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 妥投本地消息补偿定时任务（C2 / SIG-006）。
 *
 * <p>work 未接入 xxl-job，用 Spring {@code @Scheduled} 即可；多实例并发由
 * 「领取租约」（原子后推 next_retry_time）防重，不需要分布式锁。</p>
 *
 * <p>开关默认 false：先随版本发布观察，再在 Nacos 打开
 * （{@code sign.compensation.enabled=true}），与《12》「开关默认 false」的灰度口径一致。</p>
 */
@Slf4j
@Component
public class SignCompensationRetryTask {

    private final IWorkSignCompensationService signCompensationService;

    @Value("${sign.compensation.enabled:false}")
    private boolean enabled;

    public SignCompensationRetryTask(IWorkSignCompensationService signCompensationService) {
        this.signCompensationService = signCompensationService;
    }

    /**
     * 补偿扫描：默认 30 秒一轮；单轮最多处理 50 条（服务内常量）。
     */
    @Scheduled(fixedDelayString = "${sign.compensation.interval-ms:30000}")
    public void retryPending() {
        if (!enabled) {
            return;
        }
        try {
            signCompensationService.retryPending();
        } catch (Exception e) {
            // 单轮异常不影响下一轮；异常行下次扫描继续（租约未更新时仍可被领取）
            log.error("[签收补偿] 补偿任务本轮执行异常", e);
        }
    }
}
