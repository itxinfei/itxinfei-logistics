package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.RecalcResult;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.annotation.RouteRecalcRateLimit;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CacheLineEntity;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.entity.RoutePlanVersionHistoryEntity;
import com.itxinfei.logistics.enums.RouteRecalcStatus;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.event.RouteRecalculatedEvent;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.metrics.RouteRecalcMetrics;
import com.itxinfei.logistics.service.IEventOutboxService;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.service.IRoutePlanVersionHistoryService;
import com.itxinfei.logistics.service.DriverRouteNotifyService;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import com.itxinfei.logistics.utils.IdConvert;
import com.itxinfei.logistics.utils.RouteScoring;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 路径重算服务实现（M3，《113》§SPEC-2/§SPEC-3；口径 A：机构级线路重选＋人工确认闭环）
 *
 * <p>流程：定位在途排线 → {@link RouteRecalcRateLimit} 频控 → 取当前直达线路作基线 →
 * 同起终点机构下取候选直达线路 → 按综合评分选最优 → 达接受阈值才写 {@code pending_*}
 * （待调度确认）→ 确认/超时自动生效。</p>
 *
 * <p>为什么不做几何投影：{@code disp_route_plan}/{@code work_task_transport} 均无轨迹点串列，
 * GPS 偏离只有坐标；本项目「路线」的粒度就是机构到机构的 base_transport_line。</p>
 *
 * <p>幂等与并发：频控由 {@code @RouteRecalcRateLimit} 声明式施加（Redis 计数窗口 + 超限降频，
 * 实现见 {@link RouteRecalcRateLimiter}）；建议写入用 CAS（仅 无/待确认/已驳回 可覆盖），
 * 版本递增用 {@code setSql} 原子完成，避免并发下版本回退。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Service
public class RouteRecalculationServiceImpl implements IRouteRecalculationService {

    /** 启用线路状态（base_transport_line.status=1），与调度规划口径一致 */
    private static final int LINE_STATUS_ENABLED = 1;

    /** 调度手动触发的原因码（写入 pending_reason / recalculate_reason / 版本历史） */
    private static final String REASON_MANUAL = "MANUAL";

    /** 版本历史触发方：系统自动（告警/超时自动生效） */
    private static final String TRIGGERED_BY_SYSTEM = "SYSTEM";

    /** 版本历史触发方：调度手动（手动触发/手动确认） */
    private static final String TRIGGERED_BY_DISPATCHER = "DISPATCHER";

    @Autowired
    private IRoutePlanService routePlanService;

    @Autowired
    private TransportLineFeign transportLineFeign;

    /** 生效后留痕（版本历史 + outbox 事件），失败只降级不阻断生效 */
    @Autowired
    private IRoutePlanVersionHistoryService versionHistoryService;

    /** 生效后通知司机（站内信 + Redis 待推箱），失败只降级不阻断生效 */
    @Autowired
    private DriverRouteNotifyService driverRouteNotifyService;

    /** 事件发布统一走 outbox（D13：不落第二套进程内重试） */
    @Autowired
    private IEventOutboxService eventOutboxService;

    /**
     * 进程内事件出口（双形态口径）：微服务由 web-manager 的 Rabbit 监听器消费 outbox 消息，
     * 本进程事件无人监听、空放；单体版 web-manager 关闭 Rabbit 监听，改由本地
     * {@code @EventListener} 接收本事件直接推 SSE {@code route_updated}，避免 MQ 回环。
     */
    @Autowired
    private ApplicationEventPublisher eventPublisher;

    /** M3 业务指标（R2 埋点）：触发/采纳/拒绝/频控/时长差 */
    @Autowired
    private RouteRecalcMetrics routeRecalcMetrics;

    /** 与 MQ 监听器同款的 Jackson 3 mapper，用于把事件序列化成 outbox payload */
    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    /**
     * 自注入代理：{@code recalculate} / {@code recalculateByPlan} 必须经 Spring 代理调用
     * {@link #recalculatePlan}，否则同类内部 this 调用会绕过 AOP 切面，
     * {@link RouteRecalcRateLimit} 频控在告警 MQ 监听与管理端手动两条路径上都不生效。
     * {@code @Lazy} 用于打破装配期潜在的循环依赖。
     */
    @Autowired
    @Lazy
    private IRouteRecalculationService self;

