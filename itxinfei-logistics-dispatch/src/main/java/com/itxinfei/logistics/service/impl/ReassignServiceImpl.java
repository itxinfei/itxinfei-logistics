package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.loadplan.engine.LoadCapacityCalculator;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.DTO.ReassignTaskView;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.service.IReassignService;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.LoadCandidateAssembler;
import com.itxinfei.logistics.utils.IdConvert;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 自动改派编排实现（见接口注释）。
 *
 * <p><b>判据与文档一致</b>：方案状态为主（DRAFT/CONFIRMED 才自动改绑），任务在途（PROCESSING）
 * 或方案 LOADING 一律转人工——货物上车后系统不做无声换车。人员/机构维度数据缺失时不猜，转人工。</p>
 *
 * <p><b>幂等</b>：重复事件重放时，work 侧改派会以 {@code SKIPPED_NO_CHANGE} 收敛；
 * 转人工用的异常单登记按 orderId 幂等。因此本服务可安全重跑。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReassignServiceImpl implements IReassignService {

    /** 改派原因码白名单子集（与 oms TYPE_REASSIGN 及 work 侧一致） */
    private static final String REASON_VEHICLE_FAULT = "VEHICLE_FAULT";
    private static final String REASON_DRIVER_OFFLINE = "DRIVER_OFFLINE";

    /** 异常单原因文本截断，避免脏数据撑爆列宽 */
    private static final int REASON_MAX = 120;

    private final LoadPlanFeign loadPlanFeign;
    private final IScheduleExceptionOrderService scheduleExceptionOrderService;
    private final LoadCandidateAssembler loadCandidateAssembler;

    @Override
    public int reassignByTruck(Long truckId, String reason) {
        if (truckId == null) {
            return 0;
        }
        List<ReassignTaskView> views = queryViews(truckId, null);
        int handled = 0;
        for (ReassignTaskView view : views) {
            try {
                handleTruckView(view, reason);
                handled++;
            } catch (Exception e) {
                log.error("[自动改派] 车辆[{}]任务[{}]处理失败", truckId, view.getTaskId(), e);
            }
        }
        log.warn("[自动改派] 车辆[{}]故障/停用，受影响任务 {} 个，本轮处理 {} 个",
                truckId, views.size(), handled);
        return handled;
    }

    @Override
    public int reassignByDriver(Long driverId, Long truckIdHint, String reason) {
        if (driverId == null) {
            return 0;
        }
        List<ReassignTaskView> views = queryViews(null, driverId);
        int handled = 0;
        for (ReassignTaskView view : views) {
            try {
                handleDriverView(view, reason);
                handled++;
            } catch (Exception e) {
                log.error("[自动改派] 司机[{}]任务[{}]处理失败", driverId, view.getTaskId(), e);
            }
        }
        log.warn("[自动改派] 司机[{}]离岗/停用（线索车={}），受影响任务 {} 个，本轮处理 {} 个",
                driverId, truckIdHint, views.size(), handled);
        return handled;
    }

    // ==================== 车辆维度 ====================

    private void handleTruckView(ReassignTaskView view, String reason) {
        String text = StringUtils.left(StringUtils.trimToEmpty(reason), REASON_MAX);
        boolean autoAllowed = autoRebindAllowed(view);
        log.info("[自动改派] 车辆[{}]任务[{}]：方案状态={}，任务状态={}，是否自动改绑={}",
                view.getTruckId(), view.getTaskId(), view.getPlanStatus(), view.getTaskStatus(), autoAllowed);
        if (!autoAllowed) {
            // 在途 / 已装车：货在旧车上，不自动换车；work 已挂起，这里补异常单让调度看见
            registerExceptions(view, "车辆故障/停用，任务在途或已装车，需人工改派"
                    + (text.isEmpty() ? "" : "（" + text + "）"));
            return;
        }
        LoadVehicleCandidate candidate = pickVehicleReplacement(view);
        if (candidate == null) {
            registerExceptions(view, "车辆故障/停用，同线路无合格备用车，需人工改派"
                    + (text.isEmpty() ? "" : "（" + text + "）"));
            return;
        }
        // 只换车不换人：driverId 留空，沿用方案现司机（work 侧语义）
        invokeReassign(view, candidate.getTruckId(), null, REASON_VEHICLE_FAULT,
                "车辆故障自动改派：车 " + view.getTruckId() + " → " + candidate.getTruckId()
                        + (text.isEmpty() ? "" : "（" + text + "）"));
    }

    /**
     * 选备用车：同线路、非原车、有司机绑定、过配载门禁（复用 6 条硬约束）；
     * 优先同车型，其次发车时间最早。
     */
    private LoadVehicleCandidate pickVehicleReplacement(ReassignTaskView view) {
        Long lineId = view.getTransportLineId();
        if (lineId == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        LoadPlanRuleConfig config = new LoadPlanRuleConfig();
        List<LoadVehicleCandidate> candidates = loadCandidateAssembler
                .assembleBatch(List.of(lineId), now, config)
                .getOrDefault(lineId, Collections.emptyList());
        for (LoadVehicleCandidate c : candidates) {
            Optional<LoadPlanIssueType> issue =
                    LoadCapacityCalculator.checkVehicleEligibility(c, now, config);
            log.info("[自动改派] 线路[{}]候选：车={}，司机={}，车型={}，占用={}，门禁={}",
                    lineId, c.getTruckId(), c.getDriverId(), c.getTruckTypeId(),
                    Boolean.TRUE.equals(c.getOccupied()), issue.map(Enum::name).orElse("合格"));
        }
        return candidates.stream()
                .filter(c -> c.getTruckId() != null && !c.getTruckId().equals(view.getTruckId()))
                .filter(c -> c.getDriverId() != null)
                .filter(c -> isEligible(c, view.getTruckId(), now, config))
                .min(Comparator
                        .comparingInt((LoadVehicleCandidate c) -> sameTruckType(c, view) ? 0 : 1)
                        .thenComparing(ReassignServiceImpl::departureOrMax))
                .orElse(null);
    }

    // ==================== 司机维度 ====================

    private void handleDriverView(ReassignTaskView view, String reason) {
        if (!autoRebindAllowed(view)) {
            // 在途随车无法换人：work 已置 grace_until，到期由宽限扫描任务转人工，这里不动
            log.info("[自动改派] 司机离岗但任务[{}]在途/已装车，等待宽限转人工", view.getTaskId());
            return;
        }
        LoadVehicleCandidate candidate = pickDriverReplacement(view);
        if (candidate == null) {
            registerExceptions(view, "司机离岗，同线路无合格替班司机，需人工改派");
            return;
        }
        invokeReassign(view, candidate.getTruckId(), candidate.getDriverId(), REASON_DRIVER_OFFLINE,
                "司机离岗自动改派：司机 " + view.getDriverId() + " → " + candidate.getDriverId()
                        + "，车 " + view.getTruckId() + " → " + candidate.getTruckId());
    }

    /**
     * 选替班：同车其他司机优先（不折腾车与装载），否则同线路换车换人。
     */
    private LoadVehicleCandidate pickDriverReplacement(ReassignTaskView view) {
        Long lineId = view.getTransportLineId();
        if (lineId == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        LoadPlanRuleConfig config = new LoadPlanRuleConfig();
        List<LoadVehicleCandidate> candidates = loadCandidateAssembler
                .assembleBatch(List.of(lineId), now, config)
                .getOrDefault(lineId, Collections.emptyList());

        Comparator<LoadVehicleCandidate> byDeparture = Comparator.comparing(ReassignServiceImpl::departureOrMax);
        // ① 同车换人（这辆车正被本方案占用，故放行 TRUCK_OCCUPIED）
        Optional<LoadVehicleCandidate> sameTruck = candidates.stream()
                .filter(c -> view.getTruckId() != null && view.getTruckId().equals(c.getTruckId()))
                .filter(c -> c.getDriverId() != null && !c.getDriverId().equals(view.getDriverId()))
                .filter(c -> isEligible(c, view.getTruckId(), now, config))
                .min(byDeparture);
        if (sameTruck.isPresent()) {
            return sameTruck.get();
        }
        // ② 同线路换车换人
        return candidates.stream()
                .filter(c -> c.getTruckId() != null && !c.getTruckId().equals(view.getTruckId()))
                .filter(c -> c.getDriverId() != null && !c.getDriverId().equals(view.getDriverId()))
                .filter(c -> isEligible(c, view.getTruckId(), now, config))
                .min(Comparator
                        .comparingInt((LoadVehicleCandidate c) -> sameTruckType(c, view) ? 0 : 1)
                        .thenComparing(ReassignServiceImpl::departureOrMax))
                .orElse(null);
    }

    // ==================== 公共 ====================

    /**
     * 是否允许自动改绑：任务未发车（非 PROCESSING）且方案处于 DRAFT/CONFIRMED。
     * LOADING（已扫码装车）虽可能仍在装，但装载数据已产生，按保守口径转人工。
     */
    private boolean autoRebindAllowed(ReassignTaskView view) {
        if (view.getTaskStatus() != null
                && TransportTaskStatus.PROCESSING.getCode().equals(view.getTaskStatus())) {
            return false;
        }
        Integer planStatus = view.getPlanStatus();
        return LoadPlanStatus.DRAFT.getCode().equals(planStatus)
                || LoadPlanStatus.CONFIRMED.getCode().equals(planStatus);
    }

    /**
     * 候选资格：复用配载引擎硬门禁；唯一放宽项＝「同车换人」时本方案自己造成的占用不算占用。
     */
    private boolean isEligible(LoadVehicleCandidate candidate, Long originalTruckId,
                              LocalDateTime now, LoadPlanRuleConfig config) {
        Optional<LoadPlanIssueType> issue = LoadCapacityCalculator.checkVehicleEligibility(candidate, now, config);
        if (issue.isEmpty()) {
            return true;
        }
        return issue.get() == LoadPlanIssueType.TRUCK_OCCUPIED
                && candidate.getTruckId() != null
                && candidate.getTruckId().equals(originalTruckId);
    }

    private static boolean sameTruckType(LoadVehicleCandidate candidate, ReassignTaskView view) {
        return candidate.getTruckTypeId() != null
                && candidate.getTruckTypeId().equals(view.getTruckTypeId());
    }

    private static LocalDateTime departureOrMax(LoadVehicleCandidate candidate) {
        return candidate.getDepartureTime() == null ? LocalDateTime.MAX : candidate.getDepartureTime();
    }

    /**
     * 调 work 内部改派端点并按 outcome 处置；失败/非预期结果一律补异常单（不让任务漏跟进）。
     */
    private void invokeReassign(ReassignTaskView view, Long targetTruckId, Long targetDriverId,
                                String reasonEnum, String detail) {
        LoadPlanReassignDTO dto = new LoadPlanReassignDTO();
        dto.setTruckId(targetTruckId);
        dto.setDriverId(targetDriverId);
        dto.setReasonEnum(reasonEnum);
        dto.setReason(detail);
        Result result;
        try {
            result = loadPlanFeign.internalReassign(view.getPlanId(), dto);
        } catch (Exception e) {
            log.error("[自动改派] Feign 调用异常: planId={}, truckId={}", view.getPlanId(), targetTruckId, e);
            registerExceptions(view, "自动改派调用失败，需人工改派");
            return;
        }
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[自动改派] work 返回失败: planId={}, msg={}",
                    view.getPlanId(), result == null ? "无返回" : result.get("msg"));
            registerExceptions(view, "自动改派失败，需人工改派");
            return;
        }
        Object data = result.get("data");
        String outcome = data instanceof java.util.Map<?, ?> map ? String.valueOf(map.get("outcome")) : null;
        if (ReassignResultDTO.REASSIGNED.equals(outcome)) {
            log.warn("[自动改派] 任务[{}]已自动改绑：车 {}→{}，司机 {}→{}",
                    view.getTaskId(), view.getTruckId(), targetTruckId, view.getDriverId(), targetDriverId);
            return;
        }
        if (ReassignResultDTO.SKIPPED_NO_CHANGE.equals(outcome)) {
            // 重复事件重放：目标车/人与当前一致，属正常幂等收敛
            log.info("[自动改派] 任务[{}]无变化（重复事件或已被处理），跳过", view.getTaskId());
            return;
        }
        log.warn("[自动改派] 任务[{}]未自动改绑，outcome={}，转人工", view.getTaskId(), outcome);
        registerExceptions(view, "自动改派未生效（" + StringUtils.defaultString(outcome) + "），需人工改派");
    }

    /**
     * 按货单登记调度异常单（幂等：同订单已有待处理记录不重复登记）。
     */
    private void registerExceptions(ReassignTaskView view, String reason) {
        if (view.getStartOrgId() == null) {
            log.warn("[自动改派] 任务[{}]缺起始机构，无法登记异常单，仅日志暴露", view.getTaskId());
            return;
        }
        List<Long> orderIds = view.getOrderIds() == null ? Collections.emptyList() : view.getOrderIds();
        if (orderIds.isEmpty()) {
            log.warn("[自动改派] 任务[{}]名下无货单，无法登记异常单，仅日志暴露", view.getTaskId());
            return;
        }
        for (Long orderId : orderIds) {
            if (orderId == null) {
                continue;
            }
            try {
                scheduleExceptionOrderService.registerExceptionOrder(
                        IdConvert.toStr(orderId), view.getStartOrgId(), reason);
            } catch (Exception e) {
                log.error("[自动改派] 任务[{}]货单[{}]异常单登记失败", view.getTaskId(), orderId, e);
            }
        }
    }

    /**
     * 查受影响任务视图：work 的 internal 查询端点（MQ 线程无身份，走 internal）。
     * Fallback 返回空列表＝本轮无任务可处理。
     */
    private List<ReassignTaskView> queryViews(Long truckId, Long driverId) {
        Result result;
        try {
            result = loadPlanFeign.reassignTasks(truckId, driverId);
        } catch (Exception e) {
            log.error("[自动改派] 受影响任务查询异常: truckId={}, driverId={}", truckId, driverId, e);
            return Collections.emptyList();
        }
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[自动改派] 受影响任务查询失败: truckId={}, driverId={}, msg={}",
                    truckId, driverId, result == null ? "无返回" : result.get("msg"));
            return Collections.emptyList();
        }
        Object data = result.get("data");
        if (!(data instanceof List<?> list) || list.isEmpty()) {
            return Collections.emptyList();
        }
        List<ReassignTaskView> views = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof java.util.Map<?, ?> map) {
                views.add(toView(map));
            }
        }
        return views;
    }

    /**
     * Map → 视图：Feign 反序列化后是 LinkedHashMap，逐字段宽松取值（数字可能是 Integer/Long）。
     */
    private ReassignTaskView toView(java.util.Map<?, ?> map) {
        ReassignTaskView view = new ReassignTaskView();
        view.setPlanId(toLong(map.get("planId")));
        view.setTaskId(toLong(map.get("taskId")));
        view.setTransportLineId(toLong(map.get("transportLineId")));
        view.setTripsId(toLong(map.get("tripsId")));
        view.setTruckTypeId(toLong(map.get("truckTypeId")));
        view.setTruckId(toLong(map.get("truckId")));
        view.setDriverId(toLong(map.get("driverId")));
        view.setStartOrgId(toLong(map.get("startOrgId")));
        view.setEndOrgId(toLong(map.get("endOrgId")));
        view.setPlanStatus(toInteger(map.get("planStatus")));
        view.setTaskStatus(toInteger(map.get("taskStatus")));
        view.setTaskReassignPending(toInteger(map.get("taskReassignPending")));
        List<Long> orderIds = new ArrayList<>();
        Object raw = map.get("orderIds");
        if (raw instanceof List<?> ids) {
            for (Object o : ids) {
                Long id = toLong(o);
                if (id != null) {
                    orderIds.add(id);
                }
            }
        }
        view.setOrderIds(orderIds);
        return view;
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = StringUtils.trimToNull(String.valueOf(value));
        if (text == null) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer toInteger(Object value) {
        Long l = toLong(value);
        return l == null ? null : l.intValue();
    }
}
