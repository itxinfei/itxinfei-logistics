package com.itxinfei.logistics.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.event.RouteRecalcRequiredEvent;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import com.itxinfei.logistics.utils.IdConvert;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T2 时间窗口预警扫描（《113》§SPEC-2.1 T2，xxl-job handler {@code routeProgressMonitorTask}）。
 *
 * <p><b>干什么</b>：定时扫「在途排线」（status=已指派且 assign_time 非空），对每条取当前生效线路的预计总时长，
 * 当「已耗时 / 预计总耗时」达到阈值（默认 40%）时，等价于「剩余时间 &lt; (1 - 40%) × 总时长」即剩余不足 60%，
 * 调用路径重算服务触发一次重算建议。命中后仍走既有闭环：先写待调度确认，调度确认或超时自动生效。</p>
 *
 * <p><b>与 T1/T3 的区别</b>：T1 空间偏离由 netty GPS 消费判定（事件驱动）；本任务是纯时间维度的兜底扫描——
 * 车没报偏航但路上明显慢（堵车、装卸、绕路未报）时也该重算。T3 路网变更目前只有常量与开关占位
 * （{@link RouteRecalcRequiredEvent#REASON_ROAD_CONDITION}），阻塞原因见配置项
 * {@code itxinfei-logistics.route-recalc.road-condition-enabled}。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，逗号分隔）：<pre>tenantIds=1,2</pre>
 * 缺 tenantIds 直接 handleFail：XXL-Job 系统线程没有请求头，多租户拦截器会回落租户 0，
 * 带租户 0 扫全库是明确禁止的（见 {@link TenantJobSupport}）。</p>
 *
 * <p><b>Cron 配置</b>：xxl-job-admin 控制台按 JobHandler {@code routeProgressMonitorTask} 配置
 * （执行器组沿用 xinfei-dispatch，建议每 10~15 分钟一次）。重复执行安全：频控（{@code @RouteRecalcRateLimit}）
 * 与既有「同排线待确认覆盖」语义共同保证不会刷屏。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class RouteProgressMonitor {

    private static final Pattern TENANT_IDS_PATTERN =
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\-][0-9,\\-\\s]*)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private IRoutePlanService routePlanService;

    @Autowired
    private TransportLineFeign transportLineFeign;

    /**
     * 经接口注入以走 Spring 代理：若写成 {@code this} 自调用会绕过 {@code @RouteRecalcRateLimit} 切面，频控失效。
     */
    @Autowired
    private IRouteRecalculationService routeRecalculationService;

    @Value("${itxinfei-logistics.route-progress.enabled:true}")
    private boolean enabled;

    /**
     * 进度阈值：已耗时 / 预计总耗时 &ge; 该值即触发（0.40 对应「剩余时间 &lt; 60%」）。
     */
    @Value("${itxinfei-logistics.route-progress.progress-threshold-ratio:0.40}")
    private double progressThresholdRatio;

    /**
     * 单租户单次扫描上限：防止历史脏数据一次性拖垮任务；按 assign_time 升序扫最早出车的。
     */
    @Value("${itxinfei-logistics.route-progress.scan-limit:500}")
    private int scanLimit;

    @XxlJob("routeProgressMonitorTask")
    public void runJob() {
        if (!enabled) {
            XxlJobHelper.handleSuccess("T2 时间窗口监控未启用（itxinfei-logistics.route-progress.enabled=false）");
            return;
        }
        if (!TenantJobSupport.canRun("routeProgressMonitorTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }

        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[T2时间窗口] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        int scanned = 0;
        int triggered = 0;
        int missingEta = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                ScanResult result = scanTenant(tenantId);
                scanned += result.scanned;
                triggered += result.triggered;
                missingEta += result.missingEta;
            } catch (Exception e) {
                failed++;
                log.error("[T2时间窗口] 租户{}扫描异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = String.format("在途排线=%d，触发重算=%d，缺预计时长=%d，异常=%d（进度阈值 %d%%）",
                scanned, triggered, missingEta, failed, Math.round(progressThresholdRatio * 100));
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[T2时间窗口] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.info("[T2时间窗口] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 单租户扫描：在途排线逐条判进度，命中即触发重算。
     * 单条失败不影响其余排线，返回累计计数。
     */
    private ScanResult scanTenant(Long tenantId) {
        List<RoutePlanEntity> plans = routePlanService.list(new LambdaQueryWrapper<RoutePlanEntity>()
                .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                .isNotNull(RoutePlanEntity::getAssignTime)
                .orderByAsc(RoutePlanEntity::getAssignTime)
                .last("limit " + Math.max(1, scanLimit)));
        if (plans == null || plans.isEmpty()) {
            return new ScanResult(0, 0, 0);
        }

        int triggered = 0;
        int missingEta = 0;
        for (RoutePlanEntity plan : plans) {
            if (plan.getLineId() == null || plan.getAssignTime() == null) {
                missingEta++;
                continue;
            }
            TransportLineDto line;
            try {
                line = transportLineFeign.fineById(IdConvert.toStr(plan.getLineId()));
            } catch (Exception e) {
                // 线路域抖动不该让整轮扫描中断，跳过该条继续
                missingEta++;
                log.warn("[T2时间窗口] 反查线路失败 planId={}, lineId={}", plan.getId(), plan.getLineId(), e);
                continue;
            }
            BigDecimal totalMinutes = line == null ? null : line.getEstimatedTime();
            if (totalMinutes == null || totalMinutes.signum() <= 0) {
                missingEta++;
                continue;
            }
            long elapsedMinutes = elapsedMinutes(plan.getAssignTime());
            if (!shouldTrigger(elapsedMinutes, totalMinutes, progressThresholdRatio)) {
                continue;
            }
            try {
                routeRecalculationService.recalculatePlan(plan, RouteRecalcRequiredEvent.REASON_TIME_WINDOW);
                triggered++;
                log.info("[T2时间窗口] 命中并触发重算: planId={}, lineId={}, 已耗时={}min, 预计总时长={}min",
                        plan.getId(), plan.getLineId(), elapsedMinutes, totalMinutes);
            } catch (Exception e) {
                // 触发失败交给下一轮扫描重试；频控丢弃属正常路径，不计异常
                log.warn("[T2时间窗口] 触发重算失败 planId={}", plan.getId(), e);
            }
        }
        return new ScanResult(plans.size(), triggered, missingEta);
    }

    /**
     * 已耗时（分钟）：assign_time 到当前时刻；时钟回拨等异常场景返回负数（由 {@link #shouldTrigger} 判否）。
     */
    private long elapsedMinutes(Date assignTime) {
        return Duration.between(assignTime.toInstant(), Instant.now()).toMinutes();
    }

    /**
     * 触发判定（静态纯函数，供单测直接锁口径）：已耗时 &ge; 预计总耗时 × 阈值。
     * 任一侧缺失或为负都不触发——宁可漏一轮（下一轮还会扫），不能拿脏数据乱改线路。
     *
     * @param elapsedMinutes       已耗时（分钟）
     * @param totalEstimatedMinutes 预计总耗时（分钟），来自 base_transport_line.estimated_time
     * @param thresholdRatio       进度阈值（0~1）
     */
    static boolean shouldTrigger(long elapsedMinutes, BigDecimal totalEstimatedMinutes, double thresholdRatio) {
        if (elapsedMinutes < 0 || totalEstimatedMinutes == null || totalEstimatedMinutes.signum() <= 0) {
            return false;
        }
        if (thresholdRatio <= 0) {
            return true;
        }
        if (thresholdRatio >= 1) {
            return elapsedMinutes >= totalEstimatedMinutes.longValue();
        }
        BigDecimal elapsed = BigDecimal.valueOf(elapsedMinutes);
        BigDecimal threshold = totalEstimatedMinutes.multiply(BigDecimal.valueOf(thresholdRatio));
        return elapsed.compareTo(threshold) >= 0;
    }

    /**
     * 解析 tenantIds（逗号分隔，允许空格）；非法项忽略，全部非法视为缺失。
     */
    static List<Long> parseTenantIds(String jobParam) {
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
     * 单租户扫描累计计数。
     */
    private static final class ScanResult {
        final int scanned;
        final int triggered;
        final int missingEta;

        ScanResult(int scanned, int triggered, int missingEta) {
            this.scanned = scanned;
            this.triggered = triggered;
            this.missingEta = missingEta;
        }
    }
}
