package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.DTO.ScheduleJobDTO;
import com.itxinfei.logistics.entity.ScheduleExceptionOrder;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.IScheduleJobService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 异常调度订单定时重试任务（2026-10-10 调度改造：由自研 @Scheduled 改为 XXL-Job 驱动）。
 *
 * <p>调度触发迁至 xxl-job-admin 控制台「心飞调度中心」分组的
 * 「调度异常单重试」任务（Cron 每 10 分钟，与原默认值一致）；
 * 本类只保留业务逻辑，执行开关/频率改由控制台管理（启停任务即开关）。</p>
 */
@Slf4j
@Component
public class ScheduleExceptionRetryTask {

    @Autowired
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Autowired
    private IScheduleJobService scheduleJobService;

    /**
     * 定时重试：Cron 由 xxl-job-admin 控制台任务配置驱动（默认每 10 分钟）
     *
     * <p>只对存在待处理异常订单的机构触发重新调度；机构未配置调度任务时跳过。
     * 调度成功后订单不再进入 ERROR 分组，异常登记由下次登记逻辑自然收敛。</p>
     *
     * <p>任务参数：<b>tenantIds 必填</b>（逗号分隔，可多租户），例如 {@code tenantIds=1,2}。
     * 缺参直接 handleFail——{@code disp_exception_order} 受多租户拦截器约束，
     * Job 线程无请求头会回落租户 0，带 0 扫全库是禁止的（同 reassignGraceScanTask 口径）。</p>
     */
    @XxlJob("scheduleExceptionRetryTask")
    public void retryPendingExceptions() {
        if (!TenantJobSupport.canRun("scheduleExceptionRetryTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = jobParam();
        List<Long> tenantIds = TenantJobSupport.parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[异常调度重试] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        int total = 0;
        int ok = 0;
        int skip = 0;
        int fail = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            // 逐租户绑定后再取待处理单与触发重试：listPending 走 LambdaQueryWrapper，
            // 插件按线程租户追加条件，不显式设置会恒扫 tenant_id=0（本轮实测 9 行全为 1）。
            TenantContextHolder.setTenantId(tenantId);
            try {
                List<ScheduleExceptionOrder> pending = scheduleExceptionOrderService.listPending();
                if (pending.isEmpty()) {
                    continue;
                }
                // 按机构去重，避免同一机构重复触发
                List<Long> agencyIds = pending.stream()
                    .map(ScheduleExceptionOrder::getOrgId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList());
                log.info("[异常调度重试] 租户{} 待处理异常订单 {} 条，涉及机构 {} 个", tenantId, pending.size(), agencyIds.size());
                total += pending.size();
                for (Long agencyId : agencyIds) {
                    try {
                        ScheduleJobDTO scheduleJob = scheduleJobService.getByOrgId(agencyId);
                        if (scheduleJob == null || scheduleJob.getId() == null) {
                            log.warn("[异常调度重试] 机构[{}]未配置调度任务，跳过重试", agencyId);
                            skip++;
                            continue;
                        }
                        scheduleJobService.run(new Long[]{scheduleJob.getId()});
                        log.info("[异常调度重试] 机构[{}]重新调度已触发", agencyId);
                        ok++;
                    } catch (Exception e) {
                        log.error("[异常调度重试] 机构[{}]重试触发失败", agencyId, e);
                        fail++;
                    }
                }
            } catch (Exception e) {
                log.error("[异常调度重试] 租户{}扫描异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "异常订单 " + total + " 条：触发成功 " + ok + "，跳过 " + skip + "，失败 " + fail
                + "（租户 " + tenantIds + "）";
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[异常调度重试] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.warn("[异常调度重试] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /** 读任务参数：单独抽方法便于单测覆写注入，避免测试依赖 XxlJobHelper 运行时。 */
    String jobParam() {
        return XxlJobHelper.getJobParam();
    }
}
