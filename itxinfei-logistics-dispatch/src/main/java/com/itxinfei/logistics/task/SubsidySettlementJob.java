package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SubsidySettlementFeign;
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
 * 补贴月结任务（111《111》§SPEC-3.2；xxl-job handler {@code subsidySettlementJob}，执行器 xinfei-dispatch）。
 *
 * <p>为什么在 dispatch 而不是 work：XXL-Job 执行器只在 dispatch 注册（work 未接入 xxl-job），
 * 与既有 {@code outletReminderJob}/{@code reassignGraceScanTask} 同一口径，本任务经 Feign 调 work。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，可多租户逗号分隔）：
 * <pre>tenantIds=1&amp;month=2026-11</pre>
 * month 留空=上一自然月。缺 tenantIds 直接 handleFail —— 系统任务线程没有请求头，
 * 多租户拦截器解析不出租户会回落 0，带着租户 0 扫全库写全库是明确禁止的
 * （见 {@link TenantJobSupport}），宁可让控制台红色告警。</p>
 *
 * <p>逐租户绑定 {@link TenantContextHolder} 后调用，Feign 出站拦截器会把 tenantId 透传到
 * web-manager 再到 work；每个租户结束都在 finally 清理，避免线程复用串租户。
 * 任一租户失败即 handleFail（部分失败必须可见，不能静默成功）。</p>
 *
 * @author itxinfei
 * @since 2026-12-29
 */
@Slf4j
@Component
public class SubsidySettlementJob {

    private static final Pattern TENANT_IDS_PATTERN =
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH_PATTERN =
            Pattern.compile("(?:^|&)month\\s*=\\s*(\\d{4}-\\d{2})(?:&|$)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private SubsidySettlementFeign subsidySettlementFeign;

    @XxlJob("subsidySettlementJob")
    public void runJob() {
        if (!TenantJobSupport.canRun("subsidySettlementJob")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[补贴月结] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1&month=2026-11）");
            return;
        }
        String month = parseMonth(param);

        int success = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                Result r = subsidySettlementFeign.calculate(month);
                if (r != null && Integer.valueOf(0).equals(r.get("code"))) {
                    Object data = r.get("data");
                    log.warn("[补贴月结] 租户{}完成: {}", tenantId, data);
                    success++;
                } else {
                    String msg = r == null ? "无响应" : String.valueOf(r.get("msg"));
                    failures.add("租户" + tenantId + ":" + msg);
                }
            } catch (Exception e) {
                log.error("[补贴月结] 租户{}执行异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "补贴月结完成：成功 " + success + "/" + tenantIds.size()
                + " 租户，账期 " + (month == null ? "上月" : month);
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[补贴月结] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.warn("[补贴月结] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 解析 tenantIds（逗号分隔，允许空格）；非法项忽略，全部非法视为缺失。
     */
    private List<Long> parseTenantIds(String jobParam) {
        List<Long> ids = new ArrayList<>();
        if (jobParam == null || jobParam.isBlank()) {
            return ids;
        }
        Matcher matcher = TENANT_IDS_PATTERN.matcher(jobParam.trim());
        if (!matcher.find()) {
            return ids;
        }
        for (String part : matcher.group(1).split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0 && !ids.contains(v)) {
                    ids.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 单个非法项忽略，不阻断其余租户
            }
        }
        return ids;
    }

    /**
     * 解析 month（yyyy-MM）；缺失返回 null，由 work 侧按上一自然月处理。
     */
    private String parseMonth(String jobParam) {
        if (jobParam == null || jobParam.isBlank()) {
            return null;
        }
        Matcher matcher = MONTH_PATTERN.matcher(jobParam.trim());
        return matcher.find() ? matcher.group(1) : null;
    }
}
