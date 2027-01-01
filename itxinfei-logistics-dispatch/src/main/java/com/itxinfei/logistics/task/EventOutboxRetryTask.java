package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.service.IEventOutboxService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 领域事件待发箱补偿任务（D13）
 *
 * <p>触发由 xxl-job-admin 控制台任务 {@code eventOutboxRetryTask} 驱动（建议 Cron 每 5 分钟）；
 * 只补发「待发送」且已到下次重试时间的事件，单轮上限 50 条，超次数的失败件转人工。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Slf4j
@Component
public class EventOutboxRetryTask {

    @Autowired
    private IEventOutboxService eventOutboxService;

    /**
     * 定时补发：Cron 由 xxl-job-admin 控制台配置（建议每 5 分钟）
     */
    @XxlJob("eventOutboxRetryTask")
    public void retryPending() {
        if (!TenantJobSupport.canRun("eventOutboxRetryTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        int ok;
        try {
            ok = eventOutboxService.retryPending();
        } catch (Exception e) {
            log.error("[事件待发箱] 补偿任务执行异常", e);
            XxlJobHelper.handleFail("补偿执行异常: " + e.getMessage());
            return;
        }
        XxlJobHelper.handleSuccess("待发补偿完成，本次送达 " + ok + " 条");
    }
}