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
import com.itxinfei.logistics.feign.CarrierPayableFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.mapper.DriverJobMapper;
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
import java.util.Collections;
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

    /** 承运商查询（《79》卡 D ①：按车牌反查承运商） */
    @Autowired
    private CarrierFeign carrierFeign;

    /** 车辆档案查询（取车牌号，外协车辆按车牌挂靠承运商） */
    @Autowired
    private TruckFeign truckFeign;

    /** 承运商应付归集（oms 侧负责金额口径与幂等） */
    @Autowired
    private CarrierPayableFeign carrierPayableFeign;

    @Autowired
    private ITransportOrderTaskService transportOrderTaskService;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    private IStatusTransitionHistoryService statusTransitionHistoryService;

    /** 司机作业单（C4 Step 2.1：查「登录用户名下作业单对应车辆」） */
    @Autowired
    private DriverJobMapper driverJobMapper;

    @Autowired
    private com.itxinfei.logistics.service.statesync.StateSyncService stateSyncService;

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
     * ETA 偏离默认阈值（分钟）：卡 H-2 要求阈值可外部化，
     * 调用方（dispatch）未传或传非法值时用此值兜底，避免"阈值=0"把全部在途任务误报成偏离。
     */
    private static final long DEFAULT_ETA_THRESHOLD_MINUTES = 60L;

    /**
     * ETA 偏离单次扫描上限：定时任务每轮最多处理这么多条，
     * 防止历史脏数据（大量长期未闭环任务）一次全量落告警把告警表打爆；
     * 超出部分下一轮继续（已落库的命中去重，不会重复提醒）。
     */
    private static final int MAX_ETA_SCAN_LIMIT = 500;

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
        // 乐观条件更新：WHERE 带上「当前状态」，并发下后到的一方影响 0 行即失败，
        // 不再出现后写静默覆盖先写（丢失更新）而双方都记一条状态历史的情况（R-work-003）
        int updated = baseMapper.update(entity, new LambdaUpdateWrapper<TaskTransport>()
                .eq(TaskTransport::getId, entity.getId())
                .eq(TaskTransport::getStatus, current.getStatus()));
        if (updated <= 0) {
            log.warn("运输任务[{}]更新冲突：提交时状态已被他人变更（期望 {}），本次未生效",
                    entity.getId(), current.getStatus());
        }
        if (updated > 0 && statusChanging) {
            statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, entity.getId(), String.valueOf(entity.getId()),
                current.getStatus(), targetStatus,
                getCurrentOperatorId(), getCurrentOperatorName(), getCurrentOperatorType(), "任务信息更新");
        }
        return updated > 0;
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
        if (result) {
            // 任务态联动（《79》卡 H-6 / CAP-02）：车已发车 → 任务中，调度端据此不再派它。
            // 跨服务写操作移出本地事务，提交后再执行（避免长事务，与 deliver 同口径）；失败仅告警，不回滚发车
            final Long truckIdToBusy = taskTransport.getTruckId();
            final Long taskIdToBusy = id;
            registerAfterCommit(() -> syncTruckTaskStatus(truckIdToBusy, 1, taskIdToBusy));
        }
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
    public boolean markGpsArrival(Long id) {
        if (id == null) {
            return false;
        }
        TaskTransport taskTransport = getById(id);
        if (taskTransport == null) {
            // 轨迹可能来自已删除/未同步的任务：静默跳过，避免消费线程反复重试
            log.debug("[GPS到场打卡] 运输任务[{}]不存在，跳过", id);
            return false;
        }
        if (taskTransport.getActualArrivalTime() != null) {
            // 已有到达时间（人工到达确认或先前的自动打卡）：幂等，不覆盖真实到达时间
            return false;
        }
        if (taskTransport.getDeliverLatitude() == null || taskTransport.getDeliverLongitude() == null) {
            // 没有终点坐标就没有"到场"可判定，属数据缺失而非异常
            log.debug("[GPS到场打卡] 运输任务[{}]缺终点坐标，跳过", id);
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        // 条件更新（actual_arrival_time IS NULL）保证并发下只写一次，后到的线程 update 影响 0 行
        LambdaUpdateWrapper<TaskTransport> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(TaskTransport::getId, id)
                .isNull(TaskTransport::getActualArrivalTime)
                .set(TaskTransport::getActualArrivalTime, now)
                .set(TaskTransport::getUpdateTime, now);
        boolean updated = update(wrapper);
        if (!updated) {
            return false;
        }
        // 落时间线：状态不变（前后状态同值），仅留"设备侧自动打卡"这条事实，供运营核对到场时间
        statusTransitionHistoryService.recordTransition(
                BUSINESS_TYPE_TRANSPORT_TASK, id, String.valueOf(id),
                taskTransport.getStatus(), taskTransport.getStatus(),
                0L, "GPS到场自动打卡", 1, "车辆进入终点半径自动打卡（不替代 POD）");
        log.info("[GPS到场打卡] 运输任务[{}]已写入实际到达时间 {}", id, now);
        return true;
    }

    @Override
    public List<TaskTransport> listEtaOverdue(long thresholdMinutes, int limit) {
        // 阈值兜底：定时任务的配置可能被误填成 0 或负数，那样会把"刚过计划时间"的任务全部报成偏离
        long safeThreshold = thresholdMinutes > 0 ? thresholdMinutes : DEFAULT_ETA_THRESHOLD_MINUTES;
        int safeLimit = limit > 0 && limit <= MAX_ETA_SCAN_LIMIT ? limit : MAX_ETA_SCAN_LIMIT;
        LocalDateTime boundary = LocalDateTime.now().minusMinutes(safeThreshold);
        List<TaskTransport> list = baseMapper.selectEtaOverdue(boundary, safeLimit);
        if (list == null || list.isEmpty()) {
            log.debug("[ETA偏离扫描] 阈值{}分钟，无超期在途任务", safeThreshold);
            return Collections.emptyList();
        }
        log.info("[ETA偏离扫描] 阈值{}分钟，命中{}条超期在途任务", safeThreshold, list.size());
        return list;
    }

    @Override
    public List<Long> listTruckIdsByDriverUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        // C4 Step 3：内部端点是匿名放行（无登录线程上下文），租户只能来自网关注入的请求头；
        // 走 TenantResolver 唯一入口，避免 TenantContextHolder 为空导致 SQL tenant_id=null 恒查空。
        Long tenantId = com.itxinfei.logistics.common.context.TenantResolver.getTenantId();
        List<Long> truckIds = driverJobMapper.selectTruckIdsByDriverUserId(tenantId, userId);
        return truckIds == null ? Collections.emptyList() : truckIds;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deliver(Long id) {        if (id == null) {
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
            final Long truckIdToFree = taskTransport.getTruckId();
            registerAfterCommit(() -> {
                // 任务态联动（《79》卡 H-6 / CAP-02）：车已交付完 → 空闲，可再被派单
                syncTruckTaskStatus(truckIdToFree, 0, taskIdToSync);
                try {
                    boolean synced = syncStatusOnComplete(taskIdToSync);
                    if (!synced) {
                        // D8：同步未完全成功时明确告警，避免“任务已完成但运单/订单未联动”被静默吞掉
                        log.error("运输任务[{}]交付后状态同步未完全成功，详见同步日志，需人工核查", taskIdToSync);
                    }
                } catch (Exception e) {
                    log.error("运输任务[{}]交付后状态同步失败", taskIdToSync, e);
                }
                // 承运商应付归集：与状态同步相互独立，前一步失败不影响这一步
                generateCarrierPayable(taskIdToSync);
            });
        }

        return result;
    }

    /**
     * 同步车辆任务态到 base 域（《79》卡 H-6 / CAP-02 状态联动）
     *
     * <p>口径：任务离场 → {@code task_status=1}（任务中）；任务交付完成 → {@code task_status=0}（空闲）。
     * 到达待确认阶段仍算"任务中"（车还在途/还没卸完），所以 arrive 不改状态。</p>
     *
     * <p><b>为什么吞异常只 warn</b>：任务态是"辅助标记"，用于调度端提示"这车在忙"。
     * 它失败不能让发车/交付这类主业务动作回滚——那才是真正的损失；
     * 下一次任务流转或人工改车况会自然纠正，属于可容忍的最终一致。</p>
     *
     * @param truckId    车辆 id（任务未派车时为 null，直接跳过）
     * @param taskStatus 1 任务中 / 0 空闲
     * @param taskId     运输任务 id（仅用于日志定位）
     */
    private void syncTruckTaskStatus(Long truckId, int taskStatus, Long taskId) {
        if (truckId == null) {
            // 未派车（如调度中/自提任务）没有车况可同步
            return;
        }
        try {
            truckFeign.updateTaskStatus(truckId, taskStatus);
            log.info("运输任务[{}]联动车辆[{}]任务态为{}", taskId, truckId, taskStatus == 1 ? "任务中" : "空闲");
        } catch (Exception e) {
            log.warn("运输任务[{}]联动车辆[{}]任务态失败（已降级，不影响主流程）", taskId, truckId, e);
        }
    }

    /**
     * 承运商应付归集（《79》卡 D ①）。
     *
     * <p>判定口径：FEAT-007 之后外协任务在确认时直接落 carrier_id，优先用它；为空时（FEAT-007 前建的存量任务）
     * 退回按车牌反查挂靠，兼容老数据。自有车队（无 carrier_id 且车牌查不到挂靠）不生成——那部分运力成本走司机结算，二者不能重复计。</p>
     *
     * <p>金额口径与幂等都在 oms 侧（yml 固定价过渡 + uk_tenant_tran），这里只负责把任务身份送过去；
     * 任何异常只告警，交付已完成，应付可事后按运输任务补生成。</p>
     *
     * @param taskId 运输任务 id
     */
    private void generateCarrierPayable(Long taskId) {
        try {
            TaskTransport task = getById(taskId);
            if (task == null || task.getTruckId() == null) {
                log.debug("运输任务[{}]无车辆信息，跳过承运商应付归集", taskId);
                return;
            }
            // FEAT-007：优先用任务上落的承运商（外协调度车）；车牌反查只作存量任务的兼容兜底
            Long carrierId = task.getCarrierId();
            String plate = null;
            if (carrierId == null) {
                com.itxinfei.logistics.DTO.truck.TruckDto truck =
                        truckFeign.fineById(String.valueOf(task.getTruckId()));
                if (truck == null || StringUtils.isBlank(truck.getLicensePlate())) {
                    log.warn("运输任务[{}]车辆[{}]档案缺车牌号，跳过承运商应付归集", taskId, task.getTruckId());
                    return;
                }
                plate = truck.getLicensePlate();
                carrierId = carrierFeign.carrierIdByPlate(plate);
                if (carrierId == null) {
                    log.info("运输任务[{}]车牌[{}]未挂靠外协承运商（自有车队），不生成承运商应付",
                            taskId, plate);
                    return;
                }
            }
            Object resp = carrierPayableFeign.generate(taskId, carrierId, task.getTruckId());
            log.info("运输任务[{}]承运商应付归集已提交: carrierId={}, plate={}, resp={}",
                    taskId, carrierId, plate, resp);
        } catch (Exception e) {
            log.error("运输任务[{}]承运商应付归集异常（交付不受影响，可事后补生成）", taskId, e);
        }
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

            // 委托 StateSyncService 统一执行：运单→ARRIVED_END(4)+SCHEDULED(3)、Order→OUTLETS_EX_WAREHOUSE(7)
            com.itxinfei.logistics.service.statesync.StateSyncResult result =
                    stateSyncService.onTransportTaskComplete(transportOrderIds);

            // D8：任一联动失败即返回 false，由调用方落 error 告警
            if (result.hasFailures()) {
                log.error("运输任务[{}]交付后状态同步存在失败：{}，需人工核查", id, result);
                return false;
            }
            return true;

        } catch (Exception e) {
            log.error("运输任务[{}]状态同步失败", id, e);
            return false;
        }
    }
}
