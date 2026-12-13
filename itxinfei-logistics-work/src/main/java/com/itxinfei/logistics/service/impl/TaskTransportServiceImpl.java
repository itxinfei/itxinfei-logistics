package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskAssignedStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskLoadingStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.service.ITaskTransportService;
import com.itxinfei.logistics.service.ITransportOrderTaskService;
import com.itxinfei.logistics.service.state.IStatusTransitionHistoryService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 干线运输任务表 服务实现类
 */
@Slf4j
@Service
public class TaskTransportServiceImpl extends
        ServiceImpl<TaskTransportMapper, TaskTransport> implements ITaskTransportService {

    @Autowired
    private TransportOrderFeign transportOrderFeign;

    @Autowired
    private OrderFeign orderFeign;

    @Autowired
    private ITransportOrderTaskService transportOrderTaskService;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    private IStatusTransitionHistoryService statusTransitionHistoryService;

    /**
     * 岗位ID常量（网关透传 stationid）
     */
    private static final Long STATION_DRIVER = 2L;
    private static final Long STATION_COURIER = 3L;

    /**
     * 业务类型-运输任务（work_status_transition_history.business_type：1运输任务）
     */
    private static final Integer BUSINESS_TYPE_TRANSPORT_TASK = 1;

    /**
     * 当前操作人ID：解析 userid 头为 Long；系统态无上下文时返回 null
     */
    private Long getCurrentOperatorId() {
        String userId = RequestContext.getUserId();
        if (StringUtils.isNotBlank(userId)) {
            try {
                return Long.parseLong(userId.trim());
            } catch (NumberFormatException ignored) {
                // 非法头值，返回 null
            }
        }
        return null;
    }

    /**
     * 当前操作人姓名：缺省 "system"
     */
    private String getCurrentOperatorName() {
        String userName = RequestContext.getUserName();
        return userName != null ? userName : "system";
    }

    /**
     * 当前操作人类型（operator_type）：1后台 2司机 3快递员；
     * 依据 stationid 映射：司机岗(2)→2，快递员岗(3)→3，其余内部人员→1；
     * 无 HTTP 上下文（异步/定时）返回 null。
     */
    private Integer getCurrentOperatorType() {
        Long stationId = RequestContext.getStationId();
        if (stationId == null) {
            return null;
        }
        if (STATION_DRIVER.equals(stationId)) {
            return 2;
        }
        if (STATION_COURIER.equals(stationId)) {
            return 3;
        }
        return 1;
    }

    @Override
    public TaskTransport saveTaskTransport(TaskTransport taskTransport) {
        // Long 雪花主键由 @TableId(ASSIGN_ID) 自动生成
        taskTransport.setCreateTime(LocalDateTime.now());
        taskTransport.setStatus(TransportTaskStatus.PENDING.getCode());
        taskTransport.setAssignedStatus(TransportTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
        taskTransport.setLoadingStatus(TransportTaskLoadingStatus.EMPTY.getCode());
        save(taskTransport);
        return taskTransport;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TaskTransport saveWithRelations(TaskTransport taskTransport, List<Long> transportOrderIds) {
        taskTransport.setCreateTime(LocalDateTime.now());
        taskTransport.setStatus(TransportTaskStatus.PENDING.getCode());
        taskTransport.setAssignedStatus(TransportTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
        taskTransport.setLoadingStatus(TransportTaskLoadingStatus.EMPTY.getCode());
        save(taskTransport);

        if (transportOrderIds != null && !transportOrderIds.isEmpty()) {
            List<TransportOrderTask> transportOrderTaskList = transportOrderIds.stream().map(transportOrderId -> {
                TransportOrderTask transportOrderTask = new TransportOrderTask();
                transportOrderTask.setTransportOrderId(transportOrderId);
                transportOrderTask.setTaskId(taskTransport.getId());
                return transportOrderTask;
            }).collect(Collectors.toList());
            transportOrderTaskService.batchSaveTransportOrder(transportOrderTaskList);
        }

        return taskTransport;
    }

    /**
     * 重写 updateById：status 发生变化时强制走 {@link StateTransitionValidator} 校验并留痕。
     *
     * <p>原先直接继承 MP 默认实现，管理端编辑、司机交付等路径可把 PENDING(1) 直接写成 COMPLETED(4)，
     * 绕过 1→2→3→4 合法链且不产生状态历史。此处统一收口；仅改非状态字段时不触发校验。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateById(TaskTransport entity) {
        if (entity == null || entity.getId() == null) {
            return super.updateById(entity);
        }
        TaskTransport current = getById(entity.getId());
        if (current == null) {
            log.warn("运输任务[{}]不存在，无法更新", entity.getId());
            return false;
        }
        Integer targetStatus = entity.getStatus();
        boolean statusChanging = targetStatus != null && !targetStatus.equals(current.getStatus());
        if (statusChanging
                && !stateTransitionValidator.validateTransportTaskTransition(current.getStatus(), targetStatus)) {
            log.error("运输任务状态非法流转被拒绝：id={}, {} -> {}", entity.getId(), current.getStatus(), targetStatus);
            throw new XfException("运输任务状态不允许从 " + current.getStatus() + " 变更为 " + targetStatus);
        }
        boolean updated = super.updateById(entity);
        if (updated && statusChanging) {
            statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, entity.getId(), String.valueOf(entity.getId()),
                current.getStatus(), targetStatus,
                getCurrentOperatorId(), getCurrentOperatorName(), getCurrentOperatorType(), "任务信息更新");
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateWithRelations(Long id, TaskTransportDTO dto, List<Long> transportOrderIds) {
        dto.setId(id);
        TaskTransport taskTransport = new TaskTransport();
        BeanUtils.copyProperties(dto, taskTransport);
        if (!updateById(taskTransport)) {
            return false;
        }

        // 关联关系按"显式传入才替换"语义处理：
        // PUT /transport-task/{id} 是部分更新接口（提货凭证、交付照片等只带少数字段），
        // 调用方的 DTO 里 transportOrderIds 常为 null；若无条件 del 再重插，会把任务-运单关联清空，
        // 导致后续按任务查运单为空、交付/派送整段静默跳过。故 null=不动关联，空列表=显式清空。
        if (transportOrderIds != null) {
            transportOrderTaskService.del(null, id);
            if (!transportOrderIds.isEmpty()) {
                List<TransportOrderTask> transportOrderTaskList = transportOrderIds.stream().map(transportOrderId -> {
                    TransportOrderTask transportOrderTask = new TransportOrderTask();
                    transportOrderTask.setTransportOrderId(transportOrderId);
                    transportOrderTask.setTaskId(id);
                    return transportOrderTask;
                }).collect(Collectors.toList());
                transportOrderTaskService.batchSaveTransportOrder(transportOrderTaskList);
            }
        }

        return true;
    }

    @Override
    public IPage<TaskTransport> findByPage(Integer page, Integer pageSize, Long id, Integer status) {
        Page<TaskTransport> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<TaskTransport> wrapper = new LambdaQueryWrapper<>();
        if (id != null) {
            wrapper.eq(TaskTransport::getId, id);
        }
        if (status != null) {
            wrapper.eq(TaskTransport::getStatus, status);
        }
        return page(iPage, wrapper);
    }

    @Override
    public List<TaskTransport> findAll(List<Long> ids, Long id, Integer status, TaskTransportDTO dto) {
        LambdaQueryWrapper<TaskTransport> wrapper = new LambdaQueryWrapper<>();
        if (ids != null && !ids.isEmpty()) {
            wrapper.in(TaskTransport::getId, ids);
        }
        if (id != null) {
            wrapper.eq(TaskTransport::getId, id);
        }
        if (status != null) {
            wrapper.eq(TaskTransport::getStatus, status);
        }
        if (dto != null && dto.getTruckId() != null) {
            wrapper.eq(TaskTransport::getTruckId, dto.getTruckId());
        }
        return list(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean depart(Long id) {
        if (id == null) {
            log.warn("发车确认失败：运输任务ID为空");
            return false;
        }

        TaskTransport taskTransport = getById(id);
        if (taskTransport == null) {
            log.warn("运输任务[{}]不存在", id);
            return false;
        }

        Integer targetStatus = TransportTaskStatus.PROCESSING.getCode();
        if (!stateTransitionValidator.validateTransportTaskTransition(taskTransport.getStatus(), targetStatus)) {
            log.error("运输任务[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                id, taskTransport.getStatus(), targetStatus);
            return false;
        }

        // 发车确认：状态 待执行(1)→进行中(2)
        LambdaUpdateWrapper<TaskTransport> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(TaskTransport::getId, id)
                .eq(TaskTransport::getStatus, TransportTaskStatus.PENDING.getCode())
                .set(TaskTransport::getStatus, targetStatus)
                .set(TaskTransport::getActualDepartureTime, LocalDateTime.now())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        boolean result = update(wrapper);
        if (result) {
            statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, id, String.valueOf(id),
                taskTransport.getStatus(), targetStatus,
                getCurrentOperatorId(), getCurrentOperatorName(), getCurrentOperatorType(), "发车确认"
            );
        }
        log.info("运输任务[{}]发车确认结果: {}", id, result ? "成功" : "失败");
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean arrive(Long id) {
        if (id == null) {
            log.warn("到达确认失败：运输任务ID为空");
            return false;
        }

        TaskTransport taskTransport = getById(id);
        if (taskTransport == null) {
            log.warn("运输任务[{}]不存在", id);
            return false;
        }

        Integer targetStatus = TransportTaskStatus.CONFIRM.getCode();
        if (!stateTransitionValidator.validateTransportTaskTransition(taskTransport.getStatus(), targetStatus)) {
            log.error("运输任务[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                id, taskTransport.getStatus(), targetStatus);
            return false;
        }

        // 到达确认：状态 进行中(2)→待确认(3)
        LambdaUpdateWrapper<TaskTransport> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(TaskTransport::getId, id)
                .eq(TaskTransport::getStatus, TransportTaskStatus.PROCESSING.getCode())
                .set(TaskTransport::getStatus, targetStatus)
                .set(TaskTransport::getActualArrivalTime, LocalDateTime.now())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        boolean result = update(wrapper);
        if (result) {
            statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, id, String.valueOf(id),
                taskTransport.getStatus(), targetStatus,
                getCurrentOperatorId(), getCurrentOperatorName(), getCurrentOperatorType(), "到达确认"
            );
        }
        log.info("运输任务[{}]到达确认结果: {}", id, result ? "成功" : "失败");
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deliver(Long id) {
        if (id == null) {
            log.warn("交付确认失败：运输任务ID为空");
            return false;
        }

        TaskTransport taskTransport = getById(id);
        if (taskTransport == null) {
            log.warn("运输任务[{}]不存在", id);
            return false;
        }

        Integer targetStatus = TransportTaskStatus.COMPLETED.getCode();
        if (!stateTransitionValidator.validateTransportTaskTransition(taskTransport.getStatus(), targetStatus)) {
            log.error("运输任务[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                id, taskTransport.getStatus(), targetStatus);
            return false;
        }

        // 交付确认：状态 待确认(3)→已完成(4)
        LambdaUpdateWrapper<TaskTransport> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(TaskTransport::getId, id)
                .eq(TaskTransport::getStatus, TransportTaskStatus.CONFIRM.getCode())
                .set(TaskTransport::getStatus, targetStatus)
                .set(TaskTransport::getActualDeliveryTime, LocalDateTime.now())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        boolean result = update(wrapper);
        if (result) {
            statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, id, String.valueOf(id),
                taskTransport.getStatus(), targetStatus,
                getCurrentOperatorId(), getCurrentOperatorName(), getCurrentOperatorType(), "交付确认"
            );
        }
        log.info("运输任务[{}]交付确认结果: {}", id, result ? "成功" : "失败");

        // 交付成功后触发运单/订单联动：跨服务写操作移出本地事务，提交后再执行（避免长事务），失败仅告警（D8）
        if (result) {
            final Long taskIdToSync = id;
            registerAfterCommit(() -> {
                try {
                    boolean synced = syncStatusOnComplete(taskIdToSync);
                    if (!synced) {
                        // D8：同步未完全成功时明确告警，避免“任务已完成但运单/订单未联动”被静默吞掉
                        log.error("运输任务[{}]交付后状态同步未完全成功，详见同步日志，需人工核查", taskIdToSync);
                    }
                } catch (Exception e) {
                    log.error("运输任务[{}]交付后状态同步失败", taskIdToSync, e);
                }
            });
        }

        return result;
    }

    /** 注册事务提交后回调；无事务时立即执行 */
    private void registerAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    @Override
    // 跨服务联动在事务提交后调用，不再开本地事务（原注解因同类自调用本就不生效）
    public boolean syncStatusOnComplete(Long id) {
        if (id == null) {
            log.warn("状态同步失败：运输任务ID为空");
            return false;
        }

        TaskTransport taskTransport = getById(id);
        if (taskTransport == null) {
            log.warn("运输任务[{}]不存在，无法同步状态", id);
            return false;
        }

        if (!TransportTaskStatus.COMPLETED.getCode().equals(taskTransport.getStatus())) {
            log.warn("运输任务[{}]未完成，无法同步状态，当前状态: {}", id, taskTransport.getStatus());
            return false;
        }

        try {
            // 通过中间表查询关联运单（关联字段 task_id = 当前运输任务）
            LambdaQueryWrapper<TransportOrderTask> queryWrapper = new LambdaQueryWrapper<>();
            queryWrapper.eq(TransportOrderTask::getTaskId, id);
            List<TransportOrderTask> links = transportOrderTaskService.list(queryWrapper);

            if (links == null || links.isEmpty()) {
                log.warn("运输任务[{}]未关联运单，无需同步", id);
                return true;
            }

            List<Long> transportOrderIds = links.stream()
                    .map(TransportOrderTask::getTransportOrderId)
                    .collect(Collectors.toList());
            log.info("运输任务[{}]关联{}个运单，开始同步状态", id, transportOrderIds.size());
            // ① 运单状态 → 到达终端网点(4)、调度状态 → 已调度(3)
            // D8：与下方订单侧 successCount/failCount 同口径收集失败明细，避免整段吞异常后无从核查
            List<Long> failedTransportOrderIds = new ArrayList<>();
            for (Long transportOrderId : transportOrderIds) {
                TransportOrderDTO orderDTO = new TransportOrderDTO();
                orderDTO.setStatus(TransportOrderStatus.ARRIVED_END.getCode());
                orderDTO.setSchedulingStatus(TransportOrderSchedulingStatus.SCHEDULED.getCode());
                try {
                    transportOrderFeign.updateById(transportOrderId, orderDTO);
                    log.info("更新运单[{}]状态为: 到达终端网点({})",
                        transportOrderId, TransportOrderStatus.ARRIVED_END.getCode());
                } catch (Exception e) {
                    failedTransportOrderIds.add(transportOrderId);
                    log.warn("更新运单[{}]状态为到达终端网点失败（状态流转或远程调用异常）", transportOrderId, e);
                }
            }

            // ② 订单状态 → 网点出库(7)。itxinfei-logistics-oms 尚未切库，OrderFeign/OrderDTO 仍是 String id 契约，
            //    故此处把 Long 订单ID转成 String 再调用；最终签收/拒收由快递员妥投确认。
            int successCount = 0;
            int failCount = 0;
            for (Long transportOrderId : transportOrderIds) {
                TransportOrderDTO transportOrder = transportOrderFeign.findById(transportOrderId);
                if (transportOrder != null && transportOrder.getOrderId() != null) {
                    try {
                        String omsOrderId = String.valueOf(transportOrder.getOrderId());
                        OrderDTO orderDTO = new OrderDTO();
                        orderDTO.setId(omsOrderId);
                        orderDTO.setStatus(OrderStatus.OUTLETS_EX_WAREHOUSE.getCode());
                        OrderDTO updated = orderFeign.updateById(omsOrderId, orderDTO);
                        if (updated != null) {
                            log.info("更新订单[{}]状态为网点出库({}), 关联运单[{}]",
                                omsOrderId, OrderStatus.OUTLETS_EX_WAREHOUSE.getCode(), transportOrderId);
                            successCount++;
                        } else {
                            log.warn("更新订单[{}]状态为网点出库失败（可能状态流转不合法），关联运单[{}]",
                                omsOrderId, transportOrderId);
                            failCount++;
                        }
                    } catch (Exception e) {
                        log.error("更新订单[{}]状态失败，关联运单[{}]", transportOrder.getOrderId(), transportOrderId, e);
                        failCount++;
                    }
                } else {
                    log.warn("运单[{}]未关联有效订单，跳过订单状态更新", transportOrderId);
                    failCount++;
                }
            }
            log.info("运输任务[{}]订单状态同步完成，成功:{}, 失败:{}", id, successCount, failCount);
            // D8：任一联动失败即返回 false，由调用方落 error 告警（dev 阶段先走日志告警，
            // 后续如需接 iot_alarm_record 人工上报通道再增强，不在此静默）
            if (!failedTransportOrderIds.isEmpty() || failCount > 0) {
                log.error("运输任务[{}]交付后状态同步存在失败：运单失败{}条{}，订单失败{}条，需人工核查",
                    id, failedTransportOrderIds.size(), failedTransportOrderIds, failCount);
                return false;
            }
            return true;

        } catch (Exception e) {
            log.error("运输任务[{}]状态同步失败", id, e);
            return false;
        }
    }
}
