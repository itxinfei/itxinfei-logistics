package com.itxinfei.logistics.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.event.RouteRecalcRequiredEvent;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import com.itxinfei.logistics.utils.RoadConditionEvaluator;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * T3 路网/拥堵触发扫描（《113》§SPEC-2.1 T3，xxl-job handler {@code routeConditionScanTask}）。
 *
 * <p><b>干什么</b>：定时扫在途排线，用起终点机构坐标向百度取一次实时驾车路线，
 * 按 {@link RoadConditionEvaluator} 判定「拥堵达阈值 / 存在交通事件」，命中就触发一次重算评估
 * （原因码 {@link RouteRecalcRequiredEvent#REASON_ROAD_CONDITION}），之后完全走既有闭环：
 * 频控 → 候选直达线路评分 → 达阈值写待确认建议 → 调度确认或超时自动生效。</p>
 *
 * <p><b>为什么是扫描而不是事件驱动</b>：T1 偏航、T2 时间窗口都能由既有数据推导；
 * 「前面封路了」只有地图厂商知道，必须主动问一次。触发链路是「先判路况、再决定重算」，
 * 顺序不能倒——重算完再看堵就晚了。</p>
 *
 * <p><b>与「避堵绕行」的差别（口径边界）</b>：本任务只负责「发现路况变差」，不产出绕行轨迹。
 * 改线口径仍是干线口径 A：同一对起终点机构下重选一条更优直达线路，由既有阈值决定换不换。
 * 项目里干线路线存的是机构到机构的 {@code base_transport_line}，没有可裁剪的几何轨迹。</p>
 *
 * <p><b>总开关</b>：{@code itxinfei-logistics.route-recalc.road-condition-enabled}（默认 false）。
 * 默认关的原因：百度 directionlite v1 是否返回路况字段需联网实测，未确认前不应让 Job 空转并消耗 AK 额度。
 * 打开前请先按《113》§0.3 的实测结论确认字段真实可得。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds）：<pre>tenantIds=1,2</pre>
 * 解析复用 {@link RouteProgressMonitor#parseTenantIds(String)}（同族任务同一份拼写，避免两套口径）。
 *
 * <p><b>Cron 配置</b>：执行器组沿用 xinfei-dispatch，建议每 15~30 分钟一次。
 * 重复执行安全：本地按排线维度的检查间隔去重 + {@code @RouteRecalcRateLimit} 频控双层保护。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class RouteConditionScanTask {

    /** 坐标缓存存活期：网点坐标极少变化，30 分钟足够一轮扫描复用 */
    private static final long ORG_COORD_CACHE_MS = 30 * 60 * 1000L;

    /** 无坐标/坐标非法时的占位（避免与真实坐标混淆） */
    private static final String EMPTY_COORD = "";

    @Autowired
    private IRoutePlanService routePlanService;

    /**
     * 经接口注入以走 Spring 代理：写成 {@code this} 自调用会绕过 {@code @RouteRecalcRateLimit} 切面，频控失效。
     */
    @Autowired
    private IRouteRecalculationService routeRecalculationService;

    /** 实时路况必须直连百度（BaiduGeoClient 本层有意不缓存，缓存会把拥堵固化成旧路线） */
    @Autowired
    @Qualifier("baiduGeoClient")
    private GeoClient geoClient;

    /** 组织域 Feign（sys_org 坐标按 BD09 存，见 netty CoordTransform 同口径） */
    @Autowired
    private OrgFeign orgFeign;

    @Value("${itxinfei-logistics.route-recalc.road-condition-enabled:false}")
    private boolean enabled;

    /** 拥堵阈值（1~4），见 {@link RoadConditionEvaluator} */
    @Value("${itxinfei-logistics.route-recalc.road-condition-congested-level:3}")
    private int congestedLevel;

    /** 同一条排线的最小检查间隔（分钟）：未到点直接跳过，省 AK 额度 */
    @Value("${itxinfei-logistics.route-recalc.road-condition-check-interval-minutes:15}")
    private long checkIntervalMinutes;

    /** 单租户单次扫描上限，防止历史脏数据一次拖垮任务 */
    @Value("${itxinfei-logistics.route-recalc.road-condition-scan-limit:200}")
    private int scanLimit;

    /** 排线上次检查时刻（进程内去重；重启后清空，属可接受的重复检查） */
    private final Map<Long, Long> lastCheckedAt = new ConcurrentHashMap<>();

    /** 机构坐标缓存（BD09 "lng,lat"），避免每条排线都打两次 auth */
    private final Map<Long, String> orgCoordCache = new ConcurrentHashMap<>();

    @XxlJob("routeConditionScanTask")
    public void runJob() {
        if (!enabled) {
            XxlJobHelper.handleSuccess("T3 路网/拥堵监控未启用（itxinfei-logistics.route-recalc.road-condition-enabled=false）");
            return;
        }
        if (!TenantJobSupport.canRun("routeConditionScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = RouteProgressMonitor.parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[T3路况] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        int scanned = 0;
        int triggered = 0;
        int skipped = 0;
        int noData = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                ScanResult result = scanTenant(tenantId);
                scanned += result.scanned;
                triggered += result.triggered;
                skipped += result.skipped;
                noData += result.noData;
            } catch (Exception e) {
                failed++;
                log.error("[T3路况] 租户{}扫描异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = String.format("在途排线=%d，命中触发=%d，未到检查间隔=%d，无路线/坐标=%d，异常=%d（拥堵阈值 %d）",
                scanned, triggered, skipped, noData, failed, congestedLevel);
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[T3路况] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        log.info("[T3路况] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 单租户扫描：逐条取实时路况并判定，命中即触发一次重算评估。
     * 单条失败不影响其余排线。
     */
    private ScanResult scanTenant(Long tenantId) {
        List<RoutePlanEntity> plans = routePlanService.list(new LambdaQueryWrapper<RoutePlanEntity>()
                .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                .isNotNull(RoutePlanEntity::getStartOrgId)
                .isNotNull(RoutePlanEntity::getEndOrgId)
                .orderByAsc(RoutePlanEntity::getAssignTime)
                .last("limit " + Math.max(1, scanLimit)));
        if (plans == null || plans.isEmpty()) {
            return new ScanResult(0, 0, 0, 0);
        }

        int triggered = 0;
        int skipped = 0;
        int noData = 0;
        long now = System.currentTimeMillis();
        for (RoutePlanEntity plan : plans) {
            if (plan.getStartOrgId().equals(plan.getEndOrgId())) {
                skipped++;
                continue;
            }
            if (!dueForCheck(plan.getId(), now)) {
                skipped++;
                continue;
            }
            String origin = orgCoord(plan.getStartOrgId());
            String destination = orgCoord(plan.getEndOrgId());
            if (origin.isEmpty() || destination.isEmpty()) {
                noData++;
                lastCheckedAt.put(plan.getId(), now);
                continue;
            }
            // sys_org 是 BD09，GeoClient 入参契约是 WGS84，必须先转一次
            String wgsOrigin = BaiduGeoClient.bd09ToWgs84(origin);
            String wgsDestination = BaiduGeoClient.bd09ToWgs84(destination);
            if (wgsOrigin == null || wgsDestination == null) {
                noData++;
                lastCheckedAt.put(plan.getId(), now);
                continue;
            }
            DrivingRoute route;
            try {
                route = geoClient.drivingRoute(wgsOrigin, wgsDestination, null);
            } catch (Exception e) {
                noData++;
                log.warn("[T3路况] 取路线失败 planId={}, {} -> {}: {}",
                        plan.getId(), plan.getStartOrgId(), plan.getEndOrgId(), e.getMessage());
                lastCheckedAt.put(plan.getId(), now);
                continue;
            }
            lastCheckedAt.put(plan.getId(), now);
            RoadConditionEvaluator.Verdict verdict = RoadConditionEvaluator.evaluate(route, congestedLevel);
            if (!verdict.triggered()) {
                log.debug("[T3路况] 不触发 planId={}, lineId={}, {}", plan.getId(), plan.getLineId(), verdict.message());
                continue;
            }
            try {
                routeRecalculationService.recalculatePlan(plan, RouteRecalcRequiredEvent.REASON_ROAD_CONDITION);
                triggered++;
                log.info("[T3路况] 命中并触发重算: planId={}, lineId={}, start={}, end={}, 依据={}",
                        plan.getId(), plan.getLineId(), plan.getStartOrgId(), plan.getEndOrgId(), verdict.message());
            } catch (Exception e) {
                // 频控丢弃属正常路径（@RouteRecalcRateLimit 已记 RATE_LIMITED），不计异常
                log.warn("[T3路况] 触发重算失败 planId={}: {}", plan.getId(), e.getMessage());
            }
        }
        return new ScanResult(plans.size(), triggered, skipped, noData);
    }

    /**
     * 是否到了该排线的检查时点：首次必查，之后按 {@code checkIntervalMinutes} 去重。
     */
    private boolean dueForCheck(Long planId, long now) {
        Long last = lastCheckedAt.get(planId);
        return last == null || now - last >= checkIntervalMinutes * 60_000L;
    }

    /**
     * 取机构坐标（BD09，带进程内缓存）；取不到返回空串。
     */
    private String orgCoord(Long orgId) {
        String cached = orgCoordCache.get(orgId);
        if (cached != null) {
            return cached;
        }
        try {
            OrgDTO org = orgFeign.get(orgId);
            String coord = EMPTY_COORD;
            if (org != null && isNotBlank(org.getLongitude()) && isNotBlank(org.getLatitude())) {
                coord = org.getLongitude().trim() + "," + org.getLatitude().trim();
                orgCoordCache.put(orgId, coord);
            }
            return coord;
        } catch (Exception e) {
            log.warn("[T3路况] 反查机构坐标失败 orgId={}: {}", orgId, e.getMessage());
            return EMPTY_COORD;
        }
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** 单租户扫描累计计数。 */
    private static final class ScanResult {
        final int scanned;
        final int triggered;
        final int skipped;
        final int noData;

        ScanResult(int scanned, int triggered, int skipped, int noData) {
            this.scanned = scanned;
            this.triggered = triggered;
            this.skipped = skipped;
            this.noData = noData;
        }
    }
}
