package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.service.ITaskTransportService;
import com.itxinfei.logistics.service.ITransportOrderTaskService;
import com.itxinfei.logistics.service.loadplan.ITransportTaskReassignGraceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <p>
 * 运输任务
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("transport-task")
public class TransportTaskController {
    @Autowired
    private ITaskTransportService taskTransportService;
    @Autowired
    private ITransportOrderTaskService transportOrderTaskService;
    @Autowired
    private ITransportTaskReassignGraceService transportTaskReassignGraceService;

    /**
     * 新增运输任务
     *
     * @param dto 运输任务信息
     * @return 运输任务信息
     */
    @PostMapping("")
    public TaskTransportDTO save(@Valid @RequestBody TaskTransportDTO dto) {
        TaskTransport transportOrder = new TaskTransport();
        BeanUtils.copyProperties(dto, transportOrder);
        taskTransportService.saveWithRelations(transportOrder, dto.getTransportOrderIds());
        TaskTransportDTO result = new TaskTransportDTO();
        BeanUtils.copyProperties(transportOrder, result);
        result.setTransportOrderIds(dto.getTransportOrderIds());
        return result;
    }

    /**
     * 修改运输任务信息
     *
     * @param id  运输任务id
     * @param dto 运输任务信息
     * @return 运输任务信息
     */
    @PutMapping("/{id}")
    public TaskTransportDTO updateById(@PathVariable(name = "id") Long id, @RequestBody TaskTransportDTO dto) {
        taskTransportService.updateWithRelations(id, dto, dto.getTransportOrderIds());
        dto.setId(id);
        return dto;
    }

    /**
     * 到达确认（2 进行中 → 3 待确认；供 itxinfei-logistics-web-driver 交付前置调用）
     *
     * <p>为什么需要这个对外版本：运输任务状态机是 1→2→3→4，司机端"交付"要把任务写成 4（已交付），
     * 但交付前必须先有"到达确认"。此前 2→4 的直跳被 {@code StateTransitionValidator} 拒绝，
     * 司机点交付必然 500（"运输任务更新失败"）。GPS 到场打卡（{@link #internalArrive}）只覆盖
     * 装了终端的车辆，手机端交付没有可用入口，所以补这个 Feign 可达的到达确认。</p>
     *
     * <p>幂等：已是 3/4 直接返回成功，重复调用不报错。</p>
     */
    @PutMapping("/{id}/arrive")
    public Result arrive(@PathVariable(name = "id") Long id) {
        TaskTransport taskTransport = taskTransportService.getById(id);
        if (taskTransport == null) {
            return Result.error(400, "运输任务不存在");
        }
        Integer status = taskTransport.getStatus();
        if (TransportTaskStatus.CONFIRM.getCode().equals(status)
                || TransportTaskStatus.COMPLETED.getCode().equals(status)) {
            return Result.ok().put("data", true);
        }
        boolean arrived = taskTransportService.arrive(id);
        if (!arrived) {
            return Result.error(500, "到达确认失败：运输任务当前状态不允许确认到达");
        }
        return Result.ok().put("data", true);
    }

    /**
     * 获取运输任务分页数据
     *
     * @param dto 查询参数
     * @return 运输任务分页数据
     */
    @PostMapping("/page")
    public PageResponse<TaskTransportDTO> findByPage(@RequestBody TaskTransportDTO dto) {
        Integer page = 1;
        Integer pageSize = 10;
        List<TaskTransportDTO> dtoList = new ArrayList<>();
        Long total = 0L;
        Long pages = 0L;
        if (dto != null) {
            if (dto.getPage() != null) {
                page = dto.getPage();
            }
            if (dto.getPageSize() != null) {
                pageSize = dto.getPageSize();
            }
            IPage<TaskTransport> taskTransportIPage = taskTransportService.findByPage(page, pageSize, dto.getId(), dto.getStatus());
            taskTransportIPage.getRecords().forEach(taskTransport -> {
                TaskTransportDTO resultDto = new TaskTransportDTO();
                BeanUtils.copyProperties(taskTransport, resultDto);
                List<Long> transportOrderIds = new ArrayList<>();
                //查询运输任务与运单关系
                List<TransportOrderTask> transportOrderTaskList = transportOrderTaskService.findAll(null, taskTransport.getId());
                transportOrderIds.addAll(transportOrderTaskList.stream().map(TransportOrderTask::getTransportOrderId).collect(Collectors.toList()));
                resultDto.setTransportOrderIds(transportOrderIds);
                resultDto.setTransportOrderCount(resultDto.getTransportOrderIds().size());
                dtoList.add(resultDto);
            });
            total = taskTransportIPage.getTotal();
            pages = taskTransportIPage.getPages();
        }
        return PageResponse.<TaskTransportDTO>builder().items(dtoList).pagesize(pageSize).page(page).counts(total)
                .pages(pages).build();
    }

