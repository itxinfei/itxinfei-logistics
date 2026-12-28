package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.service.loadplan.ITransportTaskReassignGraceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 在途改派宽限扫描服务实现（见接口注释）。
 *
 * @author itxinfei
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransportTaskReassignGraceServiceImpl implements ITransportTaskReassignGraceService {

    private final TaskTransportMapper taskTransportMapper;
    private final WorkLoadPlanOrderMapper workLoadPlanOrderMapper;

    @Override
    public List<Map<String, Object>> listOverdue(LocalDateTime now, Integer limit) {
        LocalDateTime at = now == null ? LocalDateTime.now() : now;
        int size = (limit == null || limit <= 0) ? DEFAULT_LIMIT : Math.min(limit, DEFAULT_LIMIT);

        LambdaQueryWrapper<TaskTransport> query = new LambdaQueryWrapper<>();
        // grace_until 非空才参与扫描：车辆故障类挂起没有宽限，交给人工直接处理
        query.eq(TaskTransport::getReassignPending, 1)
                .isNotNull(TaskTransport::getGraceUntil)
                .le(TaskTransport::getGraceUntil, at)
                .last("limit " + size);
        List<TaskTransport> tasks = taskTransportMapper.selectList(query);
        if (tasks.isEmpty()) {
            return new ArrayList<>();
        }

        List<Map<String, Object>> data = new ArrayList<>(tasks.size());
        for (TaskTransport task : tasks) {
            Map<String, Object> row = new HashMap<>(8);
            row.put("taskId", task.getId());
            row.put("truckId", task.getTruckId());
            row.put("startOrgId", task.getStartOrgId());
            row.put("endOrgId", task.getEndOrgId());
            row.put("pauseReason", task.getPauseReason());
            row.put("graceUntil", task.getGraceUntil());
            row.put("orderIds", listOrderIds(task.getId()));
            data.add(row);
        }
        log.warn("[改派宽限] 到期未返岗任务 {} 个（截至 {}）", data.size(), at);
        return data;
    }

    @Override
    public boolean markHandoverDone(Long taskId) {
        if (taskId == null) {
            return false;
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, taskId)
                .eq(TaskTransport::getReassignPending, 1)
                .isNotNull(TaskTransport::getGraceUntil)
                .set(TaskTransport::getGraceUntil, null)
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        boolean done = taskTransportMapper.update(null, update) > 0;
        if (done) {
            log.info("[改派宽限] 任务[{}]已转人工，宽限标志清除", taskId);
        }
        return done;
    }

    /** 该任务名下的货单ID（登记调度异常单按 orderId 逐单）；无清单返回空列表 */
    private List<Long> listOrderIds(Long taskId) {
        LambdaQueryWrapper<WorkLoadPlanOrder> query = new LambdaQueryWrapper<>();
        query.eq(WorkLoadPlanOrder::getTaskId, taskId);
        return workLoadPlanOrderMapper.selectList(query).stream()
                .map(WorkLoadPlanOrder::getOrderId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }
}
