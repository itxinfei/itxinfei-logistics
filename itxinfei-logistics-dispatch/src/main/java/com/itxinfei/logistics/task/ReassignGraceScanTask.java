package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.service.IReassignHandoverService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 改派宽限到期扫描任务（《85》批 16 · CAP-02 第 9 步）。
 *
 * <p>由司机离岗触发：work 侧在挂起时写 {@code grace_until = now + 30min}；本任务定时把
 * 已到期且未返岗的任务捞出来，逐单登记调度异常单交人工处理（见
 * {@link IReassignHandoverService#handoverOverdue}）。</p>
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code reassignGraceScanTask} 配置
 * （建议每 5 分钟，执行器组用既有的 xinfei-dispatch，不新增执行器）；
 * 任务参数可填 {@code limit=200} 覆盖单次上限，留空按 work 侧默认 500。</p>
 *
 * <p>失败语义：扫描入口异常一律 handleFail，让控制台红色告警——「到期未返岗的任务
 * 没人被通知」必须可见。单个任务处理失败已在服务层隔离并保留宽限，不影响本轮其余任务。</p>
 */
@Slf4j
@Component
public class ReassignGraceScanTask {

    private static final Pattern LIMIT_PATTERN = Pattern.compile("limit\\s*=\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private IReassignHandoverService reassignHandoverService;

    @XxlJob("reassignGraceScanTask")
    public void scan() {
        if (!TenantJobSupport.canRun("reassignGraceScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            Integer limit = parseLimit(XxlJobHelper.getJobParam());
            int ok = reassignHandoverService.handoverOverdue(limit);
            String summary = "改派宽限扫描完成，转人工 " + ok + " 个任务"
                    + (limit == null ? "" : "（上限 " + limit + "）");
            log.warn("[改派宽限] {}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[改派宽限] 扫描任务异常", e);
            XxlJobHelper.handleFail("改派宽限扫描异常：" + e.getMessage());
        }
    }

    /**
     * 从任务参数里取单次上限（形如 {@code limit=200}）；非法或缺失返回 null 走默认。
     */
    private Integer parseLimit(String jobParam) {
        if (jobParam == null || jobParam.isBlank()) {
            return null;
        }
        Matcher matcher = LIMIT_PATTERN.matcher(jobParam.trim());
        if (!matcher.find()) {
            return null;
        }
        try {
            int value = Integer.parseInt(matcher.group(1));
            return value > 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