    /**
     * 接受阈值之距离改善比例：新线路里程 &le; 当前里程 &times; (1 - ratio) 才认为「更优」。
     * 《113》§SPEC-2.3 口径为 20%。
     */
    @Value("${itxinfei-logistics.route-recalc.distance-improve-ratio:0.20}")
    private double distanceImproveRatio;

    /**
     * 接受阈值之耗时改善（分钟）：新线路预计时长 &le; 当前 &minus; 该值 才认为「更优」。
     * 《113》§SPEC-2.3 口径为 10 分钟。
     */
    @Value("${itxinfei-logistics.route-recalc.eta-improve-minutes:10}")
    private int etaImproveMinutes;

    /** 频控参数已收敛到 {@link RouteRecalcRateLimiter}（注解 {@code @RouteRecalcRateLimit} 施加），此处不再重复声明 */

    /** 调度确认窗口（分钟）：超时自动生效 */
    @Value("${itxinfei-logistics.route-recalc.confirm-window-minutes:3}")
    private long confirmWindowMinutes;

    /** 选优口径，与 TaskRoutePlanningServiceImpl#defaultLine 的 ScheduleParams 同名取值；缺省 WEIGHTED（等权） */
    @Value("${itxinfei-logistics.route-recalc.scoring-params:WEIGHTED}")
    private String scoringParams;

    @Override
    public RecalcResult recalculate(Long transportTaskId, Long truckId, String reason, String message) {
        // 定位在途排线：优先按运输任务（告警主键），其次按车辆
        RoutePlanEntity plan = locatePlan(transportTaskId, truckId);
        if (plan == null) {
            log.info("[路径重算] 未关联到在途排线，跳过: taskId={}, truckId={}, reason={}",
                    transportTaskId, truckId, reason);
            routeRecalcMetrics.recordRejected("NO_PLAN");
            return RecalcResult.of(RouteRecalcStatus.NO_PLAN, null,
                    "未找到该任务/车辆对应的在途排线，转人工处理");
        }
        return self.recalculatePlan(plan, reason);
    }

    @Override
    public RecalcResult recalculateByPlan(Long planId, Long operatorId) {
        RoutePlanEntity plan = routePlanService.getById(planId);
        if (plan == null) {
            routeRecalcMetrics.recordRejected("NO_PLAN");
            return RecalcResult.of(RouteRecalcStatus.NO_PLAN, planId, "排线不存在或已删除");
        }
        if (!Objects.equals(plan.getStatus(), RoutePlanEntity.STATUS_ASSIGNED)) {
            routeRecalcMetrics.recordRejected("NOT_ASSIGNED");
            return RecalcResult.of(RouteRecalcStatus.NOT_ASSIGNED, planId,
                    "排线未指派，无法重算（仅已指派排线在途可重算）");
        }
        log.info("[路径重算] 调度手动触发: planId={}, operatorId={}", planId, operatorId);
        return self.recalculatePlan(plan, REASON_MANUAL);
    }

