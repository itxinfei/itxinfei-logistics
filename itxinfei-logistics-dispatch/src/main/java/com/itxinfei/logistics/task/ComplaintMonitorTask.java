package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ComplaintMonitorFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 客服工单 SLA 分级监控 + 关闭 KPI 补偿任务（C19，《86》§7.3）。
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code complaintMonitorTask} 配置
 * （建议每 5 分钟一次，执行器组用既有的 xinfei-dispatch，不新增执行器）。
 * 真正的扫描与升级在 itxinfei-logistics-oms（{@code /complaint/internal/**}），
 * 且 SLA 升级与 KPI 补偿均幂等，重复扫描不会重复升级或重复计分。</p>
 */
@Slf4j
@Component
public class ComplaintMonitorTask {

    @Autowired
    private ComplaintMonitorFeign complaintMonitorFeign;

    @XxlJob("complaintMonitorTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("complaintMonitorTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Result sla = complaintMonitorFeign.slaMonitor();
            if (sla == null || !Integer.valueOf(0).equals(sla.get("code"))) {
                String msg = sla == null ? "无返回" : String.valueOf(sla.get("msg"));
                log.error("[客服工单SLA] 扫描失败：{}", msg);
                XxlJobHelper.handleFail("客服工单 SLA 扫描失败：" + msg);
                return;
            }
            Result kpi = complaintMonitorFeign.retryKpiOutbox();
            if (kpi == null || !Integer.valueOf(0).equals(kpi.get("code"))) {
                String msg = kpi == null ? "无返回" : String.valueOf(kpi.get("msg"));
                log.error("[客服工单KPI] 补偿失败：{}", msg);
                XxlJobHelper.handleFail("客服工单 KPI 补偿失败：" + msg);
                return;
            }
            String summary = "sla=" + sla.get("data") + ", kpi=" + kpi.get("data");
            log.info("[客服工单监控] 本轮完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[客服工单监控] 任务异常", e);
            XxlJobHelper.handleFail("客服工单监控任务异常：" + e.getMessage());
        }
    }
}
