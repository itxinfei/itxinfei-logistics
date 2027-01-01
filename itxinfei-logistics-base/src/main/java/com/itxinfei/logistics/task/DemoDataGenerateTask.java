package com.itxinfei.logistics.task;

import com.itxinfei.logistics.service.support.DemoDataGenerator;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 演示数据每日生成 Job。
 *
 * <p>每日一次（cron 在 xxl-job-admin 控制台按 JobHandler {@code demoDataGenerateTask} 配置，建议 08:05），
 * 按天补齐后台各业务页所需的演示数据；当天已达目标条数时自动跳过，可重复手动执行。</p>
 *
 * <p>总开关 {@code itxinfei-logistics.demo-data.enabled} 默认关闭：生产库即使误建任务也不会写入数据。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@Slf4j
@Component
public class DemoDataGenerateTask {

    @Value("${itxinfei-logistics.demo-data.enabled:false}")
    private boolean enabled;

    @Value("${itxinfei-logistics.demo-data.daily-count:20}")
    private int dailyCount;

    @Value("${itxinfei-logistics.demo-data.tenant-id:1}")
    private long tenantId;

    @Value("${itxinfei-logistics.demo-data.keep-days:7}")
    private int keepDays;

    private final DemoDataGenerator demoDataGenerator;

    public DemoDataGenerateTask(DemoDataGenerator demoDataGenerator) {
        this.demoDataGenerator = demoDataGenerator;
    }

    @XxlJob("demoDataGenerateTask")
    public void runJob() {
        // 任务参数可覆盖配置，写法：enabled=1&count=20&tenantId=1&keepDays=7（也可只写 count=30）
        Map<String, String> param = parseJobParam(XxlJobHelper.getJobParam());
        boolean forceOn = "1".equals(param.get("enabled")) || "true".equalsIgnoreCase(param.getOrDefault("enabled", ""));
        if (!enabled && !forceOn) {
            XxlJobHelper.handleSuccess("演示数据开关关闭（itxinfei-logistics.demo-data.enabled=false 且任务参数未置 enabled=1），跳过本轮");
            return;
        }
        long targetTenantId = param.containsKey("tenantId") ? Long.parseLong(param.get("tenantId")) : tenantId;
        int target = param.containsKey("count") ? Integer.parseInt(param.get("count")) : dailyCount;
        int targetKeepDays = param.containsKey("keepDays") ? Integer.parseInt(param.get("keepDays")) : keepDays;
        XxlJobHelper.log("[演示数据] 开始生成，租户={} 目标={} 条，保留最近 {} 天", targetTenantId, target, targetKeepDays);
        try {
            int created = demoDataGenerator.generate(targetTenantId, target, targetKeepDays);
            String msg = created == 0
                    ? "当天数据已达标，无需生成"
                    : "本次新增 " + created + " 条订单及关联数据";
            XxlJobHelper.handleSuccess(msg);
        } catch (Exception e) {
            log.error("[演示数据] 生成失败", e);
            XxlJobHelper.handleFail("生成失败: " + e.getMessage());
        }
    }

    /** 解析 a=1&b=2 形式的任务参数，空值/脏值忽略 */
    private Map<String, String> parseJobParam(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isBlank()) {
            return map;
        }
        for (String pair : raw.trim().split("[&,;]")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            map.put(pair.substring(0, idx).trim(), pair.substring(idx + 1).trim());
        }
        return map;
    }
}
