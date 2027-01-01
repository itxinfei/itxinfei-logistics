package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.service.support.IPdLicenseReminderService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 证照到期提醒扫描 Job（CMP-01）。
 *
 * <p>每日一次（cron 在 xxl-job-admin 控制台按 JobHandler {@code licenseReminderScanTask} 配置）；
 * 阈值来自配置 {@code itxinfei-logistics.license-reminder.threshold-days}，禁硬编码。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Slf4j
@Component
public class LicenseReminderScanTask {

    @Autowired
    private IPdLicenseReminderService licenseReminderService;

    @Value("${itxinfei-logistics.license-reminder.threshold-days:30,15,7}")
    private String thresholdDays;

    @XxlJob("licenseReminderScanTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("licenseReminderScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        List<Integer> thresholds = parseThresholds();
        XxlJobHelper.log("[证照提醒] 开始扫描，阈值={}", thresholds);
        try {
            licenseReminderService.scanAndRemind(thresholds);
            XxlJobHelper.handleSuccess("扫描完成");
        } catch (Exception e) {
            log.error("[证照提醒] 扫描失败", e);
            XxlJobHelper.handleFail("扫描失败: " + e.getMessage());
        }
    }

    /**
     * 解析阈值配置（逗号分隔），容错去空白与非法值。
     */
    private List<Integer> parseThresholds() {
        if (thresholdDays == null || thresholdDays.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(thresholdDays.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return Integer.parseInt(s);
                    } catch (NumberFormatException e) {
                        log.warn("[证照提醒] 非法阈值项已忽略: {}", s);
                        return null;
                    }
                })
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
    }
}