    /**
     * 获取运单列表
     *
     * @param dto 查询条件
     * @return 运单列表
     */
    @PostMapping("/list")
    public List<TaskTransportDTO> findAll(@RequestBody TaskTransportDTO dto) {
        return taskTransportService.findAll(dto.getIds(), dto.getId(), dto.getStatus(), dto).stream().map(taskTransport -> {
            TaskTransportDTO resultDto = new TaskTransportDTO();
            BeanUtils.copyProperties(taskTransport, resultDto);
            return resultDto;
        }).collect(Collectors.toList());
    }

    /**
     * 根据运单id或运输任务id获取运输任务列表
     *
     * @param transportOrderId 运单id
     * @param taskTransportId  运输任务id
     * @return 运输任务列表
     */
    @GetMapping("/listByOrderIdOrTaskId")
    public List<TaskTransportDTO> findAllByOrderIdOrTaskId(@RequestParam(name = "transportOrderId", required = false) Long transportOrderId,
                                                           @RequestParam(name = "taskTransportId", required = false) Long taskTransportId) {
        List<TransportOrderTask> transportOrderTaskList = transportOrderTaskService.findAll(transportOrderId, taskTransportId);
        List<Long> transportTaskIds = transportOrderTaskList.stream().map(TransportOrderTask::getTaskId).collect(Collectors.toList());
        List<TaskTransportDTO> dtoList = new ArrayList<>();
        if (transportTaskIds != null && transportTaskIds.size() > 0) {
            dtoList.addAll(taskTransportService.findAll(transportTaskIds, null, null, null).stream().map(taskTransport -> {
                TaskTransportDTO resultDto = new TaskTransportDTO();
                BeanUtils.copyProperties(taskTransport, resultDto);
                return resultDto;
            }).collect(Collectors.toList()));
        }
        return dtoList;
    }

    /**
     * 按运单 ID 批量获取运输任务（列表页预取，避免逐单调用 N+1）。
     */
    @PostMapping("/listByTransportOrderIds")
    public List<TaskTransportDTO> findAllByTransportOrderIds(@RequestBody List<Long> transportOrderIds) {
        // 空集合守卫：下游 findAll 无 WHERE 条件会全表扫描
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<TransportOrderTask> transportOrderTaskList = transportOrderTaskService.findAllByOrderIds(transportOrderIds);
        List<Long> transportTaskIds = transportOrderTaskList.stream().map(TransportOrderTask::getTaskId).collect(Collectors.toList());
        if (transportTaskIds.isEmpty()) {
            return new ArrayList<>();
        }
        return taskTransportService.findAll(transportTaskIds, null, null, null).stream().map(taskTransport -> {
            TaskTransportDTO resultDto = new TaskTransportDTO();
            BeanUtils.copyProperties(taskTransport, resultDto);
            return resultDto;
        }).collect(Collectors.toList());
    }

    /**
     * 根据id获取运输任务信息
     *
     * @param id 运输任务id
     * @return 运输任务信息
     */
    @GetMapping("/{id}")    public TaskTransportDTO findById(@PathVariable(name = "id") Long id) {
        TaskTransportDTO dto = new TaskTransportDTO();
        TaskTransport taskTransport = taskTransportService.getById(id);
        if (taskTransport != null) {
            BeanUtils.copyProperties(taskTransport, dto);
            List<Long> transportOrderIds = new ArrayList<>();
            List<TransportOrderTask> transportOrderTaskList = transportOrderTaskService.findAll(null, taskTransport.getId());
            transportOrderIds.addAll(transportOrderTaskList.stream().map(TransportOrderTask::getTransportOrderId).collect(Collectors.toList()));
            dto.setTransportOrderIds(transportOrderIds);
            dto.setTransportOrderCount(dto.getTransportOrderIds().size());
        } else {
            dto = null;
        }
        return dto;
    }

    /**
     * GPS 到场判定目标（《79》卡 H-3 / TRK-04，itxinfei-logistics-netty 专用）
     *
     * <p>给轨迹消费端拿"这张任务的终点在哪、是否已经打过卡"，用于 500m 半径判定。
     * 只回坐标与到达时间，不回订单/客户等业务字段——消费端不需要，也不该拿到。</p>
     */
    @GetMapping("/{id}/internal/arrival-target")
    public Result arrivalTarget(@PathVariable(name = "id") Long id) {
        TaskTransport taskTransport = taskTransportService.getById(id);
        if (taskTransport == null) {
            return Result.error(400, "运输任务不存在");
        }
        Map<String, Object> data = new HashMap<>(4);
        data.put("taskId", taskTransport.getId());
        data.put("deliverLongitude", taskTransport.getDeliverLongitude());
        data.put("deliverLatitude", taskTransport.getDeliverLatitude());
        data.put("actualArrivalTime", taskTransport.getActualArrivalTime());
        return Result.ok().put("data", data);
    }

    /**
     * GPS 到场自动打卡（《79》卡 H-3 / TRK-04；不替代 POD）
     *
     * <p>幂等：已有到达时间直接返回 false，不覆盖人工到达确认写入的时间。
     * 幂等键是 {@code actual_arrival_time IS NULL} 的条件更新，并发下只有一次生效。</p>
     */
    @PostMapping("/{id}/internal/arrive")
    public Result internalArrive(@PathVariable(name = "id") Long id) {
        boolean stamped = taskTransportService.markGpsArrival(id);
        return Result.ok().put("data", stamped);
    }