    /**
     * 重算主流程（频控由 {@link RouteRecalcRateLimit} 切面施加）：
     * 校验 → 当前线路作基线 → 同起终点候选 → 评分选优 → 阈值 → 写待确认建议
     */
    @Override
    @RouteRecalcRateLimit
    public RecalcResult recalculatePlan(RoutePlanEntity plan, String reason) {
        routeRecalcMetrics.recordTriggered(reason);
        if (plan.getLineId() == null || plan.getStartOrgId() == null || plan.getEndOrgId() == null) {
            routeRecalcMetrics.recordRejected("INVALID");
            return RecalcResult.of(RouteRecalcStatus.INVALID, plan.getId(),
                    "排线缺少生效线路或起终点机构，无法比较");
        }

        // 当前生效线路作基线
        TransportLineDto current = safeFineById(plan.getLineId());
        if (current == null || current.getDistance() == null || current.getDistance().signum() <= 0) {
            routeRecalcMetrics.recordRejected("INVALID");
            return RecalcResult.of(RouteRecalcStatus.INVALID, plan.getId(),
                    "当前生效线路不存在或里程缺失，无法比较");
        }

        // 4. 同起终点、启用、排除当前线路的直达候选
        List<TransportLineDto> candidates = listCandidates(plan);
        if (CollectionUtils.isEmpty(candidates)) {
            routeRecalcMetrics.recordRejected("NO_CANDIDATE");
            return RecalcResult.of(RouteRecalcStatus.NO_CANDIDATE, plan.getId(),
                    "起终点机构下没有其他可选直达线路");
        }

        // 5. 选优（口径与调度规划 defaultLine 一致）
        CacheLineEntity best = pickBest(candidates);
        if (best == null) {
            routeRecalcMetrics.recordRejected("NO_CANDIDATE");
            return RecalcResult.of(RouteRecalcStatus.NO_CANDIDATE, plan.getId(), "候选线路评分后为空");
        }

        // 6. 接受阈值：距离或耗时有一项明显改善才写建议
        if (!improves(best, current)) {
            routeRecalcMetrics.recordRejected("NOT_IMPROVED");
            RecalcResult result = RecalcResult.of(RouteRecalcStatus.NOT_IMPROVED, plan.getId(),
                    "候选线路未达接受阈值（距离需改善 " + (int) (distanceImproveRatio * 100)
                            + "% 或耗时需减少 " + etaImproveMinutes + " 分钟）");
            result.setCurrentLineId(plan.getLineId());
            result.setCurrentDistance(current.getDistance());
            return result;
        }

        // 7. 写待确认建议（CAS：无/待确认/已驳回 均可被新建议覆盖）
        boolean stored = storePending(plan, best, reason);
        if (stored) {
            routeRecalcMetrics.recordAccepted();
        } else {
            routeRecalcMetrics.recordRejected("INVALID");
        }
        RecalcResult result = RecalcResult.of(
                stored ? RouteRecalcStatus.PENDING : RouteRecalcStatus.INVALID, plan.getId(),
                stored ? "已生成更优线路建议，等待调度确认（" + confirmWindowMinutes + " 分钟内可驳回，超时自动生效）"
                        : "写入建议失败（排线状态已变化），请稍后重试");
        result.setCurrentLineId(plan.getLineId());
        result.setCurrentDistance(current.getDistance());
        if (stored) {
            result.setPendingLineId(best.getId());
            result.setPendingDistance(best.getDistance());
        }
        log.info("[路径重算] planId={}, reason={}, {} -> {}, 结论={}", plan.getId(), reason,
                plan.getLineId(), stored ? best.getId() : null, result.getStatus());
        return result;
    }

    @Override
    public void confirm(Long planId, Long operatorId) {
        RoutePlanEntity plan = routePlanService.getById(planId);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        if (!Objects.equals(plan.getRecalcStatus(), 1) || plan.getPendingLineId() == null) {
            throw new XfException("该排线没有待确认的路线建议");
        }
        if (!applyPending(plan)) {
            throw new XfException("重算状态已变化，请刷新后重试");
        }
        recordHistoryAndPublish(plan, operatorId);
        log.info("[路径重算] 已生效: planId={}, line {} -> {}, 操作人={}",
                planId, plan.getLineId(), plan.getPendingLineId(), operatorId);
    }

