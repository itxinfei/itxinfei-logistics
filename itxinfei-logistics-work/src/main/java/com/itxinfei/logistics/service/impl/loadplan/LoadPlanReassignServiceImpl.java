package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.feign.DecisionLogFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.service.loadplan.ILoadPlanReassignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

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
 * @author itxinfei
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
