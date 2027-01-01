package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
     * 快递员当前剩余末端停靠点（《109》末端 TSP）。
     *
     * <p>内部端点：供 netty 偏离检测与 dispatch TerminalRouteSolver 读计划顺序，
     * 无登录态校验但走 Same-Token（与 {@code /transport-task/internal/**} 同惯例）。
     * 返回顺序＝库内 {@code route_seq} 计划顺序，未排线的任务排在最后。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     * @return 剩余停靠点（含网点坐标，未维护坐标为 null）
     */
    @Operation(summary = "快递员剩余末端停靠点（内部）")
    @GetMapping("/internal/courier-route")
    public List<CourierRoutePointDTO> courierRoutePoints(@RequestParam("courierId") Long courierId) {
        return taskPickupDispatchService.listCourierRoutePoints(courierId);
    }

    /**
     * 回写快递员末端路线顺序与预计到达时间（《109》§4.3，内部）。
     *
     * <p>供 dispatch 求解出新的末端顺序后回写 {@code route_seq}/{@code planned_arrive_time}；
     * 只影响「顺序 + 预计到达」，不触碰任务状态机。无登录态校验但走 Same-Token
     * （与 {@code /internal/courier-route} 同惯例）。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     * @param points    新的顺序明细
     * @return 实际更新的任务数
     */
    @Operation(summary = "回写末端路线顺序（内部）")
    @PostMapping("/internal/route-plan")
    public Integer saveCourierRoutePlan(@RequestParam("courierId") Long courierId,
                                        @RequestBody List<TerminalRoutePlanPointDTO> points) {
        return taskPickupDispatchService.saveCourierRoutePlan(courierId, points);
    }

    /**
     * 入自提点：把派件任务置「已完成 + 已入自提点」（内部，幂等）。
     *
     * <p>内部端点，供 auth 的网点离线同步（《110》§2.2 INBOUND_ARRIVE）在恢复网络后
     * 补齐快递员端在线编排的第二步——在线走 {@code CourierController#pickupArrive}，
     * 那一步是「oms 写 pickup_arrive_time」+「work 置任务 COMPLETED / sign_status=已入自提点」，
     * 离线同步只做第一步会造成「已入库但任务没完成」的假成功，故这里补上第二步。
     * 无登录态校验但走 Same-Token（与 {@code /internal/courier-route} 同惯例）。</p>
     *
     * <p>幂等口径：已置过（COMPLETED + PICKUP_ARRIVED）直接返回成功，便于离线重试；
     * 任务已取消则拒绝，不把取消的任务改活。</p>
     *
     * @param id 派件任务id
     */
    /**
     * 按订单 + 任务类型查派件任务（内部，只暴露必要列）。
     *
     * <p>为什么不复用 {@code GET /orderId/{orderId}/{taskType}}：那一个是全字段查询 + 全字段回填 DTO，
     * 实体字段一多（如排线的 {@code route_seq}）而库里漏补列时整条查询 500；内部链路只需要
     * id / status / signStatus，不该被无关字段拖死。故单独开这个最小暴露端点。</p>
     *
     * @param orderId  订单主键
     * @param taskType 1=取件 2=派件
     * @return {@code {id, status, signStatus}}；无任务返回 null
     */
    @Operation(summary = "按订单查派件任务（内部，只返回必要列）")
    @GetMapping("/internal/by-order")
    public Map<String, Object> findInternalByOrder(@RequestParam("orderId") Long orderId,
                                                   @RequestParam("taskType") Integer taskType) {
        LambdaQueryWrapper<TaskPickupDispatch> query = new LambdaQueryWrapper<>();
        query.select(TaskPickupDispatch::getId, TaskPickupDispatch::getStatus, TaskPickupDispatch::getSignStatus)
                .eq(TaskPickupDispatch::getOrderId, orderId)
                .eq(TaskPickupDispatch::getTaskType, taskType)
                .orderByDesc(TaskPickupDispatch::getId)
                .last("LIMIT 1");
        TaskPickupDispatch task = taskPickupDispatchService.getOne(query, false);
        if (task == null) {
            return null;
        }
        Map<String, Object> result = new HashMap<>(4);
        result.put("id", task.getId());
        result.put("status", task.getStatus());
        result.put("signStatus", task.getSignStatus());
        return result;
    }

    @Operation(summary = "入自提点：派件任务置完成（内部，幂等）")
    @PutMapping("/internal/{id}/pickup-arrived")
    public Result pickupArrived(@PathVariable("id") Long id) {
        // 只查本端点关心的列：实体字段会随排线等功能持续增加（如 route_seq），
        // 全字段查询会把「库里还没补列」放大成 500，内部端点不该被无关字段拖死
        LambdaQueryWrapper<TaskPickupDispatch> query = new LambdaQueryWrapper<>();
        query.select(TaskPickupDispatch::getId, TaskPickupDispatch::getStatus, TaskPickupDispatch::getSignStatus)
                .eq(TaskPickupDispatch::getId, id);
        TaskPickupDispatch task = taskPickupDispatchService.getOne(query, false);
        if (task == null) {
            return Result.error(400, "派件任务不存在");
        }
        if (PickupDispatchTaskStatus.CANCELLED.getCode().equals(task.getStatus())) {
            return Result.error(400, "任务已取消，无法入自提点");
        }
        if (PickupDispatchTaskStatus.COMPLETED.getCode().equals(task.getStatus())) {
            if (PickupDispatchTaskSignStatus.PICKUP_ARRIVED.getCode().equals(task.getSignStatus())) {
                // 幂等：离线重试不重复写
                return Result.ok();
            }
            // 已完成但不是「已入自提点」（如已妥投/拒收/部分签收）：绝不能把签收状态改写成 3
            return Result.error(400, "任务已完成（签收状态非已入自提点），请勿重复入自提点");
        }
        TaskPickupDispatch update = new TaskPickupDispatch();
        update.setId(id);
        update.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
        update.setSignStatus(PickupDispatchTaskSignStatus.PICKUP_ARRIVED.getCode());
        update.setActualEndTime(LocalDateTime.now());
        update.setConfirmTime(LocalDateTime.now());
        boolean ok = taskPickupDispatchService.updateById(update);
        if (!ok) {
            log.error("入自提点（内部）失败：派件任务更新未生效 taskId={}", id);
            return Result.error(500, "派件任务更新失败");
        }
        log.info("入自提点（内部）成功 taskId={}", id);
        return Result.ok();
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

    /**
     * 抢单（DIS-01 / D-56）：同网点快递员抢领「待人工分配」任务。
     *
     * <p>快递员身份与所属网点由 BFF 从登录态取得后传入，本端点不做前端入参透传；
     * 并发安全由 Service 层条件更新（CAS）保证，冲突按 400 业务提示返回。</p>
     *
     * @param id        任务id
     * @param courierId 抢单快递员（sys_user.id）
     * @param orgId     快递员所属网点（sys_org.id）
     * @return Result（code=0 成功，data=抢单后的任务；code=400 业务拒绝）
     */
    @Operation(summary = "取派任务抢单")
    @PostMapping("/{id}/grab")
    public Result grab(@PathVariable("id") Long id,
                       @RequestParam("courierId") Long courierId,
                       @RequestParam("orgId") Long orgId) {
        try {
            TaskPickupDispatch task = taskPickupDispatchService.grab(id, courierId, orgId);
            TaskPickupDispatchDTO dto = new TaskPickupDispatchDTO();
            BeanUtils.copyProperties(task, dto);
            return Result.ok().put("data", dto);
        } catch (IllegalArgumentException e) {
            log.info("[抢单] 拒绝: id={}, courierId={}, orgId={}, msg={}", id, courierId, orgId, e.getMessage());
            return Result.error(400, e.getMessage());
        }
    }

}
