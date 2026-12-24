package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SettlementRetryFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 签收结算待发箱补偿任务（B-1，2026-12-24）。
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code settlementOutboxRetryTask} 配置
 * （建议每 1~5 分钟一次，执行器组用既有的 xinfei-dispatch，不新增执行器）。
 * 真正的扫描与重试在 itxinfei-logistics-oms（{@code /settlement/internal/retry}）。</p>
 *
 * <p>失败语义：Feign 降级或 oms 返回非 0 一律 handleFail，让控制台红色告警——
 * 「已签收但没有应收结算单」必须可见，不能静默。</p>
 */
@Slf4j
@Component
public class SettlementOutboxRetryTask {

    @Autowired
    private SettlementRetryFeign settlementRetryFeign;

    @XxlJob("settlementOutboxRetryTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("settlementOutboxRetryTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Result result = settlementRetryFeign.retry();
            if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                String msg = result == null ? "无返回" : String.valueOf(result.get("msg"));
                log.error("[结算补偿] 投递失败：{}", msg);
                XxlJobHelper.handleFail("结算补偿投递失败：" + msg);
                return;
            }
            Object data = result.get("data");
            String summary = data == null ? "无统计" : String.valueOf(data);
            // 有待办说明存在未结清的签收，warn 留痕；控制台成功日志同步可见
            log.warn("[结算补偿] 本轮完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[结算补偿] 任务异常", e);
            XxlJobHelper.handleFail("结算补偿任务异常：" + e.getMessage());
        }
    }
}
