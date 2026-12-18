package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ClaimEscalationFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 理赔超期升级提醒任务（《79》卡 B ②）
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code claimOverdueEscalationTask} 配置
 * （建议每日 09:00，执行器组用既有的 xinfei-dispatch，不新增执行器）。
 * 真正的扫描与投递在 itxinfei-logistics-oms（{@code /claim/internal/escalate}），
 * 本类只做触发与结果回执，避免在 dispatch 里再造一份理赔查询。</p>
 *
 * <p>失败语义：Feign 降级或 oms 返回非 0 一律 handleFail，
 * 让控制台红色告警——「今天没人收到超期提醒」必须可见，不能静默。</p>
 */
@Slf4j
@Component
public class ClaimOverdueEscalationTask {

    @Autowired
    private ClaimEscalationFeign claimEscalationFeign;

    @XxlJob("claimOverdueEscalationTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("claimOverdueEscalationTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Result result = claimEscalationFeign.escalate();
            if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                String msg = result == null ? "无返回" : String.valueOf(result.get("msg"));
                log.error("[理赔超期] 扫描失败：{}", msg);
                XxlJobHelper.handleFail("理赔超期扫描失败：" + msg);
                return;
            }
            Object data = result.get("data");
            String summary = data == null ? "无统计" : String.valueOf(data);
            log.warn("[理赔超期] 扫描完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[理赔超期] 任务异常", e);
            XxlJobHelper.handleFail("理赔超期任务异常：" + e.getMessage());
        }
    }
}
