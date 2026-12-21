package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 网点爆仓预警扫描任务（K1，《107》§SPEC-4.1）。
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code outletAlertScanTask} 配置（建议每 10 分钟），
 * 执行器沿用既有 xinfei-dispatch，不新增执行器。真正的扫描、接收人解析与投递在 auth
 * （{@code /internal/outlet/alert-push}），本类只做触发与结果回执，避免在 dispatch 复制网点查询。</p>
 *
 * <p>失败语义：Feign 降级或 auth 返回非 0 一律 handleFail——「本轮没人收到爆仓预警」必须可见，
 * 不能静默（与库存待发箱重投任务同口径）。</p>
 */
@Slf4j
@Component
public class OutletAlertScanTask {

    @Autowired
    private OutletFeign outletFeign;

    @XxlJob("outletAlertScanTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("outletAlertScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Result result = outletFeign.alertPush();
            if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                String msg = result == null ? "无返回" : String.valueOf(result.get("msg"));
                log.error("[爆仓预警] 本轮执行失败：{}", msg);
                XxlJobHelper.handleFail("爆仓预警执行失败：" + msg);
                return;
            }
            Object data = result.get("data");
            String summary = data == null ? "无统计" : String.valueOf(data);
            log.warn("[爆仓预警] 本轮完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[爆仓预警] 任务异常", e);
            XxlJobHelper.handleFail("爆仓预警任务异常：" + e.getMessage());
        }
    }
}
