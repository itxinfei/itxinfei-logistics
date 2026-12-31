package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.service.IAutoDispatchFallbackService;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <p>
 * 取件、派件任务
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("pickup-dispatch-task")
public class PickupDispatchTaskController {
    @Autowired
    private ITaskPickupDispatchService taskPickupDispatchService;
    @Autowired
    private IAutoDispatchFallbackService autoDispatchFallbackService;

    /**
     * 新增取派件任务
     *
     * @param dto 取派件任务信息
     * @return 取派件任务信息
     */
    @PostMapping("")
    public TaskPickupDispatchDTO save(@Valid @RequestBody TaskPickupDispatchDTO dto) {
        TaskPickupDispatch dispatch = new TaskPickupDispatch();
        BeanUtils.copyProperties(dto, dispatch);
        log.info("新增取派件任务:{}    {}", dto, dispatch);
        taskPickupDispatchService.saveTaskPickupDispatch(dispatch);
        TaskPickupDispatchDTO result = new TaskPickupDispatchDTO();
        BeanUtils.copyProperties(dispatch, result);
        return result;
    }

    /**
     * 修改取派件任务信息
     *
     * @param id  取派件任务id
     * @param dto 取派件任务信息
     * @return 取派件任务信息
     */
    @PutMapping("/{id}")
    public TaskPickupDispatchDTO updateById(@PathVariable(name = "id") Long id, @RequestBody TaskPickupDispatchDTO dto) {
        dto.setId(id);
        TaskPickupDispatch existing = taskPickupDispatchService.getById(id);
        if (existing == null) {
            throw new XfException("取派件任务不存在: " + id);
        }
        TaskPickupDispatch dispatch = new TaskPickupDispatch();
        BeanUtils.copyProperties(dto, dispatch);
        if (dispatch.getCourierId() != null) {
            dispatch.setAssignedStatus(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode());
        }
        // D7：状态流转非法时 ServiceImpl 返回 false，此处转异常快速失败（避免静默落库造成状态倒退）
        boolean updated = taskPickupDispatchService.updateById(dispatch);
        if (!updated) {
            throw new XfException("取派件任务状态流转非法: " + id);
        }
        return dto;
    }

    /**
     * 获取取派件任务分页数据
     *
     * @param dto 查询条件
     * @return 取派件分页数据
     */
    @PostMapping("/page")
    public PageResponse<TaskPickupDispatchDTO> findByPage(@RequestBody TaskPickupDispatchDTO dto) {
        if (dto.getPage() == null) {
            dto.setPage(1);
        }
        if (dto.getPageSize() == null) {
            dto.setPageSize(10);
        }
        TaskPickupDispatch queryTask = new TaskPickupDispatch();
        BeanUtils.copyProperties(dto, queryTask);
        IPage<TaskPickupDispatch> orderIPage = taskPickupDispatchService.findByPage(dto.getPage(), dto.getPageSize(), queryTask);
        List<TaskPickupDispatchDTO> dtoList = new ArrayList<>();
        orderIPage.getRecords().forEach(order -> {
            TaskPickupDispatchDTO resultDto = new TaskPickupDispatchDTO();
            BeanUtils.copyProperties(order, resultDto);
            dtoList.add(resultDto);
        });
        return PageResponse.<TaskPickupDispatchDTO>builder().items(dtoList).pagesize(dto.getPageSize()).page(dto.getPage()).counts(orderIPage.getTotal())
                .pages(orderIPage.getPages()).build();
    }

    /**
     * 获取取派件任务列表
     *
     * @param dto 查询条件
     * @return 取派件任务列表
     */
    @PostMapping("/list")
    public List<TaskPickupDispatchDTO> findAll(@RequestBody TaskPickupDispatchDTO dto) {
        TaskPickupDispatch queryTask = new TaskPickupDispatch();
        BeanUtils.copyProperties(dto, queryTask);
        return taskPickupDispatchService.findAll(dto.getIds(), dto.getOrderIds(), queryTask).stream().map(taskPickupDispatch -> {
            TaskPickupDispatchDTO resultDto = new TaskPickupDispatchDTO();
            BeanUtils.copyProperties(taskPickupDispatch, resultDto);
            return resultDto;
        }).collect(Collectors.toList());
    }

    /**
     * 根据id获取取派件任务信息
     *
     * @param id 任务Id
     * @return 任务详情
     */
    @GetMapping("/{id}")
    public TaskPickupDispatchDTO findById(@PathVariable(name = "id") Long id) {
        TaskPickupDispatchDTO dto = new TaskPickupDispatchDTO();
        TaskPickupDispatch dispatch = taskPickupDispatchService.getById(id);
        if (dispatch != null) {
            BeanUtils.copyProperties(dispatch, dto);
        } else {
            dto = null;
        }
        return dto;
    }

    /**
     * 根据订单id获取取派件任务信息
     *
     * @param orderId  订单Id
     * @param taskType 任务类型
     * @return 任务详情
     */
    @GetMapping("/orderId/{orderId}/{taskType}")
    public TaskPickupDispatchDTO findByOrderId(@PathVariable("orderId") Long orderId, @PathVariable("taskType") Integer taskType) {
        TaskPickupDispatchDTO dto = new TaskPickupDispatchDTO();

        LambdaQueryWrapper<TaskPickupDispatch> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(TaskPickupDispatch::getOrderId, orderId);
        wrapper.eq(TaskPickupDispatch::getTaskType, taskType);
        TaskPickupDispatch dispatch = taskPickupDispatchService.getOne(wrapper);
        if (dispatch != null) {
            BeanUtils.copyProperties(dispatch, dto);
        } else {
            dto = null;
        }
        return dto;
    }

    /**
     * 自动派兜底（D-43）：扫描超时未分配/待人工分配任务，按网点+负载自动指派。
     *
     * <p>本领域端点不带权限码（沿用本控制器风格），由管理端 BFF {@code pickup:update} 收口；
     * 定时任务直接调用 {@link IAutoDispatchFallbackService}，不经过本端点。</p>
     *
     * @param limit 本轮处理上限，默认 200、最大 500
     * @return 执行结果统计
     */
    @Operation(summary = "取派任务自动派兜底")
    @PostMapping("/auto-assign")
    public AutoDispatchResultDTO autoAssign(
            @RequestParam(value = "limit", required = false, defaultValue = "200") Integer limit) {
        int batch = (limit == null || limit <= 0) ? 200 : Math.min(limit, 500);
        log.info("手动触发取派任务自动派兜底，limit={}", batch);
        return autoDispatchFallbackService.scanAndAssign(batch);
    }

}