    /**
     * 生效留痕：写一条版本历史 + 经 outbox 发 {@code ROUTE_RECALCULATED}（供管理端 SSE 推 route_updated）
     * + 通知司机（站内信 + Redis 待推箱）。
     *
     * <p>三者都只做增量记录，失败降级为告警日志——线路已经切成功，不能因留痕/通知失败让调度看到「生效失败」。</p>
     */
    private void recordHistoryAndPublish(RoutePlanEntity plan, Long operatorId) {
        TransportLineDto oldLine = safeFineById(plan.getLineId());
        TransportLineDto newLine = safeFineById(plan.getPendingLineId());
        Integer version = plan.getRouteVersion() == null ? 2 : plan.getRouteVersion() + 1;
        boolean byDispatcher = operatorId != null;

        RoutePlanVersionHistoryEntity history = new RoutePlanVersionHistoryEntity();
        history.setRoutePlanId(plan.getId());
        history.setRouteVersion(version);
        history.setOldLineId(plan.getLineId());
        history.setNewLineId(plan.getPendingLineId());
        history.setOldDistance(oldLine == null ? plan.getTotalDistance() : oldLine.getDistance());
        history.setNewDistance(newLine == null ? plan.getPendingDistance() : newLine.getDistance());
        // 耗时取整：DTO 是 BigDecimal（分钟），历史表是 Integer；缺数据时回落建议值，全缺则留空。
        // 必须写成 if/else：三元「Integer : int」的结果类型会被 JLS 统一成 int，
        // 对可能为 null 的建议耗时自动拆箱直接 NPE。
        Integer oldMinutes = null;
        if (oldLine != null && oldLine.getEstimatedTime() != null) {
            oldMinutes = oldLine.getEstimatedTime().intValue();
        }
        Integer newMinutes = plan.getPendingEstimatedTime();
        if (newLine != null && newLine.getEstimatedTime() != null) {
            newMinutes = newLine.getEstimatedTime().intValue();
        }
        history.setOldEstimatedTime(oldMinutes);
        history.setNewEstimatedTime(newMinutes);
        // 时长差分布（原 - 新）：只看耗时维度，用于看「重算平均省了多少分钟」
        routeRecalcMetrics.recordSaveMinutes(oldMinutes, newMinutes);
        history.setReason(plan.getPendingReason());
        history.setTriggeredBy(byDispatcher ? TRIGGERED_BY_DISPATCHER : TRIGGERED_BY_SYSTEM);
        history.setOperatorId(operatorId);
        try {
            versionHistoryService.record(history);
        } catch (Exception e) {
            log.warn("[路径重算] 版本历史写入失败（不阻断生效）: planId={}", plan.getId(), e);
        }

        RouteRecalculatedEvent event = new RouteRecalculatedEvent();
        event.setRoutePlanId(plan.getId());
        event.setPlanNo(plan.getPlanNo());
        event.setRouteVersion(version);
        event.setOldLineId(plan.getLineId());
        event.setNewLineId(plan.getPendingLineId());
        event.setOldDistance(history.getOldDistance());
        event.setNewDistance(history.getNewDistance());
        event.setReason(plan.getPendingReason());
        event.setTriggeredBy(history.getTriggeredBy());
        try {
            String payload = objectMapper.writeValueAsString(event);
            EventPublishCmd cmd = new EventPublishCmd();
            cmd.setEventId(event.getEventId());
            cmd.setEventType(RouteRecalculatedEvent.EVENT_TYPE);
            cmd.setPayload(payload);
            cmd.setTenantId(event.getTenantId());
            eventOutboxService.publish(cmd);
        } catch (Exception e) {
            log.warn("[路径重算] 生效事件发布失败（不阻断生效）: planId={}", plan.getId(), e);
        }

        // 进程内同步出口：单体版 web-manager 本地监听直接推 SSE；微服务无监听者，空放
        try {
            eventPublisher.publishEvent(event);
        } catch (Exception e) {
            log.warn("[路径重算] 进程内事件发布失败（不阻断生效）: planId={}", plan.getId(), e);
        }

        // 通知司机：站内信（消息中心可见）+ Redis 待推箱（断线重连补发），同样只做增量、失败不阻断
        try {
            driverRouteNotifyService.notifyRouteChanged(plan, version,
                    history.getOldDistance(), history.getNewDistance(),
                    oldMinutes, newMinutes, plan.getPendingReason());
        } catch (Exception e) {
            log.warn("[路径重算] 改道通知失败（不阻断生效）: planId={}", plan.getId(), e);
        }
    }

