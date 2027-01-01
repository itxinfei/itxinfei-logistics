package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.service.loadplan.ITransportTaskReassignFlagService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 运输任务改派挂起标志服务实现。
 *
 * <p>「在途/待发车」判定与 {@code LoadPlanServiceImpl#listOccupiedTruckIds} 同源：
 * 任务状态取 PENDING(1)/PROCESSING(2)/CONFIRM(3)，已完成/已取消不动——货已送达或已取消的单据
 * 再挂标志只会干扰调度看板。</p>
 *
 * <p>幂等口径：暂停只作用于尚未挂起的行（重复事件不刷新、不覆盖 grace_until）；
 * 恢复只清除挂起行，且会把宽限时间与原因一并清空。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransportTaskReassignFlagServiceImpl implements ITransportTaskReassignFlagService {

    /** pause_reason 列宽 varchar(64) */
    private static final int PAUSE_REASON_MAX = 64;

    /**
     * 在途换人宽限时长（分钟）。仅用于「司机离岗」：给司机留返岗缓冲，
     * 到期仍未恢复由 dispatch 定时任务转人工（登记调度异常单）。
     * 车辆故障/停用不走宽限——车不会自己恢复，直接等人工。
     */
    private static final long REASSIGN_GRACE_MINUTES = 30L;

    private final TaskTransportMapper taskTransportMapper;
    private final DriverJobMapper driverJobMapper;

    @Override
    public int pauseByTruck(Long truckId, String reason) {
        if (truckId == null) {
            return 0;
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getTruckId, truckId)
                .in(TaskTransport::getStatus, activeTaskStatuses())
                .eq(TaskTransport::getReassignPending, 0)
                .set(TaskTransport::getReassignPending, 1)
                .set(TaskTransport::getPauseReason, StringUtils.left(StringUtils.trimToEmpty(reason), PAUSE_REASON_MAX))
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        int rows = taskTransportMapper.update(null, update);
        if (rows > 0) {
            log.warn("[改派挂起] 车辆[{}]故障/停用，已挂起 {} 个任务", truckId, rows);
        }
        return rows;
    }

    @Override
    public int resumeByTruck(Long truckId) {
        if (truckId == null) {
            return 0;
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getTruckId, truckId)
                .in(TaskTransport::getStatus, activeTaskStatuses())
                .eq(TaskTransport::getReassignPending, 1)
                .set(TaskTransport::getReassignPending, 0)
                .set(TaskTransport::getGraceUntil, null)
                .set(TaskTransport::getPauseReason, null)
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        int rows = taskTransportMapper.update(null, update);
        if (rows > 0) {
            log.info("[改派挂起] 车辆[{}]恢复，已解除 {} 个任务挂起", truckId, rows);
        }
        return rows;
    }

    @Override
    public int pauseByDriver(Long driverId, Long truckIdHint, String reason) {
        if (driverId == null) {
            return 0;
        }
        List<Long> taskIds = findActiveTaskIdsByDriver(driverId);
        if (taskIds.isEmpty()) {
            return 0;
        }
        // truckIdHint 只作收窄条件：作业单上没有车辆字段，无法据此精确定位，
        // 故以「司机的在途任务」为准，hint 用于排除同司机在其他车上的并行任务。
        // 司机离岗给 30 分钟宽限（withGrace=true），到期未返岗转人工。
        int rows = pauseByTaskIds(taskIds, truckIdHint, reason, true);
        log.warn("[改派挂起] 司机[{}]下班/停用，在途任务 {} 个，挂起 {} 个（hint 车={}）",
                driverId, taskIds.size(), rows, truckIdHint);
        return rows;
    }

    @Override
    public int resumeByDriver(Long driverId) {
        if (driverId == null) {
            return 0;
        }
        List<Long> taskIds = findActiveTaskIdsByDriver(driverId);
        if (taskIds.isEmpty()) {
            return 0;
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.in(TaskTransport::getId, taskIds)
                .eq(TaskTransport::getReassignPending, 1)
                .set(TaskTransport::getReassignPending, 0)
                .set(TaskTransport::getGraceUntil, null)
                .set(TaskTransport::getPauseReason, null)
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        int rows = taskTransportMapper.update(null, update);
        if (rows > 0) {
            log.info("[改派挂起] 司机[{}]恢复上线，解除 {} 个任务挂起", driverId, rows);
        }
        return rows;
    }

    /**
     * 在途/待发车任务状态集合：PENDING / PROCESSING / CONFIRM。
     */
    private List<Integer> activeTaskStatuses() {
        return java.util.List.of(
                TransportTaskStatus.PENDING.getCode(),
                TransportTaskStatus.PROCESSING.getCode(),
                TransportTaskStatus.CONFIRM.getCode());
    }

    /**
     * 反查该司机名下进行中的作业单对应的任务ID。
     */
    private List<Long> findActiveTaskIdsByDriver(Long driverId) {
        LambdaQueryWrapper<DriverJob> query = new LambdaQueryWrapper<>();
        query.eq(DriverJob::getDriverId, driverId)
                .in(DriverJob::getStatus, DriverJobStatus.PENDING.getCode(),
                        DriverJobStatus.PROCESSING.getCode());
        List<DriverJob> jobs = driverJobMapper.selectList(query);
        if (jobs.isEmpty()) {
            return Collections.emptyList();
        }
        return jobs.stream()
                .map(DriverJob::getTaskTransportId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 按任务ID批量挂起（司机维度）；truckIdHint 非空时只处理挂在该车上的任务。
     *
     * @param withGrace true＝写 grace_until=now+30min（司机离岗宽限，到期未返岗转人工）
     */
    private int pauseByTaskIds(List<Long> taskIds, Long truckIdHint, String reason, boolean withGrace) {
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.in(TaskTransport::getId, taskIds)
                .in(TaskTransport::getStatus, activeTaskStatuses())
                .eq(TaskTransport::getReassignPending, 0)
                .set(TaskTransport::getReassignPending, 1)
                .set(TaskTransport::getPauseReason, StringUtils.left(StringUtils.trimToEmpty(reason), PAUSE_REASON_MAX))
                .set(TaskTransport::getUpdateTime, now);
        // 只在需要时写宽限：重复挂起已被 reassign_pending=0 条件挡住，这里 set null 也不会误清
        if (withGrace) {
            update.set(TaskTransport::getGraceUntil, now.plusMinutes(REASSIGN_GRACE_MINUTES));
        }
        if (truckIdHint != null) {
            update.eq(TaskTransport::getTruckId, truckIdHint);
        }
        return taskTransportMapper.update(null, update);
    }
}
