package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.service.IReassignHandoverService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 改派宽限到期扫描任务（《85》批 16 · CAP-02 第 9 步）。
 *
 * <p>由司机离岗触发：work 侧在挂起时写 {@code grace_until = now + 30min}；本任务定时把
 * 已到期且未返岗的任务捞出来，逐单登记调度异常单交人工处理（见
 * {@link IReassignHandoverService#handoverOverdue}）。</p>
 *
 * <p>任务参数：<b>tenantIds 必填</b>（逗号分隔，可多租户），另可填 {@code limit=200} 覆盖单次上限，
 * 例如 <pre>tenantIds=1,2
 * limit=200</pre>
 * 缺 tenantIds 直接 handleFail：XXL-Job 系统线程没有请求头，多租户拦截器会回落租户 0，
 * 带租户 0 扫全库是明确禁止的（同 {@code routeProgressMonitorTask}/{@code orderNodeNotifyTask} 口径）。</p>
 *
 * <p>失败语义：扫描入口异常一律 handleFail，让控制台红色告警——「到期未返岗的任务
 * 没人被通知」必须可见。单个任务处理失败已在服务层隔离并保留宽限，不影响本轮其余任务。</p>
 *
 * @author itxinfei（心飞为你飞）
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

        String param = jobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[改派宽限] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        Integer limit = parseLimit(param);
        int handedOver = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            // Feign 拦截器与两侧 MyBatis-Plus 多租户拦截器都从 TenantContextHolder 取租户；
            // Job 线程没有请求头，必须逐租户显式设置，否则回落 0 → 扫不到任何真实数据。
            TenantContextHolder.setTenantId(tenantId);
            try {
                handedOver += reassignHandoverService.handoverOverdue(limit);
            } catch (Exception e) {
                log.error("[改派宽限] 租户{}扫描异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "改派宽限扫描完成，转人工 " + handedOver + " 个任务"
                + (limit == null ? "" : "（上限 " + limit + "）");
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[改派宽限] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.warn("[改派宽限] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 读任务参数：单独抽方法便于单测覆写注入，避免测试依赖 {@code XxlJobHelper} 运行时。
     */
    String jobParam() {
        return XxlJobHelper.getJobParam();
    }

    /**
     * 解析 tenantIds：统一走 {@link TenantJobSupport#parseTenantIds(String)}（多租户任务唯一口径）。
     */
    static List<Long> parseTenantIds(String jobParam) {
        return TenantJobSupport.parseTenantIds(jobParam);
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
