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
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.service.loadplan.ILoadPlanReassignService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 配载改派服务实现（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>判定原则：<b>货物一旦上车，系统不做无声换车</b>。</p>
 * <ul>
 *   <li>DRAFT / CONFIRMED 且任务未发车 → 直接改绑（任务车 + 方案车/司机 + 作业单三处同事务）</li>
 *   <li>LOADING 已扫码装车、或任务在途（PROCESSING）→ 只置 {@code reassign_pending} +
 *       {@code pause_reason} 返回 {@code NEED_MANUAL}，由调度异常单人工接管</li>
 *   <li>SEALED / UNLOADED / DEPARTED / CANCELLED → 跳过（货已离手，历史态）</li>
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

    /** pause_reason 列宽 varchar(64)，超长截断而不是报错 */
    private static final int PAUSE_REASON_MAX = 64;

    private final WorkLoadPlanMapper workLoadPlanMapper;
    private final TaskTransportMapper taskTransportMapper;
    private final DriverJobMapper driverJobMapper;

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

        // 状态门禁 ③：已扫码装车 / 任务在途 —— 不静默换车，挂起转人工
        boolean onTheWay = LoadPlanStatus.LOADING.getCode().equals(status)
                || TransportTaskStatus.PROCESSING.getCode().equals(task.getStatus());
        if (onTheWay) {
            markPendingManual(task, dto.getReason());
            String code = LoadPlanStatus.LOADING.getCode().equals(status)
                    ? "PLAN_LOADING" : "TASK_PROCESSING";
            log.warn("[配载改派] 方案[{}]任务[{}]已在途/已装车，转人工处理", plan.getPlanNo(), taskId);
            return ReassignResultDTO.of(ReassignResultDTO.NEED_MANUAL, code, planId,
                    "货物已上车，需人工改派");
        }

        // 幂等：目标车辆与原车相同且未换人
        boolean sameTruck = dto.getTruckId().equals(task.getTruckId());
        boolean sameDriver = dto.getDriverId() == null || dto.getDriverId().equals(plan.getDriverId());
        if (sameTruck && sameDriver) {
            return ReassignResultDTO.of(ReassignResultDTO.SKIPPED_NO_CHANGE, "SAME_TRUCK_AND_DRIVER", planId,
                    "目标车辆/司机与当前一致，视为重复请求");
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
        return r;
    }

    /**
     * 在途/已装车：置挂起标志，供调度异常单与页面查看；不碰车与人。
     */
    private void markPendingManual(TaskTransport task, String reason) {
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, task.getId())
                .set(TaskTransport::getReassignPending, 1)
                .set(TaskTransport::getPauseReason, StringUtils.left(StringUtils.trimToEmpty(reason), PAUSE_REASON_MAX))
                .set(TaskTransport::getUpdateTime, now);
        taskTransportMapper.update(null, update);
    }
}
