package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletStockRetryFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 网点库存待发箱补偿任务（K1，《107》§SPEC-3.3）。
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code outletStockOutboxRetryTask} 配置
 * （建议每 1~5 分钟一次，执行器组用既有的 xinfei-dispatch，不新增执行器）。
 * 真正的扫描与投递在 itxinfei-logistics-oms（{@code /outlet-stock/internal/retry}）。</p>
 *
 * <p>失败语义：Feign 降级或 oms 返回非 0 一律 handleFail，让控制台红色告警——
 * 「订单已推进但库存没跟上」必须可见，不能静默。</p>
 */
@Slf4j
@Component
public class OutletStockOutboxRetryTask {

    @Autowired
    private OutletStockRetryFeign outletStockRetryFeign;

    @XxlJob("outletStockOutboxRetryTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("outletStockOutboxRetryTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Result result = outletStockRetryFeign.retry();
            if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                String msg = result == null ? "无返回" : String.valueOf(result.get("msg"));
                log.error("[库存补偿] 投递失败：{}", msg);
                XxlJobHelper.handleFail("库存补偿投递失败：" + msg);
                return;
            }
            Object data = result.get("data");
            String summary = data == null ? "无统计" : String.valueOf(data);
            log.warn("[库存补偿] 本轮完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[库存补偿] 任务异常", e);
            XxlJobHelper.handleFail("库存补偿任务异常：" + e.getMessage());
        }
    }
}
