package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.courier.CourierProviderFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 快递渠道配额监控任务（111《111》§SPEC-2.3；xxl-job handler {@code courierQuotaScanJob}，每 10 分钟）。
 *
 * <p>扫描与自动停用在 base 侧（{@code CourierQuotaScanService}），本任务只负责：按租户绑定上下文 →
 * 调 Feign → 把告警推站内信。表在 base 域，所以别把扫描逻辑搬到 dispatch。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，可多租户逗号分隔）：<pre>tenantIds=1,2</pre>
 * 缺 tenantIds 直接 handleFail：系统任务线程没有请求头，多租户拦截器会回落租户 0，
 * 带租户 0 扫全库是明确禁止的（见 {@link TenantJobSupport}）。</p>
 *
 * <p><b>告警幂等</b>：node = 渠道code + "-" + 级别 + "-" + 日期，businessId = 日期（yyyyMMdd）。
 * 同一渠道同一级别一天只提醒一次，10 分钟一轮不会把管理员刷屏；跨天重新提醒。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class CourierQuotaScanJob {

    private static final Pattern TENANT_IDS_PATTERN =
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\-]+)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 站内信业务类型（幂等键之一） */
    private static final String NOTICE_BUSINESS_TYPE = "COURIER_QUOTA";
    /** 站内信类别：系统消息（NotifyService.TYPE_SYSTEM） */
    private static final int NOTICE_TYPE_SYSTEM = 3;

    @Autowired
    private CourierProviderFeign courierProviderFeign;

    @Autowired
    private NotifyFeign notifyFeign;

    /** 告警接收角色（逗号分隔；角色下无人时 auth 侧回退 ADMIN） */
    @Value("${xinfei.courier.quota.alert-role-codes:ADMIN}")
    private String alertRoleCodes;

    @XxlJob("courierQuotaScanJob")
    public void runJob() {
        if (!TenantJobSupport.canRun("courierQuotaScanJob")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[快递渠道配额] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        int scannedTotal = 0;
        int disabledTotal = 0;
        int alertTotal = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                QuotaScanResult r = courierProviderFeign.quotaScan();
                if (r == null) {
                    failures.add("租户" + tenantId + ":base 无响应");
                    continue;
                }
                scannedTotal += r.getScanned();
                disabledTotal += r.getDisabled();
                List<QuotaScanResult.QuotaAlert> alerts = r.getAlerts();
                if (alerts != null && !alerts.isEmpty()) {
                    alertTotal += alerts.size();
                    notifyAlerts(tenantId, alerts);
                }
            } catch (Exception e) {
                log.error("[快递渠道配额] 租户{}执行异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "快递渠道配额扫描：扫描 " + scannedTotal + " 个计费渠道，告警 " + alertTotal
                + " 条，自动停用 " + disabledTotal + " 个";
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[快递渠道配额] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.warn("[快递渠道配额] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /** 把单个租户的告警逐条按角色推站内信；投递异常只记日志，不影响扫描结果 */
    private void notifyAlerts(Long tenantId, List<QuotaScanResult.QuotaAlert> alerts) {
        if (alertRoleCodes == null || alertRoleCodes.isBlank()) {
            log.warn("[快递渠道配额] 未配置告警角色，仅记日志不推站内信");
            return;
        }
        long bizId = Long.parseLong(LocalDate.now().format(DAY));
        for (QuotaScanResult.QuotaAlert alert : alerts) {
            String title = "CRITICAL".equals(alert.getSeverity())
                    ? "快递渠道配额已耗尽：" + alert.getName()
                    : "快递渠道配额预警：" + alert.getName();
            StringBuilder content = new StringBuilder()
                    .append("租户：").append(tenantId)
                    .append("；渠道：").append(alert.getCode()).append("（").append(alert.getName()).append("）")
                    .append("；本月用量：").append(alert.getUsed()).append("/").append(alert.getQuota())
                    .append("（").append(alert.getPercent()).append("%）。")
                    .append(alert.getMessage()).append("。");
            if ("CRITICAL".equals(alert.getSeverity())) {
                content.append("该渠道已自动停用，面单会回落到默认渠道；请尽快续购配额或调整路由后重新启用。");
            } else {
                content.append("请关注用量，必要时提前续购或切换渠道。");
            }
            String node = alert.getCode() + "-" + alert.getSeverity() + "-" + LocalDate.now().format(DAY);
            for (String raw : alertRoleCodes.split(",")) {
                String roleCode = raw.trim();
                if (roleCode.isEmpty()) {
                    continue;
                }
                try {
                    Integer n = notifyFeign.pushToRole(roleCode, NOTICE_TYPE_SYSTEM, NOTICE_BUSINESS_TYPE,
                            bizId, node, title, content.toString(), Boolean.FALSE);
                    log.info("[快递渠道配额] 站内信投递 roleCode={} 条数={}", roleCode, n == null ? 0 : n);
                } catch (Exception e) {
                    log.warn("[快递渠道配额] 站内信投递异常 roleCode={}，不影响扫描结果", roleCode, e);
                }
            }
        }
    }

    /** 解析 tenantIds（逗号分隔，允许空格）；非法项忽略，全部非法视为缺失 */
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
}
