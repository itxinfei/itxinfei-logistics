package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.DTO.ReassignTaskView;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.DecisionLogFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.service.loadplan.ILoadPlanReassignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 配载改派服务实现（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>判定原则：<b>人工改派是带原因的显式动作</b>——自动链路对在途保守挂起，
 * 本入口允许调度填明原因码后强制改绑（含已装车／在途），责任由合规留痕承担。</p>
 * <ul>
 *   <li>DRAFT / CONFIRMED / LOADING（已装车）/ 任务 PROCESSING（在途）→ 执行改绑
 *       （任务车 + 方案车/司机 + 作业单三处同事务），必须携带白名单原因码</li>
 *   <li>SEALED / UNLOADED / DEPARTED / CANCELLED → 跳过（货已离手，历史态）</li>
 *   <li>成功后经 {@link DecisionLogFeign} 写合规留痕（{@code TYPE_REASSIGN}，bizId＝任务id）；
 *       留痕失败只告警，不回滚改派</li>
 * </ul>
 *
 * <p>幂等：目标车辆与当前一致且未指定新司机时返回 {@code SKIPPED_NO_CHANGE}，不重复建作业单。
 * 旧作业单只处理 PENDING/PROCESSING，已 REASSIGNED/COMPLETED 的不动。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoadPlanReassignServiceImpl implements ILoadPlanReassignService {

    /** 决策留痕业务类型，须与 oms 的 {@code DecisionLog.TYPE_REASSIGN} 一致 */
    private static final String TYPE_REASSIGN = "REASSIGN";

    /**
     * 改派原因码白名单，须与 oms {@code DecisionLogServiceImpl#REASON_ENUMS[TYPE_REASSIGN]} 一致；
     * 任一侧改动都要同步，否则留痕侧会以「枚举理由非法」拒收。
     */
    private static final Set<String> REASON_ENUMS = Set.of(
            "VEHICLE_FAULT", "DRIVER_OFFLINE", "CUSTOMER_REQUEST", "SCHEDULE_CONFLICT");

    private final WorkLoadPlanMapper workLoadPlanMapper;
    private final TaskTransportMapper taskTransportMapper;
    private final DriverJobMapper driverJobMapper;
    private final DecisionLogFeign decisionLogFeign;
    private final WorkLoadPlanOrderMapper workLoadPlanOrderMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReassignResultDTO reassign(Long planId, LoadPlanReassignDTO dto) {
        if (planId == null) {
            throw new XfException("方案ID不能为空", 400);
        }
        if (dto == null || dto.getTruckId() == null) {
            throw new XfException("目标车辆不能为空", 400);
        }

        WorkLoadPlan plan = workLoadPlanMapper.selectById(planId);
        if (plan == null) {
            throw new XfException("配载方案不存在: " + planId, 400);
        }

        Integer status = plan.getStatus();
        boolean directRebind = LoadPlanStatus.DRAFT.getCode().equals(status)
                || LoadPlanStatus.CONFIRMED.getCode().equals(status);

        Long taskId = plan.getTaskId();
        TaskTransport task = taskId == null ? null : taskTransportMapper.selectById(taskId);

        // 状态门禁 ①：已封签及之后（含已卸车/已发车/已取消）——货已离手，不允许改
        if (!directRebind && !LoadPlanStatus.LOADING.getCode().equals(status)) {
            String code = "PLAN_STATUS_" + (status == null ? "NULL" : status);
            log.info("[配载改派] 方案[{}]状态[{}]不可改派，跳过", plan.getPlanNo(), status);
            return ReassignResultDTO.of(ReassignResultDTO.SKIPPED_NOT_REASSIGNABLE, code, planId,
                    "方案状态不允许改派");
        }

        // 状态门禁 ②：无运输任务可改
        if (task == null) {
            return ReassignResultDTO.of(ReassignResultDTO.SKIPPED_NO_TASK, "NO_TRANSPORT_TASK", planId,
                    "方案尚未绑定运输任务，无需改派");
        }

        // 幂等：目标车辆与原车相同且未换人（先判，避免重复请求也要求填原因码）
        boolean sameTruck = dto.getTruckId().equals(task.getTruckId());
        boolean sameDriver = dto.getDriverId() == null || dto.getDriverId().equals(plan.getDriverId());
        if (sameTruck && sameDriver) {
            return ReassignResultDTO.of(ReassignResultDTO.SKIPPED_NO_CHANGE, "SAME_TRUCK_AND_DRIVER", planId,
                    "目标车辆/司机与当前一致，视为重复请求");
        }

        // 原因码必填且须在白名单内（仅在状态可改时才要求，SKIPPED_* 不受影响）
        String reasonEnum = dto.getReasonEnum() == null ? "" : dto.getReasonEnum().trim();
        if (!REASON_ENUMS.contains(reasonEnum)) {
            throw new XfException("改派原因码非法，须为：" + REASON_ENUMS, 400);
        }

        return doRebind(plan, task, dto);
    }

    /**
     * 实际改绑：同一事务内改任务车、方案车/司机、作废旧作业单、建新作业单。
     */
    private ReassignResultDTO doRebind(WorkLoadPlan plan, TaskTransport task, LoadPlanReassignDTO dto) {
        Long taskId = task.getId();
        Long oldTruckId = task.getTruckId();
        Long oldDriverId = plan.getDriverId();
        Long newTruckId = dto.getTruckId();
        // 只换车不换人：driverId 留空时沿用方案现值
        Long newDriverId = dto.getDriverId() != null ? dto.getDriverId() : oldDriverId;
        LocalDateTime now = LocalDateTime.now();

        // 1) 任务换车（同时解除可能存在的挂起标志）
        LambdaUpdateWrapper<TaskTransport> taskUpdate = new LambdaUpdateWrapper<>();
        taskUpdate.eq(TaskTransport::getId, taskId)
                .set(TaskTransport::getTruckId, newTruckId)
                .set(TaskTransport::getReassignPending, 0)
                // 挂起三件套一并清零：自动改派已完成，pause_reason 留着会让调度误以为还有待处理挂起
                .set(TaskTransport::getPauseReason, null)
                .set(TaskTransport::getGraceUntil, null)
                .set(TaskTransport::getUpdateTime, now);
        taskTransportMapper.update(null, taskUpdate);

        // 2) 方案换车/换人
        LambdaUpdateWrapper<WorkLoadPlan> planUpdate = new LambdaUpdateWrapper<>();
        planUpdate.eq(WorkLoadPlan::getId, plan.getId())
                .set(WorkLoadPlan::getTruckId, newTruckId)
                .set(WorkLoadPlan::getUpdateTime, now);
        if (newDriverId != null) {
            planUpdate.set(WorkLoadPlan::getDriverId, newDriverId);
        }
        workLoadPlanMapper.update(null, planUpdate);

        // 3) 旧作业单置「改派」，避免同一任务出现两条进行中作业单
        LambdaUpdateWrapper<DriverJob> jobClose = new LambdaUpdateWrapper<>();
        jobClose.eq(DriverJob::getTaskTransportId, taskId)
                .in(DriverJob::getStatus, DriverJobStatus.PENDING.getCode(),
                        DriverJobStatus.PROCESSING.getCode())
                .set(DriverJob::getStatus, DriverJobStatus.REASSIGNED.getCode())
                .set(DriverJob::getUpdateTime, now);
        int closed = driverJobMapper.update(null, jobClose);

        // 4) 新作业单（方案上最终有司机才建；口径与 confirm 一致）
        Long newJobId = null;
        if (newDriverId != null) {
            DriverJob job = new DriverJob();
            job.setDriverId(newDriverId);
            job.setTaskTransportId(taskId);
            job.setStartOrgId(task.getStartOrgId());
            job.setEndOrgId(task.getEndOrgId());
            job.setPlanDepartureTime(task.getPlanDepartureTime());
            job.setStatus(DriverJobStatus.PENDING.getCode());
            // 本表无自动填充（未配 MetaObjectHandler），内部建单入口须自带时间，否则落库为 NULL
            job.setCreateTime(now);
            job.setUpdateTime(now);
            driverJobMapper.insert(job);
            newJobId = job.getId();
        }

        ReassignResultDTO r = ReassignResultDTO.of(ReassignResultDTO.REASSIGNED, null, plan.getId(),
                "改派完成");
        r.setTaskId(taskId);
        r.setOldTruckId(oldTruckId);
        r.setNewTruckId(newTruckId);
        r.setOldDriverId(oldDriverId);
        r.setNewDriverId(newDriverId);
        r.setNewJobId(newJobId);
        log.warn("[配载改派] 方案[{}]任务[{}]已改绑：车 {}→{}，司机 {}→{}，作废作业单 {} 条，新作业单 {}",
                plan.getPlanNo(), taskId, oldTruckId, newTruckId, oldDriverId, newDriverId, closed, newJobId);
        recordDecisionLog(taskId, dto, oldTruckId, newTruckId, oldDriverId, newDriverId);
        return r;
    }

    /**
     * 查受影响任务视图：方案状态 DRAFT/CONFIRMED/LOADING，且运输任务仍处 PENDING/PROCESSING/CONFIRM。
     */
    @Override
    public List<ReassignTaskView> listActiveReassignTasks(Long truckId, Long driverId) {
        if (truckId == null && driverId == null) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<WorkLoadPlan> query = new LambdaQueryWrapper<>();
        query.in(WorkLoadPlan::getStatus,
                        LoadPlanStatus.DRAFT.getCode(),
                        LoadPlanStatus.CONFIRMED.getCode(),
                        LoadPlanStatus.LOADING.getCode())
                .isNotNull(WorkLoadPlan::getTaskId)
                .orderByDesc(WorkLoadPlan::getId);
        if (truckId != null) {
            query.eq(WorkLoadPlan::getTruckId, truckId);
        }
        if (driverId != null) {
            // 车辆维度调用时（truckId 非空）不再按司机收窄：同一车上的其他司机不影响判定；
            // 只有纯司机维度查询才加司机条件。
            if (truckId == null) {
                query.eq(WorkLoadPlan::getDriverId, driverId);
            }
        }
        List<WorkLoadPlan> plans = workLoadPlanMapper.selectList(query);
        if (plans.isEmpty()) {
            return Collections.emptyList();
        }

        List<Integer> activeTaskStatuses = List.of(
                TransportTaskStatus.PENDING.getCode(),
                TransportTaskStatus.PROCESSING.getCode(),
                TransportTaskStatus.CONFIRM.getCode());

        List<ReassignTaskView> views = new ArrayList<>();
        for (WorkLoadPlan plan : plans) {
            TaskTransport task = plan.getTaskId() == null
                    ? null : taskTransportMapper.selectById(plan.getTaskId());
            if (task == null || !activeTaskStatuses.contains(task.getStatus())) {
                // 货已送达/已取消，或任务尚未建：自动链路不该再碰
                continue;
            }
            ReassignTaskView view = new ReassignTaskView();
            view.setPlanId(plan.getId());
            view.setTaskId(task.getId());
            view.setTransportLineId(plan.getTransportLineId());
            view.setTripsId(plan.getTripsId());
            view.setTruckTypeId(plan.getTruckTypeId());
            view.setTruckId(task.getTruckId() != null ? task.getTruckId() : plan.getTruckId());
            view.setDriverId(plan.getDriverId());
            view.setStartOrgId(task.getStartOrgId() != null ? task.getStartOrgId() : plan.getStartOrgId());
            view.setEndOrgId(task.getEndOrgId() != null ? task.getEndOrgId() : plan.getEndOrgId());
            view.setPlanStatus(plan.getStatus());
            view.setTaskStatus(task.getStatus());
            view.setTaskReassignPending(task.getReassignPending());
            view.setOrderIds(listOrderIds(plan.getId()));
            views.add(view);
        }
        log.info("[改派候选查询] 车={}, 司机={} → 命中可改派任务 {} 个", truckId, driverId, views.size());
        return views;
    }

    /**
     * 取方案名下货单ID（oms 订单ID），按清单行主键升序保证稳定。
     */
    private List<Long> listOrderIds(Long planId) {
        LambdaQueryWrapper<WorkLoadPlanOrder> query = new LambdaQueryWrapper<>();
        query.eq(WorkLoadPlanOrder::getPlanId, planId)
                .isNotNull(WorkLoadPlanOrder::getOrderId)
                .orderByAsc(WorkLoadPlanOrder::getId);
        return workLoadPlanOrderMapper.selectList(query).stream()
                .map(WorkLoadPlanOrder::getOrderId)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 写合规留痕（{@code TYPE_REASSIGN}，bizId＝运输任务id）。
     *
     * <p>留痕是旁路：oms 抖动或校验不过时只告警，不回滚改派结果——改派已在途/已装车场景下
     * 往往比留痕更紧要，但留痕失败会被 oms 侧日志与本条 warn 双重暴露。</p>
     */
    private void recordDecisionLog(Long taskId, LoadPlanReassignDTO dto,
                                    Long oldTruckId, Long newTruckId, Long oldDriverId, Long newDriverId) {
        try {
            String detail = String.format("任务%d改派：车 %s→%s，司机 %s→%s；原因码 %s，补充：%s",
                    taskId, oldTruckId, newTruckId, oldDriverId, newDriverId,
                    dto.getReasonEnum(), dto.getReason() == null ? "-" : dto.getReason());
            decisionLogFeign.apply(TYPE_REASSIGN, taskId, dto.getReasonEnum().trim(), detail);
        } catch (Exception e) {
            log.warn("[配载改派] 合规留痕失败（不影响改派结果）: taskId={}, err={}", taskId, e.getMessage());
        }
    }

}
