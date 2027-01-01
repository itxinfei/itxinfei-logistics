package com.itxinfei.logistics.task;

import com.itxinfei.logistics.service.kpi.IOpsKpiDayService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 运营度量日快照聚合 Job（批 0 · 0.1 埋点）。
 *
 * <p>每日一次（cron 在 xxl-job-admin 控制台按 JobHandler {@code opsKpiDayAggregateTask} 配置），
 * 默认补算<b>昨天</b>；需要重算历史日期时在控制台填参数 {@code yyyy-MM-dd}。</p>
 *
 * <p>幂等：聚合是覆盖式（先删该日该指标旧行再插本轮结果），同一天重跑不产生重复行，
 * 也不会残留过期值。多租户一次性 GROUP BY 出全部租户，无需遍历 sys_tenant。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class OpsKpiDayAggregateTask {

    private final IOpsKpiDayService opsKpiDayService;

    public OpsKpiDayAggregateTask(IOpsKpiDayService opsKpiDayService) {
        this.opsKpiDayService = opsKpiDayService;
    }

    @XxlJob("opsKpiDayAggregateTask")
    public void runJob() {
        String param = XxlJobHelper.getJobParam();
        LocalDate statDate;
        if (param != null && !param.trim().isEmpty()) {
            try {
                statDate = LocalDate.parse(param.trim());
            } catch (Exception e) {
                XxlJobHelper.handleFail("参数格式应为 yyyy-MM-dd，实际: " + param);
                return;
            }
        } else {
            statDate = LocalDate.now().minusDays(1);
        }

        XxlJobHelper.log("[运营度量] 开始聚合 statDate={}", statDate);
        try {
            int rows = opsKpiDayService.aggregate(statDate.toString());
            XxlJobHelper.handleSuccess(String.format("聚合完成 statDate=%s，写入 %d 行", statDate, rows));
        } catch (Exception e) {
            log.error("[运营度量] 聚合失败 statDate={}", statDate, e);
            XxlJobHelper.handleFail("聚合异常: " + e.getMessage());
        }
    }
}