    /**
     * 司机本人车辆集合（C4 Step 2.1 轨迹归属，itxinfei-logistics-netty 专用，只读）。
     *
     * <p>netty 判定「这辆车的轨迹是不是这个司机本人的」时调本接口取归属车辆集合。
     * 只回 truck_id 列表，不回订单、客户等业务字段——判定归属够用即止。</p>
     *
     * @param userId 当前登录用户ID（网关注入的 userid 头）
     * @return truck_id 列表；userId 为空返回 400
     */
    @GetMapping("/internal/driver-truck-ids")
    public Result driverTruckIds(@RequestParam(name = "userId") Long userId) {
        if (userId == null) {
            return Result.error(400, "userId不能为空");
        }
        return Result.ok().put("data", taskTransportService.listTruckIdsByDriverUserId(userId));
    }

    /**
     * 超期在途任务扫描（《79》卡 H-2 / DSP-05 ETA，itxinfei-logistics-dispatch 专用）
     *
     * <p>返回"计划到达时间已过、却还没到达"的在途任务，供 dispatch 定时任务逐条调 netty
     * 落 ETA_DEVIATION 告警。此处<b>只读不改</b>：告警属轨迹域的表，由 netty 写；
     * 任务状态也不因"晚点"自动变化（晚点不是业务事件，人工确认到达才算）。</p>
     *
     * <p>返回字段刻意压到最小（任务ID/租户ID/车辆ID/计划到达/超时分钟），
     * 消费端只用来拼告警文案；其中 {@code tenantId} 是必须的——dispatch 侧逐条绑定租户后
     * 再调 netty，否则 netty 的 {@code iot_alarm_record} 会落进解析器回落值（租户 0）。</p>
     *
     * @param thresholdMinutes 超时阈值（分钟），空或非法时服务内部按默认 60 分钟兜底
     * @param limit            单次上限，空则按 500 兜底
     */
    @GetMapping("/internal/eta-overdue")
    public List<Map<String, Object>> etaOverdue(@RequestParam(name = "thresholdMinutes", required = false) Long thresholdMinutes,
                                                @RequestParam(name = "limit", required = false) Integer limit) {
        long threshold = thresholdMinutes == null ? 0L : thresholdMinutes;
        int size = limit == null ? 0 : limit;
        List<TaskTransport> overdue = taskTransportService.listEtaOverdue(threshold, size);
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> data = new ArrayList<>(overdue.size());
        for (TaskTransport task : overdue) {
            Map<String, Object> row = new HashMap<>(8);
            row.put("taskId", task.getId());
            row.put("tenantId", task.getTenantId());
            row.put("truckId", task.getTruckId());
            row.put("planArrivalTime", task.getPlanArrivalTime());
            row.put("delayMinutes", Duration.between(task.getPlanArrivalTime(), now).toMinutes());
            data.add(row);
        }
        return data;
    }

    /**
     * 改派宽限到期扫描（《85》批 16 第 9 步，itxinfei-logistics-dispatch 定时任务专用）。
     *
     * <p>捞「司机离岗已挂起、且 grace_until 已到期」的任务，供 dispatch 逐单登记调度异常单
     * 转人工。返回字段含登记所需的机构与货单：taskId / truckId / startOrgId / endOrgId /
     * pauseReason / graceUntil / orderIds。</p>
     *
     * @param limit 单次上限，空则按 500 兜底
     * @return 到期未返岗的挂起任务
     */
    @GetMapping("/internal/reassign-overdue")
    public List<Map<String, Object>> reassignOverdue(@RequestParam(name = "limit", required = false) Integer limit) {
        return transportTaskReassignGraceService.listOverdue(LocalDateTime.now(), limit);
    }

    /**
     * 改派挂起中任务列表（《85》批 22 · 管理端「改派联动」面板专用）。
     *
     * <p>与 {@link #reassignOverdue} 同源，但<b>不限宽限是否到期</b>：未到期宽限、无宽限的
     * 故障类挂起、以及已转人工待处理的都在内，供运营看全貌。{@code graceUntil} 为空即
     * 「无宽限」或「已转人工」。</p>
     *
     * @param limit 单次上限，空则按 500 兜底
     * @return 挂起中任务（taskId/truckId/起止机构/任务状态/原因/宽限时间/货单）
     */
    @GetMapping("/internal/reassign-pending")
    public List<Map<String, Object>> reassignPending(@RequestParam(name = "limit", required = false) Integer limit) {
        return transportTaskReassignGraceService.listPendingManual(limit);
    }

    /**
     * 标记某任务宽限期已处理（清 grace_until），避免下一轮重复扫描与重复登记。
     *
     * <p>幂等：只影响 grace_until 非空的挂起行；已处理过或已被人工改派清掉的返回 data=false。</p>
     *
     * @param id 运输任务id
     * @return data=true 表示确有更新
     */
    @PostMapping("/internal/reassign-handover/{id}")
    public Result reassignHandover(@PathVariable("id") Long id) {
        return Result.ok().put("data", transportTaskReassignGraceService.markHandoverDone(id));
    }
}
