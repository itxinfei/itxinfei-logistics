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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * @author itxinfei（心飞为你飞）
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

    /**
     * 告警类别 → 节点短码。
     *
     * <p>幂等节点是 {@code node}（varchar(32)），格式「短码-yyyyMMdd」；
     * 直接用长类别名会超长（{@code SIGN_COMPENSATION_FAILED-20261231} = 33 字符，
     * 2026-12-31 实测插入报 {@code Data too long for column 'node'}，整条告警静默丢失）。</p>
     */
    private static final Map<String, String> NODE_CODES = Map.of(
            "MQ_NO_CONSUMER", "MQNC",
            "MQ_BACKLOG", "MQBK",
            "MQ_PROBE_FAILED", "MQPF",
            "OUTBOX_FAILED", "OBF",
            "OUTBOX_STUCK", "OBS",
            "SIGN_COMPENSATION_FAILED", "SCF",
            "DB_PROBE_FAILED", "DBPF",
            "DISK_USAGE", "DSK");
    /** 站内信类别：系统消息（NotifyService.TYPE_SYSTEM） */
    private static final int NOTICE_TYPE_SYSTEM = 3;
    /** 站内信标题上限（sys_notify_record.title varchar(100)） */
    private static final int MAX_TITLE = 90;
    /** 站内信正文上限（sys_notify_record.content varchar(500)） */
    private static final int MAX_CONTENT = 480;
    /** 站内信节点上限（sys_notify_record.node varchar(32)，还要拼 "-yyyyMMdd"） */
    private static final int MAX_NODE_CODE = 20;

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

    /** 按类别聚合后推站内信；投递异常只记日志，不影响扫描结果 */
    private void notifyAlerts(long tenantId, List<OpsAlert> alerts) {
        String roleCodes = properties.getAlertRoleCodes();
        if (roleCodes == null || roleCodes.isBlank()) {
            log.warn("[运维告警] 未配置告警角色，仅记日志不推站内信");
            return;
        }
        long bizId = Long.parseLong(LocalDate.now().format(DAY));
        // 幂等键是「类别 + 日期」，同类多条必须合并成一条，否则第二条起会被去重丢弃
        // （2026-12-31 实测：两个队列同属 MQ_NO_CONSUMER，第二条投递返回 0 条）
        for (MergedNotice notice : mergeByCategory(alerts)) {
            String node = nodeKey(notice.category()) + "-" + LocalDate.now().format(DAY);
            for (String raw : roleCodes.split(",")) {
                String roleCode = raw.trim();
                if (roleCode.isEmpty()) {
                    continue;
                }
                try {
                    Integer n = notifyFeign.pushToRole(roleCode, NOTICE_TYPE_SYSTEM, NOTICE_BUSINESS_TYPE,
                            bizId, node, notice.title(), notice.content(), Boolean.FALSE);
                    if (n == null || n <= 0) {
                        log.info("[运维告警] 站内信未新增投递（当日已投递过或 auth 降级）tenantId={} category={} roleCode={}",
                                tenantId, notice.category(), roleCode);
                    } else {
                        log.info("[运维告警] 站内信投递 tenantId={} category={} roleCode={} 条数={}",
                                tenantId, notice.category(), roleCode, n);
                    }
                } catch (Exception e) {
                    log.warn("[运维告警] 站内信投递异常 roleCode={}，不影响扫描结果", roleCode, e);
                }
            }
        }
    }

    /**
     * 告警类别 → 幂等节点短码（未知类别截断到 {@link #MAX_NODE_CODE}，保证拼日期后不超列宽）。
     *
     * @param category 告警类别
     * @return 短码
     */
    static String nodeKey(String category) {
        String code = NODE_CODES.getOrDefault(category, category);
        return truncate(code, MAX_NODE_CODE);
    }

    /**
     * 把同一类别的多条告警合并成一条站内信（保持首次出现顺序）。
     *
     * <p>标题超长截断（表字段 varchar(100)），正文超长截断（varchar(500)），避免插入失败。</p>
     *
     * @param alerts 扫描命中的告警
     * @return 按类别合并后的通知内容
     */
    static List<MergedNotice> mergeByCategory(List<OpsAlert> alerts) {
        Map<String, List<OpsAlert>> grouped = new LinkedHashMap<>();
        for (OpsAlert alert : alerts) {
            grouped.computeIfAbsent(alert.category(), k -> new ArrayList<>()).add(alert);
        }
        List<MergedNotice> merged = new ArrayList<>(grouped.size());
        for (Map.Entry<String, List<OpsAlert>> entry : grouped.entrySet()) {
            List<OpsAlert> items = entry.getValue();
            String title = items.get(0).title();
            if (items.size() > 1) {
                title = title + "（含 " + items.size() + " 项）";
            }
            StringBuilder content = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    content.append('\n');
                }
                content.append(items.get(i).content());
            }
            merged.add(new MergedNotice(entry.getKey(), truncate(title, MAX_TITLE), truncate(content.toString(), MAX_CONTENT)));
        }
        return merged;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    /** 按类别合并后的站内信内容 */
    record MergedNotice(String category, String title, String content) {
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
