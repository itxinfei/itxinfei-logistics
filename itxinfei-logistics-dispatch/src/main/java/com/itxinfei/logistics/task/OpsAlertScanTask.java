package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.ops.OpsAlert;
import com.itxinfei.logistics.DTO.ops.OpsAlertScanResult;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.config.OpsAlertProperties;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.service.OpsAlertScanService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 运维告警扫描任务（MON-03 最小可观测；xxl-job handler {@code opsAlertScanTask}，建议每 30 分钟）。
 *
 * <p>扫描逻辑见 {@link OpsAlertScanService}（MQ 堆积 / 待发箱与补偿失败 / 待发卡住 / 磁盘），
 * 本类只负责：解析 {@code tenantIds} → 逐租户扫描 → 命中告警按角色推站内信 → 回执。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，可多租户逗号分隔）：<pre>tenantIds=1</pre>
 * 系统态调度线程没有请求头，多租户拦截器会回落租户 0，带租户 0 扫全库是明确禁止的
 * （同 {@code courierQuotaScanJob} 口径）。</p>
 *
 * <p><b>告警幂等</b>：businessType 固定 {@code OPS_ALERT}，node = 类别 + "-" + 日期，
 * 同一类告警一天只提醒一次；跨天重新提醒。</p>
 *
 * @author itxinfei
 * @since 2026-12-31
 */
@Slf4j
@Component
public class OpsAlertScanTask {

    private static final Pattern TENANT_IDS_PATTERN =
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\-]+)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 站内信业务类型（幂等键之一） */
    private static final String NOTICE_BUSINESS_TYPE = "OPS_ALERT";
    /** 站内信类别：系统消息（NotifyService.TYPE_SYSTEM） */
    private static final int NOTICE_TYPE_SYSTEM = 3;

    @Autowired
    private OpsAlertScanService opsAlertScanService;

    @Autowired
    private NotifyFeign notifyFeign;

    @Autowired
    private OpsAlertProperties properties;

    @XxlJob("opsAlertScanTask")
    public void runJob() {
        if (!properties.isEnabled()) {
            XxlJobHelper.handleSuccess("运维告警扫描开关关闭（xinfei.ops.alert.enabled=false），跳过本轮");
            return;
        }
        if (!TenantJobSupport.canRun("opsAlertScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[运维告警] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        int queueTotal = 0;
        int diskTotal = 0;
        int alertTotal = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                OpsAlertScanResult result = opsAlertScanService.scan(tenantId);
                queueTotal += result.scannedQueues();
                diskTotal += result.scannedDiskStores();
                List<OpsAlert> alerts = result.alerts();
                if (alerts != null && !alerts.isEmpty()) {
                    alertTotal += alerts.size();
                    notifyAlerts(tenantId, alerts);
                }
            } catch (Exception e) {
                log.error("[运维告警] 租户{}扫描异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "运维告警扫描：队列 " + queueTotal + " 个、磁盘挂载点 " + diskTotal + " 个，命中告警 "
                + alertTotal + " 条";
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[运维告警] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        if (alertTotal > 0) {
            log.warn("[运维告警] {}", summary);
        } else {
            log.info("[运维告警] {}", summary);
        }
        XxlJobHelper.handleSuccess(summary);
    }

    /** 按角色推站内信；投递异常只记日志，不影响扫描结果 */
    private void notifyAlerts(long tenantId, List<OpsAlert> alerts) {
        String roleCodes = properties.getAlertRoleCodes();
        if (roleCodes == null || roleCodes.isBlank()) {
            log.warn("[运维告警] 未配置告警角色，仅记日志不推站内信");
            return;
        }
        long bizId = Long.parseLong(LocalDate.now().format(DAY));
        for (OpsAlert alert : alerts) {
            String node = alert.category() + "-" + LocalDate.now().format(DAY);
            for (String raw : roleCodes.split(",")) {
                String roleCode = raw.trim();
                if (roleCode.isEmpty()) {
                    continue;
                }
                try {
                    Integer n = notifyFeign.pushToRole(roleCode, NOTICE_TYPE_SYSTEM, NOTICE_BUSINESS_TYPE,
                            bizId, node, alert.title(), alert.content(), Boolean.FALSE);
                    log.info("[运维告警] 站内信投递 tenantId={} category={} roleCode={} 条数={}",
                            tenantId, alert.category(), roleCode, n == null ? 0 : n);
                } catch (Exception e) {
                    log.warn("[运维告警] 站内信投递异常 roleCode={}，不影响扫描结果", roleCode, e);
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