    @Override
    public void reject(Long planId, Long operatorId, String reason) {
        RoutePlanEntity plan = routePlanService.getById(planId);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        if (!Objects.equals(plan.getRecalcStatus(), 1)) {
            throw new XfException("该排线没有待确认的路线建议");
        }
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, planId)
                .eq(RoutePlanEntity::getRecalcStatus, 1)
                .set(RoutePlanEntity::getRecalcStatus, 3)
                .set(RoutePlanEntity::getRemark, appendRejectReason(plan.getRemark(), operatorId, reason))
                .set(RoutePlanEntity::getUpdateTime, new Date());
        if (!routePlanService.update(update)) {
            throw new XfException("重算状态已变化，请刷新后重试");
        }
        log.info("[路径重算] 已驳回: planId={}, 建议线路={}, 操作人={}, 原因={}",
                planId, plan.getPendingLineId(), operatorId, reason);
    }

    /**
     * 定位在途排线（status=已指派）：先按 work_task_id，再按 assign_truck_id 取最近指派的一条
     */
    private RoutePlanEntity locatePlan(Long transportTaskId, Long truckId) {
        if (transportTaskId != null) {
            List<RoutePlanEntity> matched = routePlanService.list(new LambdaQueryWrapper<RoutePlanEntity>()
                    .eq(RoutePlanEntity::getWorkTaskId, transportTaskId)
                    .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                    .last("limit 1"));
            if (!matched.isEmpty()) {
                return matched.get(0);
            }
        }
        if (truckId != null) {
            List<RoutePlanEntity> matched = routePlanService.list(new LambdaQueryWrapper<RoutePlanEntity>()
                    .eq(RoutePlanEntity::getAssignTruckId, truckId)
                    .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                    .orderByDesc(RoutePlanEntity::getAssignTime)
                    .last("limit 1"));
            if (!matched.isEmpty()) {
                return matched.get(0);
            }
        }
        return null;
    }

    /**
     * 查当前生效线路，Feign 异常降级为 null（由调用方转 INVALID 结论）
     */
    private TransportLineDto safeFineById(Long lineId) {
        try {
            return transportLineFeign.fineById(IdConvert.toStr(lineId));
        } catch (Exception e) {
            log.warn("[路径重算] 反查当前线路失败: lineId={}", lineId, e);
            return null;
        }
    }

    /**
     * 取同起终点机构下的启用直达线路，排除当前生效线路
     */
    private List<TransportLineDto> listCandidates(RoutePlanEntity plan) {
        TransportLineDto query = new TransportLineDto();
        query.setStartAgencyId(IdConvert.toStr(plan.getStartOrgId()));
        query.setEndAgencyId(IdConvert.toStr(plan.getEndOrgId()));
        query.setStatus(LINE_STATUS_ENABLED);
        List<TransportLineDto> lines;
        try {
            lines = transportLineFeign.list(query);
        } catch (Exception e) {
            log.warn("[路径重算] 查询候选线路失败: start={}, end={}", plan.getStartOrgId(), plan.getEndOrgId(), e);
            return new ArrayList<>();
        }
        if (CollectionUtils.isEmpty(lines)) {
            return new ArrayList<>();
        }
        return lines.stream()
                .filter(line -> line != null && line.getId() != null)
                .filter(line -> !Objects.equals(IdConvert.toLong(line.getId()), plan.getLineId()))
                .collect(Collectors.toList());
    }

    /**
     * 选优：复用 {@link RouteScoring} 加权评分，权重口径由 scoringParams 决定（与调度规划一致）
     */
    private CacheLineEntity pickBest(List<TransportLineDto> candidates) {
        List<CacheLineEntity> routes = candidates.stream()
                .map(this::toCacheLine)
                .collect(Collectors.toList());
        List<CacheLineEntity> ranked = RouteScoring.rank(routes, weightsOf(scoringParams));
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    /**
     * 直达线路 → 评分模型（transferCount 恒 0）
     */
    private CacheLineEntity toCacheLine(TransportLineDto line) {
        CacheLineEntity entity = new CacheLineEntity();
        entity.setId(IdConvert.toLong(line.getId()));
        entity.setStartOrgId(IdConvert.toLong(line.getStartAgencyId()));
        entity.setEndOrgId(IdConvert.toLong(line.getEndAgencyId()));
        entity.setDistance(line.getDistance());
        entity.setCost(line.getCost());
        // TransportLineDto.estimatedTime 为 BigDecimal（分钟），评分模型用 Integer，这里取整避免精度歧义
        entity.setEstimatedTime(line.getEstimatedTime() == null ? null : line.getEstimatedTime().intValue());
        entity.setTransferCount(0);
        return entity;
    }

    /**
     * 解析权重：DISTANCE/COST/ESTIMATEDTIME/TRANSFER 单维时只留该维（与 defaultLine 同语义），
     * 其余（含 WEIGHTED/未知）走等权。
     */
    private Map<String, Double> weightsOf(String params) {
        if (!StringUtils.hasText(params)) {
            return null;
        }
        switch (params.trim().toUpperCase()) {
            case "DISTANCE":
                return Map.of(RouteScoring.WEIGHT_DISTANCE, 1.0);
            case "COST":
                return Map.of(RouteScoring.WEIGHT_COST, 1.0);
            case "ESTIMATEDTIME":
                return Map.of(RouteScoring.WEIGHT_TIME, 1.0);
            case "TRANSFER":
                return Map.of(RouteScoring.WEIGHT_TRANSFER, 1.0);
            default:
                return null;
        }
    }

    /**
     * 接受阈值：距离改善达标 或 耗时改善达标（任一满足即接受）
     */
    private boolean improves(CacheLineEntity best, TransportLineDto current) {
        if (best.getDistance() != null && current.getDistance() != null
                && current.getDistance().signum() > 0) {
            double threshold = current.getDistance().doubleValue() * (1 - distanceImproveRatio);
            if (best.getDistance().doubleValue() <= threshold) {
                return true;
            }
        }
        if (best.getEstimatedTime() != null && current.getEstimatedTime() != null) {
            // DTO 的预计时长是 BigDecimal（分钟），统一按 double 比较
            if (best.getEstimatedTime() <= current.getEstimatedTime().doubleValue() - etaImproveMinutes) {
                return true;
            }
        }
        return false;
    }

    /**
     * 写待确认建议（pending_* + recalc_status=1），并原子累加重算次数
     *
     * @return true=写入成功
     */
    private boolean storePending(RoutePlanEntity plan, CacheLineEntity best, String reason) {
        Date now = new Date();
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, plan.getId())
                .and(w -> w.isNull(RoutePlanEntity::getRecalcStatus)
                        .or().in(RoutePlanEntity::getRecalcStatus, 0, 1, 3))
                .set(RoutePlanEntity::getPendingLineId, best.getId())
                .set(RoutePlanEntity::getPendingDistance, best.getDistance())
                .set(RoutePlanEntity::getPendingEstimatedTime, best.getEstimatedTime())
                .set(RoutePlanEntity::getPendingReason, reason)
                .set(RoutePlanEntity::getPendingTime, now)
                .set(RoutePlanEntity::getRecalcStatus, 1)
                .setSql("recalculate_count = COALESCE(recalculate_count, 0) + 1")
                .set(RoutePlanEntity::getUpdateTime, now);
        return routePlanService.update(update);
    }

    /**
     * 应用建议：切 line_id/total_distance，版本 +1，状态置已生效（CAS：仍为待确认且有建议）
     *
     * @return true=生效成功
     */
    private boolean applyPending(RoutePlanEntity plan) {
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, plan.getId())
                .eq(RoutePlanEntity::getRecalcStatus, 1)
                .isNotNull(RoutePlanEntity::getPendingLineId)
                .set(RoutePlanEntity::getLineId, plan.getPendingLineId())
                .set(RoutePlanEntity::getTotalDistance, plan.getPendingDistance())
                .set(RoutePlanEntity::getRecalculatedAt, new Date())
                .set(RoutePlanEntity::getRecalculateReason, plan.getPendingReason())
                .set(RoutePlanEntity::getRecalcStatus, 2)
                .setSql("route_version = COALESCE(route_version, 1) + 1")
                .set(RoutePlanEntity::getUpdateTime, new Date());
        return routePlanService.update(update);
    }

    /**
     * 驳回原因追加进备注（保留排线原有备注）
     */
    private String appendRejectReason(String remark, Long operatorId, String reason) {
        String text = "路线建议被驳回[" + (operatorId == null ? "系统" : operatorId) + ": "
                + (StringUtils.hasText(reason) ? reason.trim() : "未填原因") + "]";
        return StringUtils.hasText(remark) ? remark + "；" + text : text;
    }
}
