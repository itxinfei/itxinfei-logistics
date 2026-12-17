package com.itxinfei.logistics.task;

import com.itxinfei.logistics.service.ISignConfirmService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 签收补偿重试任务（C2）
 *
 * <p>扫描 work_sign_compensation 中到期待重试的消息，幂等重放三段写。
 * 仅在 {@code sign.compensation.enabled=true} 时装配（见 SignCompensationSchedulingConfig）。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "sign.compensation.enabled", havingValue = "true")
public class SignCompensationRetryTask {

    @Autowired
    private ISignConfirmService signConfirmService;

    /**
     * 固定延迟轮询：单实例部署口径；多实例靠消息行的 next_retry_time + 幂等写收敛，
     * 不会产生错误数据（最多是重复写同一终态）。
     */
    @Scheduled(fixedDelayString = "${sign.compensation.retry-interval-ms:60000}")
    public void retry() {
        try {
            int done = signConfirmService.retryPending();
            if (done > 0) {
                log.info("[签收补偿] 本轮重试完成 {} 条", done);
            }
        } catch (Exception e) {
            // 定时任务不能因为单轮异常停摆
            log.error("[签收补偿] 重试轮询异常", e);
        }
    }
}
