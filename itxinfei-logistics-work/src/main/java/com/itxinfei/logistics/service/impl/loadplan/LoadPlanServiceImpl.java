package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.LoadPlanOrderDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadScanEvent;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.loadplan.LoadScanEventType;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskAssignedStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskLoadingStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadScanEventMapper;
import com.itxinfei.logistics.service.ITransportOrderService;
import com.itxinfei.logistics.service.ITransportOrderTaskService;
import com.itxinfei.logistics.service.loadplan.ILoadPlanService;
import com.itxinfei.logistics.service.station.IStationOpsService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import javax.sql.DataSource;

/**
 * 配载方案服务实现（C8《77》§8.4~§8.8）
 *
 * <p>所有写操作均在 WORK 本地事务内推进；状态校验统一走 {@link StateTransitionValidator}。
 * Feign 关键结果一律判空：读不到订单/任务按不可配载处理，写失败直接抛 {@link XfException} 回滚。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Slf4j
@Service
public class LoadPlanServiceImpl extends ServiceImpl<WorkLoadPlanMapper, WorkLoadPlan>
        implements ILoadPlanService {

    private static final DateTimeFormatter PLAN_NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    /** 封签号前缀 */
    private static final String SEAL_PREFIX = "SL";
    /** 事件来源默认值 */
    private static final String CLIENT_SOURCE_DEFAULT = "DRIVER_PDA";

    @Autowired
    private WorkLoadPlanOrderMapper planOrderMapper;
    @Autowired
    private WorkLoadScanEventMapper scanEventMapper;
    @Autowired
    private TaskTransportMapper taskTransportMapper;
    @Autowired
    private TransportOrderMapper transportOrderMapper;
    @Autowired
    private DriverJobMapper driverJobMapper;
    @Autowired
    private ITransportOrderTaskService transportOrderTaskService;
    @Autowired
    private ITransportOrderService transportOrderService;
    @Autowired
    private TransportOrderFeign transportOrderFeign;
    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private DriverJobFeign driverJobFeign;
    @Autowired
    private StateTransitionValidator stateTransitionValidator;
    @Autowired
    private IStationOpsService stationOpsService;
    @Autowired
    private DataSource dataSource;
    /**
     * 人工确认禁派闸口（Q-X43）：与自动调度同一套禁派口径，防止人工确认绕过车检。
     */
    @Autowired
    private com.itxinfei.logistics.service.loadplan.LoadAdmissionGate loadAdmissionGate;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    /**
     * 当前操作人ID：解析 userid 头为 Long；系统态无上下文返回 null
     */
    private Long operatorId() {
        try {
            return Long.valueOf(RequestContext.getUserId());
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }

    // ==================== 确认方案 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoadPlanDTO confirm(LoadPlanConfirmDTO dto) {
        if (dto == null || dto.getOrders() == null || dto.getOrders().isEmpty()) {
            throw new XfException("清单明细不能为空", 400);
        }
        if (dto.getStartOrgId() == null || dto.getEndOrgId() == null) {
            throw new XfException("起始机构与目的机构不能为空", 400);
        }

        // 0) 禁派闸口（Q-X43）：人工确认也须复跑车辆/司机/证照检查，命中禁派项直接拒绝，
        //    不再产出配载方案。占用状态取「该车辆当前已被有效方案占用」（CONFIRMED/LOADING/SEALED/DEPARTED）。
        boolean occupied = dto.getTruckId() != null
                && listOccupiedTruckIds(java.util.List.of(dto.getTruckId())).contains(dto.getTruckId());
        loadAdmissionGate.checkOrThrow(dto.getTruckId(), dto.getDriverId(), dto.getCarrierId(), occupied);

        // 1) 复用已有运输任务（自动调度首跑已建），否则新建
        TaskTransport task = null;
        if (dto.getTaskId() != null) {
            task = taskTransportMapper.selectById(dto.getTaskId());
            if (task == null) {
                throw new XfException("运输任务不存在: " + dto.getTaskId(), 400);
            }
            // 同任务重复确认 → 幂等返回既有方案，不再重复建单（D3 口径）
            WorkLoadPlan existing = findActiveByTaskId(task.getId());
            if (existing != null) {
                log.info("运输任务[{}]已存在有效配载方案[{}]，重复确认幂等返回", task.getId(), existing.getId());
                return detail(existing.getId());
            }
        }

        // 2) 为每个订单创建或复用运单（同订单已有运单则复用）
        List<Long> transportOrderIds = new ArrayList<>();
        List<WorkLoadPlanOrder> planOrders = new ArrayList<>();
        int seq = 1;
        for (LoadPlanConfirmDTO.Item item : dto.getOrders()) {
            if (item.getOrderId() == null) {
                throw new XfException("清单行缺少订单ID", 400);
            }
            Long transportOrderId = item.getTransportOrderId();
            if (transportOrderId == null) {
                TransportOrder exist = transportOrderService.findByOrderId(item.getOrderId());
                if (exist != null) {
                    transportOrderId = exist.getId();
                } else {
                    TransportOrder to = new TransportOrder();
                    to.setOrderId(item.getOrderId());
                    transportOrderService.saveTransportOrder(to);
                    transportOrderId = to.getId();
                }
            }
            if (transportOrderId == null) {
                throw new XfException("订单[" + item.getOrderId() + "]运单创建失败");
            }
            transportOrderIds.add(transportOrderId);

            WorkLoadPlanOrder po = new WorkLoadPlanOrder();
            po.setTaskId(task == null ? null : task.getId());
            po.setTransportOrderId(transportOrderId);
            po.setOrderId(item.getOrderId());
            po.setPlannedQuantity(item.getQuantity() == null ? 0 : item.getQuantity());
            po.setPlannedWeight(zeroIfNull(item.getWeight()));
            po.setPlannedVolume(zeroIfNull(item.getVolume()));
            po.setLoadedQuantity(0);
            po.setLoadedWeight(BigDecimal.ZERO);
            po.setLoadedVolume(BigDecimal.ZERO);
            po.setUnloadedQuantity(0);
            po.setLoadSeq(item.getLoadSeq() == null ? seq : item.getLoadSeq());
            po.setUnloadSeq(0);
            po.setLoadStatus(0);
            po.setUnloadStatus(0);
            po.setManualConfirm(0);
            planOrders.add(po);
            seq++;
        }

        // 3) 汇总计划货量并按真实申报值重算（不信任前端汇总值）
        int plannedQty = 0;
        BigDecimal plannedWeight = BigDecimal.ZERO;
        BigDecimal plannedVolume = BigDecimal.ZERO;
        for (WorkLoadPlanOrder po : planOrders) {
            plannedQty += po.getPlannedQuantity();
            plannedWeight = plannedWeight.add(po.getPlannedWeight());
            plannedVolume = plannedVolume.add(po.getPlannedVolume());
        }
        if (plannedWeight.signum() <= 0 || plannedVolume.signum() <= 0) {
            throw new XfException("方案总重量/总体积必须为正数", 400);
        }

        // 4) 容量硬约束：单车总重/总体积不得超准载安全折算（无准载快照时拒绝确认，留待人工）
        BigDecimal allowableLoad = dto.getAllowableLoad();
        BigDecimal allowableVolume = dto.getAllowableVolume();
        if (allowableLoad == null || allowableLoad.signum() <= 0
                || allowableVolume == null || allowableVolume.signum() <= 0) {
            throw new XfException("车辆准载重量/体积缺失，无法确认配载方案，请转人工", 400);
        }
        BigDecimal weightSafetyFactor = dto.getWeightSafetyFactor() == null
                ? BigDecimal.valueOf(0.98) : dto.getWeightSafetyFactor();
        BigDecimal volumeFillFactor = dto.getVolumeFillFactor() == null
                ? BigDecimal.valueOf(0.85) : dto.getVolumeFillFactor();
        BigDecimal effectiveWeight = allowableLoad.multiply(weightSafetyFactor);
        BigDecimal effectiveVolume = allowableVolume.multiply(volumeFillFactor);
        if (plannedWeight.compareTo(effectiveWeight) > 0) {
            throw new XfException("方案总重量" + plannedWeight + "kg 超过车辆有效载重" + effectiveWeight + "kg", 400);
        }
        if (plannedVolume.compareTo(effectiveVolume) > 0) {
            throw new XfException("方案总体积" + plannedVolume + "m³ 超过车辆有效容积" + effectiveVolume + "m³", 400);
        }

        // 5) 复用或新建运输任务，并写入关联
        if (task == null) {
            TaskTransport entity = new TaskTransport();
            // 「生成运输任务」时刻即调度响应时长的终点（《55》B.1）；本表未配 MetaObjectHandler，
            // 不显式落值会写 NULL，导致该样本在度量链被静默剔除
            entity.setCreateTime(LocalDateTime.now());
            entity.setTripsId(dto.getTripsId());
            // FEAT-007：外协车把承运商落到任务上，供应付归集与结算（自有车为 null）
            entity.setCarrierId(dto.getCarrierId());
            entity.setStartOrgId(dto.getStartOrgId());
            entity.setEndOrgId(dto.getEndOrgId());
            entity.setTruckId(dto.getTruckId());
            entity.setPlanDepartureTime(dto.getPlanDepartureTime());
            // 起终点坐标（《79》卡 H-3）：到场自动打卡靠这两个坐标算"离终点多远"，
            // 派单方（web-manager / dispatch）按网点中心坐标透传，缺失则留空不影响建单
            entity.setPickupLongitude(dto.getPickupLongitude());
            entity.setPickupLatitude(dto.getPickupLatitude());
            entity.setDeliverLongitude(dto.getDeliverLongitude());
            entity.setDeliverLatitude(dto.getDeliverLatitude());
            taskTransportMapper.insert(entity);
            task = entity;
        } else if (dto.getDeliverLongitude() != null && task.getDeliverLongitude() == null) {
            // 复用旧任务（自动调度 D3 复用口径）时补写终点坐标：
            // 老任务多半是坐标未落库的存量数据，不补则到场判定对它永远 fail-open。
            // 只补空值，不覆盖已有坐标（人工改过终点的任务不能被派单覆盖回去）
            TaskTransport patch = new TaskTransport();
            patch.setId(task.getId());
            patch.setPickupLongitude(task.getPickupLongitude() == null ? dto.getPickupLongitude() : null);
            patch.setPickupLatitude(task.getPickupLatitude() == null ? dto.getPickupLatitude() : null);
            patch.setDeliverLongitude(dto.getDeliverLongitude());
            patch.setDeliverLatitude(dto.getDeliverLatitude());
            taskTransportMapper.updateById(patch);
            task.setDeliverLongitude(dto.getDeliverLongitude());
            task.setDeliverLatitude(dto.getDeliverLatitude());
            log.info("运输任务[{}]补写终点坐标: lng={}, lat={}",
                    task.getId(), dto.getDeliverLongitude(), dto.getDeliverLatitude());
        }
        // FEAT-007：复用旧任务时补写承运商（自动调度首建任务可能早于本功能，carrier_id 为空）。
        // 只补空值不覆盖，避免把人工改派的自有车/其他承运商冲掉。
        if (dto.getCarrierId() != null && task.getCarrierId() == null) {
            TaskTransport carrierPatch = new TaskTransport();
            carrierPatch.setId(task.getId());
            carrierPatch.setCarrierId(dto.getCarrierId());
            taskTransportMapper.updateById(carrierPatch);
            task.setCarrierId(dto.getCarrierId());
            log.info("运输任务[{}]补写承运商: carrierId={}", task.getId(), dto.getCarrierId());
        }
        Long taskId = task.getId();

        // 5.1) 清理同任务已取消的历史方案行：work_load_plan 上 uk_tenant_task(task_id) 唯一，
        //      只把状态置 CANCELLED 会让后续重配/重试插入新行时报唯一键冲突；
        //      CANCELLED 行已释放任务绑定且不参与任何在途业务，可直接物理删除其清单与主行
        List<WorkLoadPlan> cancelledPlans = baseMapper.selectList(new LambdaQueryWrapper<WorkLoadPlan>()
                .eq(WorkLoadPlan::getTaskId, taskId)
                .eq(WorkLoadPlan::getStatus, LoadPlanStatus.CANCELLED.getCode()));
        for (WorkLoadPlan cancelled : cancelledPlans) {
            // 必须真删：deleteById/delete 走 @TableLogic 只置 deleted=1，旧行仍占 uk_tenant_task(task_id)，
            // 随后 insert 新方案会撞唯一键并被 :355 的分支当成「并发重复确认」误报（R-work-001）
            planOrderMapper.physicalDeleteByPlanId(cancelled.getId());
            baseMapper.physicalDeleteById(cancelled.getId());
            log.info("清理任务[{}]下已取消的配载方案[{}]（物理删除），允许重新配载", taskId, cancelled.getPlanNo());
        }

        // 关联表（先清后插，保证同任务确认幂等后不残留旧关联）
        transportOrderTaskService.del(null, taskId);
        List<TransportOrderTask> links = new ArrayList<>();
        for (Long transportOrderId : transportOrderIds) {
            TransportOrderTask link = new TransportOrderTask();
            link.setTransportOrderId(transportOrderId);
            link.setTaskId(taskId);
            links.add(link);
        }
        transportOrderTaskService.batchSaveTransportOrder(links);

        // 6) 写方案主表
        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setPlanNo(generatePlanNo());
        plan.setTaskId(taskId);
        plan.setClassifyId(dto.getClassifyId());
        plan.setTransportLineId(dto.getTransportLineId());
        plan.setTripsId(dto.getTripsId());
        // FEAT-007：外协车把承运商落到方案主表，自有车队为 null（口径同 TaskTransport.carrierId）
        plan.setCarrierId(dto.getCarrierId());
        plan.setTruckId(dto.getTruckId());
        plan.setTruckTypeId(dto.getTruckTypeId());
        plan.setDriverId(dto.getDriverId());
        plan.setStartOrgId(dto.getStartOrgId());
        plan.setEndOrgId(dto.getEndOrgId());
        plan.setStatus(LoadPlanStatus.CONFIRMED.getCode());
        plan.setSource(dto.getSource() == null ? LoadPlanSource.MANUAL.getCode() : dto.getSource());
        plan.setAllowableLoad(allowableLoad);
        plan.setAllowableVolume(allowableVolume);
        plan.setMeasureLong(dto.getMeasureLong());
        plan.setMeasureWidth(dto.getMeasureWidth());
        plan.setMeasureHigh(dto.getMeasureHigh());
        plan.setWeightSafetyFactor(weightSafetyFactor);
        plan.setVolumeFillFactor(volumeFillFactor);
        plan.setPlannedQuantity(plannedQty);
        plan.setPlannedWeight(plannedWeight);
        plan.setPlannedVolume(plannedVolume);
        plan.setLoadedQuantity(0);
        plan.setLoadedWeight(BigDecimal.ZERO);
        plan.setLoadedVolume(BigDecimal.ZERO);
        plan.setUnloadedQuantity(0);
        plan.setWeightUtilization(utilization(plannedWeight, allowableLoad));
        plan.setVolumeUtilization(utilization(plannedVolume, allowableVolume));
        plan.setLoadingStatus(loadingStatus(plan));
        plan.setWaveNo(dto.getWaveNo());
        plan.setDockCode(dto.getDockCode());
        plan.setPlanDepartureTime(dto.getPlanDepartureTime());
        plan.setConfirmedBy(operatorId());
        plan.setConfirmTime(LocalDateTime.now());
        plan.setRemark(dto.getRemark());
        try {
            baseMapper.insert(plan);
        } catch (DuplicateKeyException dup) {
            // uk_tenant_task(task_id)：两个事务可同时通过上面的 findActiveByTaskId 预检，
            // 后插的一方撞唯一键。视为并发重复确认，回读既有方案幂等返回，不整单回滚成 500。
            WorkLoadPlan concurrent = findActiveByTaskId(taskId);
            if (concurrent != null) {
                log.info("运输任务[{}]并发确认配载方案，幂等返回既有方案[{}]", taskId, concurrent.getPlanNo());
                return detail(concurrent.getId());
            }
            throw new XfException("该运输任务已生成配载方案，请刷新后查看", 400);
        }

        // 7) 回写清单行 planId/taskId（uk_tenant_plan_order：同 plan 内 transportOrderId 去重）
        Map<Long, WorkLoadPlanOrder> distinctOrders = new LinkedHashMap<>();
        for (WorkLoadPlanOrder po : planOrders) {
            distinctOrders.putIfAbsent(po.getTransportOrderId(), po);
        }
        for (WorkLoadPlanOrder po : distinctOrders.values()) {
            po.setPlanId(plan.getId());
            po.setTaskId(taskId);
            try {
                planOrderMapper.insert(po);
            } catch (DuplicateKeyException dup) {
                // 重复说明并发方已写入同一清单行，跳过即等效成功，不能整单回滚
                log.info("方案清单行并发写入触发唯一键（已存在，跳过）: planId={}, transportOrderId={}",
                        po.getPlanId(), po.getTransportOrderId());
            }
        }

        // 8) 已确认司机时创建司机作业单
        if (dto.getDriverId() != null) {
            DriverJob job = new DriverJob();
            job.setDriverId(dto.getDriverId());
            job.setTaskTransportId(taskId);
            job.setStartOrgId(dto.getStartOrgId());
            job.setEndOrgId(dto.getEndOrgId());
            job.setPlanDepartureTime(dto.getPlanDepartureTime());
            job.setStatus(DriverJobStatus.PENDING.getCode());
            // 本表无自动填充（未配 MetaObjectHandler），内部建单入口须自带时间，否则落库为 NULL
            LocalDateTime jobNow = LocalDateTime.now();
            job.setCreateTime(jobNow);
            job.setUpdateTime(jobNow);
            driverJobMapper.insert(job);
        }

        // 9) 回写运输任务 plan_id 与装载指标
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, taskId)
                .set(TaskTransport::getPlanId, plan.getId())
                .set(TaskTransport::getPlannedQuantity, plannedQty)
                .set(TaskTransport::getPlannedWeight, plannedWeight)
                .set(TaskTransport::getPlannedVolume, plannedVolume)
                .set(TaskTransport::getLoadedQuantity, 0)
                .set(TaskTransport::getLoadedWeight, BigDecimal.ZERO)
                .set(TaskTransport::getLoadedVolume, BigDecimal.ZERO)
                .set(TaskTransport::getWeightUtilization, plan.getWeightUtilization())
                .set(TaskTransport::getVolumeUtilization, plan.getVolumeUtilization())
                .set(TaskTransport::getLoadingStatus, plan.getLoadingStatus())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        if (dto.getTruckId() != null) {
            update.set(TaskTransport::getTruckId, dto.getTruckId());
        }
        taskTransportMapper.update(null, update);

        log.info("配载方案[{}]确认完成：任务[{}] 车辆[{}] 司机[{}] 货量 {}件/{}kg/{}m³",
                plan.getPlanNo(), taskId, dto.getTruckId(), dto.getDriverId(),
                plannedQty, plannedWeight, plannedVolume);

        LoadPlanDTO result = detail(plan.getId());

        // 10) 运单调度状态 → 已调度：跨服务写操作移出本地事务，提交后执行（避免长事务占用连接，
        //     以及「远程已改/本地回滚」双向不一致）；失败仅告警 + 人工核查（D8）。
        final List<Long> orderIdsToSync = new ArrayList<>(transportOrderIds);
        registerAfterCommit(() -> syncTransportOrderSchedule(orderIdsToSync));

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

    /** 事务提交后回写运单调度状态；单条失败不阻断其余，逐条告警待人工核查 */
    private void syncTransportOrderSchedule(List<Long> transportOrderIds) {
        for (Long transportOrderId : transportOrderIds) {
            try {
                TransportOrderDTO updateDto = new TransportOrderDTO();
                updateDto.setId(transportOrderId);
                updateDto.setSchedulingStatus(TransportOrderSchedulingStatus.SCHEDULED.getCode());
                transportOrderFeign.updateById(transportOrderId, updateDto);
            } catch (Exception e) {
                log.error("[装载确认] 回写运单[{}]调度状态失败，需人工核查（本地配载已提交）: {}",
                        transportOrderId, e.getMessage(), e);
            }
        }
    }

    // ==================== 查询 ====================

    @Override
    public LoadPlanDTO detail(Long id) {
        WorkLoadPlan plan = baseMapper.selectById(id);
        if (plan == null) {
            throw new XfException("配载方案不存在: " + id, 400);
        }
        LoadPlanDTO dto = new LoadPlanDTO();
        BeanUtils.copyProperties(plan, dto);
        dto.setOrders(listOrders(id));
        return dto;
    }

    @Override
    public Page<WorkLoadPlan> page(Integer page, Integer pageSize, LoadPlanQueryDTO query) {
        int p = page == null || page < 1 ? 1 : page;
        int ps = pageSize == null || pageSize < 1 ? 10 : pageSize;
        Page<WorkLoadPlan> iPage = new Page<>(PageQuery.normalizePage(p, ps), PageQuery.normalizeSize(p, ps));
        LambdaQueryWrapper<WorkLoadPlan> wrapper = new LambdaQueryWrapper<>();
        if (query != null) {
            if (query.getStatus() != null) {
                wrapper.eq(WorkLoadPlan::getStatus, query.getStatus());
            }
            if (query.getTruckId() != null) {
                wrapper.eq(WorkLoadPlan::getTruckId, query.getTruckId());
            }
            if (query.getDriverId() != null) {
                wrapper.eq(WorkLoadPlan::getDriverId, query.getDriverId());
            }
            if (query.getStartOrgId() != null) {
                wrapper.eq(WorkLoadPlan::getStartOrgId, query.getStartOrgId());
            }
            if (query.getEndOrgId() != null) {
                wrapper.eq(WorkLoadPlan::getEndOrgId, query.getEndOrgId());
            }
            if (StringUtils.isNotBlank(query.getPlanNo())) {
                wrapper.like(WorkLoadPlan::getPlanNo, query.getPlanNo().trim());
            }
            if (query.getTaskId() != null) {
                wrapper.eq(WorkLoadPlan::getTaskId, query.getTaskId());
            }
            if (query.getSource() != null) {
                wrapper.eq(WorkLoadPlan::getSource, query.getSource());
            }
        }
        wrapper.orderByDesc(WorkLoadPlan::getId);
        return baseMapper.selectPage(iPage, wrapper);
    }

    @Override
    public WorkLoadPlan findByTaskId(Long taskId) {
        if (taskId == null) {
            return null;
        }
        List<WorkLoadPlan> plans = baseMapper.selectList(new LambdaQueryWrapper<WorkLoadPlan>()
                .eq(WorkLoadPlan::getTaskId, taskId)
                .ne(WorkLoadPlan::getStatus, LoadPlanStatus.CANCELLED.getCode())
                .orderByDesc(WorkLoadPlan::getId));
        return plans.isEmpty() ? null : plans.get(0);
    }

    @Override
    public Map<String, Object> activeOccupancy(Long truckId, Long driverId) {
        Map<String, Object> result = new HashMap<>();
        List<WorkLoadPlan> active = baseMapper.selectList(new LambdaQueryWrapper<WorkLoadPlan>()
                .in(WorkLoadPlan::getStatus, List.of(
                        LoadPlanStatus.CONFIRMED.getCode(),
                        LoadPlanStatus.LOADING.getCode(),
                        LoadPlanStatus.SEALED.getCode(),
                        LoadPlanStatus.DEPARTED.getCode()))
                .isNotNull(WorkLoadPlan::getTruckId)
                .ne(WorkLoadPlan::getTruckId, 0L)
                .orderByDesc(WorkLoadPlan::getId));
        long count = active.stream()
                .filter(p -> (truckId == null || truckId.equals(p.getTruckId()))
                        && (driverId == null || driverId.equals(p.getDriverId())))
                .count();
        result.put("truckId", truckId);
        result.put("driverId", driverId);
        result.put("count", count);
        return result;
    }

    @Override
    public List<Long> listOccupiedTruckIds(List<Long> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<WorkLoadPlan> active = baseMapper.selectList(new LambdaQueryWrapper<WorkLoadPlan>()
                .select(WorkLoadPlan::getTruckId)
                .in(WorkLoadPlan::getStatus, List.of(
                        LoadPlanStatus.CONFIRMED.getCode(),
                        LoadPlanStatus.LOADING.getCode(),
                        LoadPlanStatus.SEALED.getCode(),
                        LoadPlanStatus.DEPARTED.getCode()))
                .in(WorkLoadPlan::getTruckId, truckIds));
        return active.stream().map(WorkLoadPlan::getTruckId).toList();
    }

    // ==================== 调整 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean adjust(Long id, LoadPlanAdjustDTO dto) {
        WorkLoadPlan plan = requirePlan(id);
        requireStatus(plan, LoadPlanStatus.CONFIRMED, "仅已确认方案可调整清单");
        if (dto == null || dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new XfException("调整清单不能为空", 400);
        }

        List<WorkLoadPlanOrder> orders = listOrdersEntity(id);
        Map<Long, WorkLoadPlanOrder> byTransportOrder = new HashMap<>();
        for (WorkLoadPlanOrder po : orders) {
            byTransportOrder.put(po.getTransportOrderId(), po);
        }

        int seq = 1;
        for (LoadPlanAdjustDTO.Item item : dto.getItems()) {
            WorkLoadPlanOrder po = item.getTransportOrderId() == null ? null
                    : byTransportOrder.get(item.getTransportOrderId());
            if (po == null) {
                throw new XfException("清单行不存在（运单[" + item.getTransportOrderId() + "]不在本方案内）", 400);
            }
            po.setPlannedQuantity(item.getQuantity() == null ? po.getPlannedQuantity() : item.getQuantity());
            po.setPlannedWeight(item.getWeight() == null ? po.getPlannedWeight() : BigDecimal.valueOf(item.getWeight()));
            po.setPlannedVolume(item.getVolume() == null ? po.getPlannedVolume() : BigDecimal.valueOf(item.getVolume()));
            po.setLoadSeq(item.getLoadSeq() == null ? seq : item.getLoadSeq());
            planOrderMapper.updateById(po);
            seq++;
        }

        recalcPlan(id);
        log.info("配载方案[{}]清单调整完成", plan.getPlanNo());
        return true;
    }

    // ==================== 扫码 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean scan(Long id, LoadPlanScanDTO dto) {
        WorkLoadPlan plan = requirePlan(id);
        if (dto == null || dto.getEventType() == null || dto.getTransportOrderId() == null) {
            throw new XfException("扫码参数不完整（eventType/transportOrderId 必填）", 400);
        }
        LoadScanEventType eventType = LoadScanEventType.lookup(dto.getEventType());
        if (eventType == null) {
            throw new XfException("未知扫码事件类型: " + dto.getEventType(), 400);
        }
        // 装车：CONFIRMED/LOADING；卸车：已封签/已发车/已卸车（到车后补扫需放行）
        boolean loading = LoadScanEventType.LOAD.getCode().equals(eventType.getCode());
        if (loading) {
            requireStatusIn(plan, List.of(LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING), "当前方案状态不允许装车扫码");
        } else {
            requireStatusIn(plan,
                    List.of(LoadPlanStatus.SEALED, LoadPlanStatus.DEPARTED, LoadPlanStatus.UNLOADED),
                    "当前方案状态不允许卸车扫码");
        }

        WorkLoadPlanOrder orderRow = planOrderMapper.selectOne(new LambdaQueryWrapper<WorkLoadPlanOrder>()
                .eq(WorkLoadPlanOrder::getPlanId, id)
                .eq(WorkLoadPlanOrder::getTransportOrderId, dto.getTransportOrderId())
                .last("limit 1"));
        if (orderRow == null) {
            saveEvent(plan, dto, WorkLoadScanEvent.RESULT_FAIL, null);
            throw new XfException("运单[" + dto.getTransportOrderId() + "]不属于本配载方案", 400);
        }

        // 幂等：重复扫同类型即返回成功，标记 result=3，不重复累加
        if (loading && Integer.valueOf(WorkLoadPlanOrder.STATUS_DONE).equals(orderRow.getLoadStatus())) {
            saveEvent(plan, dto, WorkLoadScanEvent.RESULT_DUPLICATE, orderRow);
            log.info("运单[{}]重复装车扫码，幂等跳过", dto.getTransportOrderId());
            return true;
        }
        if (!loading && Integer.valueOf(WorkLoadPlanOrder.STATUS_DONE).equals(orderRow.getUnloadStatus())) {
            saveEvent(plan, dto, WorkLoadScanEvent.RESULT_DUPLICATE, orderRow);
            log.info("运单[{}]重复卸车扫码，幂等跳过", dto.getTransportOrderId());
            return true;
        }

        // 条件写：带旧状态条件 + 影响行数校验，防并发丢失更新；重量用 SQL 原子累加（P1-#7）
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<WorkLoadPlanOrder> update = new LambdaUpdateWrapper<WorkLoadPlanOrder>()
                .eq(WorkLoadPlanOrder::getId, orderRow.getId());
        if (loading) {
            update.eq(WorkLoadPlanOrder::getLoadStatus, orderRow.getLoadStatus())
                    .set(WorkLoadPlanOrder::getLoadStatus, WorkLoadPlanOrder.STATUS_DONE)
                    .set(WorkLoadPlanOrder::getLoadedQuantity,
                            dto.getQuantity() == null ? orderRow.getPlannedQuantity() : dto.getQuantity())
                    .set(WorkLoadPlanOrder::getLoadedBy, operatorId())
                    .set(WorkLoadPlanOrder::getLoadedTime, now);
            BigDecimal weightDelta = zeroIfNull(dto.getWeight());
            if (weightDelta.signum() != 0) {
                update.setSql("loaded_weight = IFNULL(loaded_weight, 0) + {0}", weightDelta);
            }
            BigDecimal volumeDelta = zeroIfNull(dto.getVolume());
            if (volumeDelta.signum() != 0) {
                update.setSql("loaded_volume = IFNULL(loaded_volume, 0) + {0}", volumeDelta);
            }
        } else {
            update.eq(WorkLoadPlanOrder::getUnloadStatus, orderRow.getUnloadStatus())
                    .set(WorkLoadPlanOrder::getUnloadStatus, WorkLoadPlanOrder.STATUS_DONE)
                    .set(WorkLoadPlanOrder::getUnloadedQuantity,
                            dto.getQuantity() == null ? orderRow.getPlannedQuantity() : dto.getQuantity())
                    .set(WorkLoadPlanOrder::getUnloadedBy, operatorId())
                    .set(WorkLoadPlanOrder::getUnloadedTime, now);
        }
        if (!Integer.valueOf(1).equals(planOrderMapper.update(null, update))) {
            throw new XfException("该运单扫描状态已被其它请求变更，请刷新后重试", 400);
        }

        saveEvent(plan, dto, WorkLoadScanEvent.RESULT_SUCCESS, orderRow);

        // 首次装车 → 方案 CONFIRMED → LOADING
        if (loading && LoadPlanStatus.CONFIRMED.getCode().equals(plan.getStatus())) {
            transitionPlan(plan, LoadPlanStatus.LOADING.getCode());
        }
        // ASS-04② 装载结果回写运单装载状态：装车扫码成功即置运单已装车（LOADED），
        // 提交后执行避免本地事务内跨服务写；失败只告警，发运 syncDepartureRemoteState 会兜底回写。
        // 卸车不在此回写（到达/签收链路已有 arrival 推进运单），人工豁免行也不置已装车。
        if (loading) {
            registerAfterCommit(() -> syncTransportOrderLoaded(plan.getId(), dto.getTransportOrderId()));
        }
        recalcPlan(id);
        return true;
    }

    // ==================== 封签 / 解封 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean seal(Long id, LoadPlanSealDTO dto) {
        WorkLoadPlan plan = requirePlan(id);
        // 与统一状态机同口径校验（CONFIRMED/LOADING → SEALED），不再自守一套 requireStatusIn
        if (!stateTransitionValidator.validateLoadPlanTransition(plan.getStatus(), LoadPlanStatus.SEALED.getCode())) {
            throw new XfException("仅已确认/装车中方案可封签，当前状态: " + plan.getStatus(), 400);
        }

        List<WorkLoadPlanOrder> orders = listOrdersEntity(id);
        List<Long> missing = new ArrayList<>();
        for (WorkLoadPlanOrder po : orders) {
            boolean ok = Integer.valueOf(WorkLoadPlanOrder.STATUS_DONE).equals(po.getLoadStatus())
                    || Integer.valueOf(WorkLoadPlanOrder.STATUS_MANUAL_EXEMPT).equals(po.getLoadStatus());
            if (!ok) {
                missing.add(po.getTransportOrderId());
            }
            if (Integer.valueOf(WorkLoadPlanOrder.STATUS_MANUAL_EXEMPT).equals(po.getLoadStatus())
                    && StringUtils.isBlank(po.getExceptionCode())) {
                throw new XfException("人工豁免的清单行必须填写异常码（运单[" + po.getTransportOrderId() + "]）", 400);
            }
        }
        if (!missing.isEmpty()) {
            throw new XfException("存在未完成装车的运单，不能封签：" + missing, 400);
        }

        String sealNo = dto != null && StringUtils.isNotBlank(dto.getSealNo())
                ? dto.getSealNo() : generateSealNo();

        LambdaUpdateWrapper<WorkLoadPlan> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlan::getId, id)
                .eq(WorkLoadPlan::getStatus, plan.getStatus())
                .set(WorkLoadPlan::getStatus, LoadPlanStatus.SEALED.getCode())
                .set(WorkLoadPlan::getSealNo, sealNo)
                .set(WorkLoadPlan::getSealedBy, operatorId())
                .set(WorkLoadPlan::getSealedTime, LocalDateTime.now())
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        if (dto != null && StringUtils.isNotBlank(dto.getRemark())) {
            update.set(WorkLoadPlan::getRemark, dto.getRemark());
        }
        if (!Integer.valueOf(1).equals(baseMapper.update(null, update))) {
            throw new XfException("方案状态已变化，请刷新后重试", 400);
        }

        // 同步运输任务封签号
        syncTaskLoadFields(plan);
        log.info("配载方案[{}]封签完成，封签号[{}]", plan.getPlanNo(), sealNo);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unseal(Long id, String remark) {
        WorkLoadPlan plan = requirePlan(id);
        if (LoadPlanStatus.DEPARTED.getCode().equals(plan.getStatus())) {
            throw new XfException("方案已发车，不允许解封", 400);
        }
        requireStatus(plan, LoadPlanStatus.SEALED, "仅已封签方案可解封");
        // 先清封签（仍按 SEALED 做 CAS），再流转到 LOADING；反序会因状态已变成 LOADING
        // 导致清封签条件必然 0 行、整个解封事务回滚——即解封接口对任何方案都必定报「状态已变化」
        LambdaUpdateWrapper<WorkLoadPlan> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlan::getId, id)
                .eq(WorkLoadPlan::getStatus, LoadPlanStatus.SEALED.getCode())
                .set(WorkLoadPlan::getSealNo, null)
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        if (StringUtils.isNotBlank(remark)) {
            update.set(WorkLoadPlan::getRemark, remark);
        }
        if (!Integer.valueOf(1).equals(baseMapper.update(null, update))) {
            throw new XfException("方案状态已变化，请刷新后重试", 400);
        }
        transitionPlan(plan, LoadPlanStatus.LOADING.getCode());
        log.info("配载方案[{}]发车前解封", plan.getPlanNo());
        return true;
    }

    // ==================== 人工豁免 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean manualConfirm(Long id, Long transportOrderId, String exceptionCode, String exceptionRemark) {
        WorkLoadPlan plan = requirePlan(id);
        requireStatusIn(plan, List.of(LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING),
                "仅已确认/装车中方案可人工豁免");
        if (transportOrderId == null) {
            throw new XfException("运单ID不能为空", 400);
        }
        WorkLoadPlanOrder po = planOrderMapper.selectOne(new LambdaQueryWrapper<WorkLoadPlanOrder>()
                .eq(WorkLoadPlanOrder::getPlanId, id)
                .eq(WorkLoadPlanOrder::getTransportOrderId, transportOrderId)
                .last("limit 1"));
        if (po == null) {
            throw new XfException("运单[" + transportOrderId + "]不属于本配载方案", 400);
        }
        LambdaUpdateWrapper<WorkLoadPlanOrder> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlanOrder::getId, po.getId())
                .set(WorkLoadPlanOrder::getLoadStatus, WorkLoadPlanOrder.STATUS_MANUAL_EXEMPT)
                .set(WorkLoadPlanOrder::getManualConfirm, 1)
                .set(WorkLoadPlanOrder::getExceptionCode, exceptionCode)
                .set(WorkLoadPlanOrder::getExceptionRemark, exceptionRemark)
                .set(WorkLoadPlanOrder::getUpdateTime, LocalDateTime.now());
        planOrderMapper.update(null, update);
        recalcPlan(id);
        log.info("配载方案[{}]运单[{}]人工豁免：{}", plan.getPlanNo(), transportOrderId, exceptionCode);
        return true;
    }

    // ==================== 取消 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(Long id, String reason) {
        WorkLoadPlan plan = requirePlan(id);
        requireStatusIn(plan, List.of(
                LoadPlanStatus.DRAFT,
                LoadPlanStatus.CONFIRMED,
                LoadPlanStatus.LOADING), "当前状态不可取消");

        LambdaUpdateWrapper<WorkLoadPlan> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlan::getId, id)
                .eq(WorkLoadPlan::getStatus, plan.getStatus())
                .set(WorkLoadPlan::getStatus, LoadPlanStatus.CANCELLED.getCode())
                .set(WorkLoadPlan::getCancelReason, reason)
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        if (!Integer.valueOf(1).equals(baseMapper.update(null, update))) {
            throw new XfException("方案状态已变化，请刷新后重试", 400);
        }

        // 释放运输任务的方案绑定，使任务可被重新配载
        LambdaUpdateWrapper<TaskTransport> taskUpdate = new LambdaUpdateWrapper<>();
        taskUpdate.eq(TaskTransport::getPlanId, id)
                .set(TaskTransport::getPlanId, null)
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        taskTransportMapper.update(null, taskUpdate);
        log.info("配载方案[{}]已取消：{}", plan.getPlanNo(), reason);
        return true;
    }

    // ==================== 发运 / 到车 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean departure(Long id) {
        WorkLoadPlan plan = requirePlan(id);
        // 发运门禁：必须 SEALED；已发车直接拒绝（幂等由调用方按任务状态判断）
        if (LoadPlanStatus.DEPARTED.getCode().equals(plan.getStatus())) {
            throw new XfException("方案已发车，请勿重复操作", 400);
        }
        if (!LoadPlanStatus.SEALED.getCode().equals(plan.getStatus())) {
            throw new XfException("请先完成装车核验并封签，当前状态: " + plan.getStatus(), 400);
        }
        // FEAT-027/028 发车门禁：已封签之外还要求交接单双方确认（交方+接方都已签字）
        if (!stationOpsService.isHandoverConfirmed(id)) {
            throw new XfException("未完成交接双方确认，禁止发车", 400);
        }
        TaskTransport task = taskTransportMapper.selectById(plan.getTaskId());
        if (task == null) {
            throw new XfException("方案关联运输任务不存在: " + plan.getTaskId(), 400);
        }
        Integer targetStatus = TransportTaskStatus.PROCESSING.getCode();
        if (!stateTransitionValidator.validateTransportTaskTransition(task.getStatus(), targetStatus)) {
            throw new XfException("运输任务状态不允许发运，当前状态: " + task.getStatus(), 400);
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, task.getId())
                .eq(TaskTransport::getStatus, task.getStatus())
                .set(TaskTransport::getStatus, targetStatus)
                .set(TaskTransport::getActualDepartureTime, LocalDateTime.now())
                .set(TaskTransport::getSealNo, plan.getSealNo())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        if (!Integer.valueOf(1).equals(taskTransportMapper.update(null, update))) {
            throw new XfException("运输任务状态已变化，发运失败", 400);
        }

        // 司机作业单 → 进行中
        if (plan.getDriverId() != null) {
            List<DriverJob> jobs = driverJobMapper.selectList(new LambdaQueryWrapper<DriverJob>()
                    .eq(DriverJob::getTaskTransportId, task.getId())
                    .eq(DriverJob::getDriverId, plan.getDriverId())
                    .eq(DriverJob::getStatus, DriverJobStatus.PENDING.getCode()));
            for (DriverJob job : jobs) {
                LambdaUpdateWrapper<DriverJob> jobUpdate = new LambdaUpdateWrapper<>();
                // 补状态条件：上面 select 只过滤了 PENDING，并发下作业单可能刚被改掉，
                // 无 CAS 会把非待出车的作业单强行拉到进行中
                jobUpdate.eq(DriverJob::getId, job.getId())
                        .eq(DriverJob::getStatus, DriverJobStatus.PENDING.getCode())
                        .set(DriverJob::getStatus, DriverJobStatus.PROCESSING.getCode())
                        .set(DriverJob::getActualDepartureTime, LocalDateTime.now())
                        .set(DriverJob::getUpdateTime, LocalDateTime.now());
                if (!Integer.valueOf(1).equals(driverJobMapper.update(null, jobUpdate))) {
                    log.warn("司机作业单状态已变化，发运未改写: jobId={}, 当前期望{}", job.getId(), DriverJobStatus.PENDING.getCode());
                }
            }
        }

        // 运单状态确保已装车（LOADED）；订单推进待装车(5)→运输中(6)。
        // 跨服务回写移出本地事务、提交后执行，避免长事务占连接与「远程已改/本地回滚」双向不一致；
        // 失败逐条告警待人工核查（P1-#8）。
        final Long planId = id;
        registerAfterCommit(() -> syncDepartureRemoteState(planId));

        // 方案 → 已发车（发运门禁状态，此后不可解封、不可取消）
        transitionPlan(plan, LoadPlanStatus.DEPARTED.getCode());

        // BFF 在发运成功后回写 OMS（此处仅提示，实际由 web-manager/driver 调用方补偿）
        log.info("配载方案[{}]发运完成：任务[{}] 进入在途", plan.getPlanNo(), task.getId());
        return true;
    }

    /**
     * 发运提交后跨服务回写：运单 → 已装车（LOADED），订单待装车(5) → 运输中(6)。
     * 逐条容错：单条远程失败只告警，不回滚本地发运结果（P1-#8）。
     */
    private void syncDepartureRemoteState(Long planId) {
        for (WorkLoadPlanOrder po : listOrdersEntity(planId)) {
            try {
                TransportOrder to = transportOrderMapper.selectById(po.getTransportOrderId());
                if (to == null) {
                    log.warn("发运回写跳过：运单不存在 planId={}, transportOrderId={}", planId, po.getTransportOrderId());
                    continue;
                }
                if (!TransportOrderStatus.LOADED.getCode().equals(to.getStatus())) {
                    TransportOrderDTO updateDto = new TransportOrderDTO();
                    updateDto.setId(to.getId());
                    updateDto.setStatus(TransportOrderStatus.LOADED.getCode());
                    TransportOrderDTO updated = transportOrderFeign.updateById(to.getId(), updateDto);
                    if (updated == null || updated.getId() == null) {
                        log.warn("发运回写失败：运单[{}]置为已装车未成功，待人工核查", to.getId());
                        continue;
                    }
                }
                // 派单只把订单推到待装车(5)，此处补推运输中(6)；
                // 缺这一步订单会永远停在待装车，到达交付时 5→4/5→7 被状态机拒绝（交付 500，订单卡死）。
                if (to.getOrderId() != null) {
                    String orderId = String.valueOf(to.getOrderId());
                    OrderDTO order = orderFeign.findById(orderId);
                    if (order != null && OrderStatus.FOR_LOADING.getCode().equals(order.getStatus())) {
                        OrderDTO orderUpdate = new OrderDTO();
                        orderUpdate.setStatus(OrderStatus.IN_TRANSIT.getCode());
                        OrderDTO orderUpdated = orderFeign.updateById(orderId, orderUpdate);
                        // OMS 失败返回错误体，Feign 解析成 id 为空的 DTO，不能只判 null
                        if (orderUpdated == null || orderUpdated.getId() == null) {
                            log.warn("发运回写失败：订单[{}]推进运输中未成功，待人工核查", orderId);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("发运回写异常 planId={}, transportOrderId={}：{}", planId, po.getTransportOrderId(), e.getMessage(), e);
            }
        }
    }

    /**
     * 装车扫码成功后回写运单装载状态（ASS-04②）：运单 → 已装车（LOADED）。
     * 逐条容错只告警，不回滚本地扫码结果；发运 syncDepartureRemoteState 会兜底补写。
     */
    private void syncTransportOrderLoaded(Long planId, Long transportOrderId) {
        try {
            TransportOrder to = transportOrderMapper.selectById(transportOrderId);
            if (to == null) {
                log.warn("装车回写跳过：运单不存在 planId={}, transportOrderId={}", planId, transportOrderId);
                return;
            }
            if (TransportOrderStatus.LOADED.getCode().equals(to.getStatus())) {
                // 幂等：发运回写或历史扫码已置已装车，跳过
                return;
            }
            TransportOrderDTO updateDto = new TransportOrderDTO();
            updateDto.setId(to.getId());
            updateDto.setStatus(TransportOrderStatus.LOADED.getCode());
            TransportOrderDTO updated = transportOrderFeign.updateById(to.getId(), updateDto);
            // OMS/Feign 失败返回错误体时解析成 id 为空的 DTO，不能只判 null
            if (updated == null || updated.getId() == null) {
                log.warn("装车回写失败：运单[{}]置为已装车未成功，待人工核查（发运时会再次兜底回写）", to.getId());
            } else {
                log.info("[装车回写] 运单[{}] → 已装车(LOADED) planId={}", to.getId(), planId);
            }
        } catch (Exception e) {
            log.warn("装车回写异常 planId={}, transportOrderId={}：{}（发运时会再次兜底回写）",
                    planId, transportOrderId, e.getMessage(), e);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean arrival(Long id) {
        WorkLoadPlan plan = requirePlan(id);
        TaskTransport task = taskTransportMapper.selectById(plan.getTaskId());
        if (task == null) {
            throw new XfException("方案关联运输任务不存在: " + plan.getTaskId(), 400);
        }

        // 到车门禁：必须已发车（DEPARTED）。
        // 兼容历史数据：DEPARTED 上线前发车的方案状态停在 SEALED、任务已 PROCESSING，
        // 这里补一次 SEALED → DEPARTED 流转，避免升级后老方案永远到不了车。
        if (LoadPlanStatus.SEALED.getCode().equals(plan.getStatus())) {
            if (!TransportTaskStatus.PROCESSING.getCode().equals(task.getStatus())) {
                throw new XfException("方案尚未发车，请先发车再做到车核验，当前状态: " + plan.getStatus(), 400);
            }
            transitionPlan(plan, LoadPlanStatus.DEPARTED.getCode());
            log.info("配载方案[{}]历史数据补流转：已封签 → 已发车", plan.getPlanNo());
        } else if (!LoadPlanStatus.DEPARTED.getCode().equals(plan.getStatus())) {
            throw new XfException("仅已发车方案可到车核验，当前状态: " + plan.getStatus(), 400);
        }

        // 校验全部卸车扫码完成
        List<WorkLoadPlanOrder> orders = listOrdersEntity(id);
        List<Long> notUnloaded = new ArrayList<>();
        for (WorkLoadPlanOrder po : orders) {
            if (!Integer.valueOf(WorkLoadPlanOrder.STATUS_DONE).equals(po.getUnloadStatus())) {
                notUnloaded.add(po.getTransportOrderId());
            }
        }
        if (!notUnloaded.isEmpty()) {
            throw new XfException("存在未完成卸车的运单：" + notUnloaded, 400);
        }

        Integer targetStatus = TransportTaskStatus.CONFIRM.getCode();
        if (!stateTransitionValidator.validateTransportTaskTransition(task.getStatus(), targetStatus)) {
            throw new XfException("运输任务状态不允许到达，当前状态: " + task.getStatus(), 400);
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, task.getId())
                .eq(TaskTransport::getStatus, task.getStatus())
                .set(TaskTransport::getStatus, targetStatus)
                .set(TaskTransport::getActualArrivalTime, LocalDateTime.now())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        if (!Integer.valueOf(1).equals(taskTransportMapper.update(null, update))) {
            throw new XfException("运输任务状态已变化，到达失败", 400);
        }

        // 方案 → UNLOADED（经统一校验器：DEPARTED → UNLOADED）
        if (!stateTransitionValidator.validateLoadPlanTransition(plan.getStatus(), LoadPlanStatus.UNLOADED.getCode())) {
            throw new XfException("配载方案状态流转非法：" + plan.getStatus() + " → "
                    + LoadPlanStatus.UNLOADED.getCode(), 400);
        }
        LambdaUpdateWrapper<WorkLoadPlan> planUpdate = new LambdaUpdateWrapper<>();
        planUpdate.eq(WorkLoadPlan::getId, id)
                .eq(WorkLoadPlan::getStatus, plan.getStatus())
                .set(WorkLoadPlan::getStatus, LoadPlanStatus.UNLOADED.getCode())
                .set(WorkLoadPlan::getUnloadedTime, LocalDateTime.now())
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        if (!Integer.valueOf(1).equals(baseMapper.update(null, planUpdate))) {
            throw new XfException("方案状态已变化，到车核验未生效，请刷新后重试", 400);
        }
        log.info("配载方案[{}]到车卸车核验完成：任务[{}]", plan.getPlanNo(), task.getId());
        return true;
    }

    // ==================== 内部工具 ====================

    private WorkLoadPlan requirePlan(Long id) {
        WorkLoadPlan plan = baseMapper.selectById(id);
        if (plan == null) {
            throw new XfException("配载方案不存在: " + id, 400);
        }
        return plan;
    }

    private void requireStatus(WorkLoadPlan plan, LoadPlanStatus expected, String message) {
        if (!expected.getCode().equals(plan.getStatus())) {
            throw new XfException(message + "，当前状态: " + plan.getStatus(), 400);
        }
    }

    private void requireStatusIn(WorkLoadPlan plan, List<LoadPlanStatus> allowed, String message) {
        boolean ok = allowed.stream().anyMatch(s -> s.getCode().equals(plan.getStatus()));
        if (!ok) {
            throw new XfException(message + "，当前状态: " + plan.getStatus(), 400);
        }
    }

    private WorkLoadPlan findActiveByTaskId(Long taskId) {
        List<WorkLoadPlan> plans = baseMapper.selectList(new LambdaQueryWrapper<WorkLoadPlan>()
                .eq(WorkLoadPlan::getTaskId, taskId)
                .in(WorkLoadPlan::getStatus, List.of(
                        LoadPlanStatus.CONFIRMED.getCode(),
                        LoadPlanStatus.LOADING.getCode(),
                        LoadPlanStatus.SEALED.getCode(),
                        LoadPlanStatus.DEPARTED.getCode(),
                        LoadPlanStatus.UNLOADED.getCode()))
                .orderByDesc(WorkLoadPlan::getId));
        return plans.isEmpty() ? null : plans.get(0);
    }

    /**
     * 状态流转（经统一校验器），非法直接抛异常
     */
    private void transitionPlan(WorkLoadPlan plan, Integer targetStatus) {
        if (!stateTransitionValidator.validateLoadPlanTransition(plan.getStatus(), targetStatus)) {
            throw new XfException("配载方案状态流转非法：" + plan.getStatus() + " → " + targetStatus, 400);
        }
        LambdaUpdateWrapper<WorkLoadPlan> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlan::getId, plan.getId())
                .eq(WorkLoadPlan::getStatus, plan.getStatus())
                .set(WorkLoadPlan::getStatus, targetStatus)
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        // CAS 条件更新必须校验影响行数：并发下方案已被别的请求改状态时本次流转等于没发生，
        // 调用方却会拿到成功，导致 seal/unseal/departure/arrival 全部静默失效
        if (!Integer.valueOf(1).equals(baseMapper.update(null, update))) {
            throw new XfException("方案状态已变化，请刷新后重试", 400);
        }
        plan.setStatus(targetStatus);
    }

    private void recalcPlan(Long planId) {
        List<WorkLoadPlanOrder> orders = listOrdersEntity(planId);
        int loadedQty = 0;
        BigDecimal loadedWeight = BigDecimal.ZERO;
        BigDecimal loadedVolume = BigDecimal.ZERO;
        int unloadedQty = 0;
        for (WorkLoadPlanOrder po : orders) {
            loadedQty += po.getLoadedQuantity() == null ? 0 : po.getLoadedQuantity();
            loadedWeight = loadedWeight.add(zeroIfNull(po.getLoadedWeight()));
            loadedVolume = loadedVolume.add(zeroIfNull(po.getLoadedVolume()));
            unloadedQty += po.getUnloadedQuantity() == null ? 0 : po.getUnloadedQuantity();
        }
        WorkLoadPlan plan = baseMapper.selectById(planId);
        BigDecimal weightUtil = utilization(loadedWeight, plan.getAllowableLoad());
        BigDecimal volumeUtil = utilization(loadedVolume, plan.getAllowableVolume());
        BigDecimal maxUtil = weightUtil.max(volumeUtil);
        Integer loadingStatus = maxUtil.signum() <= 0 ? TransportTaskLoadingStatus.EMPTY.getCode()
                : (maxUtil.compareTo(BigDecimal.valueOf(90)) >= 0
                    ? TransportTaskLoadingStatus.FULL.getCode()
                    : TransportTaskLoadingStatus.HALF.getCode());

        LambdaUpdateWrapper<WorkLoadPlan> update = new LambdaUpdateWrapper<>();
        update.eq(WorkLoadPlan::getId, planId)
                .set(WorkLoadPlan::getLoadedQuantity, loadedQty)
                .set(WorkLoadPlan::getLoadedWeight, loadedWeight)
                .set(WorkLoadPlan::getLoadedVolume, loadedVolume)
                .set(WorkLoadPlan::getUnloadedQuantity, unloadedQty)
                .set(WorkLoadPlan::getWeightUtilization, weightUtil)
                .set(WorkLoadPlan::getVolumeUtilization, volumeUtil)
                .set(WorkLoadPlan::getLoadingStatus, loadingStatus)
                .set(WorkLoadPlan::getUpdateTime, LocalDateTime.now());
        baseMapper.update(null, update);
        syncTaskLoadFields(plan);
    }

    /**
     * 把方案的货量/装载率/封签号同步到运输任务（plan_id 回写口径）
     */
    private void syncTaskLoadFields(WorkLoadPlan plan) {
        if (plan.getTaskId() == null) {
            return;
        }
        LambdaUpdateWrapper<TaskTransport> update = new LambdaUpdateWrapper<>();
        update.eq(TaskTransport::getId, plan.getTaskId())
                .set(TaskTransport::getLoadedQuantity, plan.getLoadedQuantity() == null ? 0 : plan.getLoadedQuantity())
                .set(TaskTransport::getLoadedWeight, zeroIfNull(plan.getLoadedWeight()))
                .set(TaskTransport::getLoadedVolume, zeroIfNull(plan.getLoadedVolume()))
                .set(TaskTransport::getWeightUtilization, zeroIfNull(plan.getWeightUtilization()))
                .set(TaskTransport::getVolumeUtilization, zeroIfNull(plan.getVolumeUtilization()))
                .set(TaskTransport::getLoadingStatus, plan.getLoadingStatus())
                .set(TaskTransport::getUpdateTime, LocalDateTime.now());
        if (plan.getSealNo() != null) {
            update.set(TaskTransport::getSealNo, plan.getSealNo());
        }
        taskTransportMapper.update(null, update);
    }

    private void saveEvent(WorkLoadPlan plan, LoadPlanScanDTO dto, Integer result, WorkLoadPlanOrder orderRow) {
        WorkLoadScanEvent event = new WorkLoadScanEvent();
        event.setPlanId(plan.getId());
        event.setTaskId(plan.getTaskId());
        event.setTransportOrderId(dto.getTransportOrderId());
        event.setOrderId(orderRow == null ? dto.getOrderId() : orderRow.getOrderId());
        event.setScanCode(StringUtils.defaultString(dto.getScanCode()));
        event.setEventType(dto.getEventType());
        event.setResult(result);
        event.setOperatorId(operatorId());
        event.setClientSource(StringUtils.defaultIfBlank(dto.getClientSource(), CLIENT_SOURCE_DEFAULT));
        event.setLongitude(dto.getLongitude());
        event.setLatitude(dto.getLatitude());
        event.setScannedAt(LocalDateTime.now());
        scanEventMapper.insert(event);
    }

    private List<WorkLoadPlanOrder> listOrdersEntity(Long planId) {
        return planOrderMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanOrder>()
                .eq(WorkLoadPlanOrder::getPlanId, planId)
                .orderByAsc(WorkLoadPlanOrder::getLoadSeq)
                .orderByAsc(WorkLoadPlanOrder::getId));
    }

    private List<LoadPlanOrderDTO> listOrders(Long planId) {
        List<LoadPlanOrderDTO> result = new ArrayList<>();
        for (WorkLoadPlanOrder po : listOrdersEntity(planId)) {
            LoadPlanOrderDTO dto = new LoadPlanOrderDTO();
            BeanUtils.copyProperties(po, dto);
            result.add(dto);
        }
        return result;
    }

    private BigDecimal utilization(BigDecimal used, BigDecimal capacity) {
        if (used == null || capacity == null || capacity.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return used.multiply(BigDecimal.valueOf(100)).divide(capacity, 2, RoundingMode.HALF_UP);
    }

    private Integer loadingStatus(WorkLoadPlan plan) {
        BigDecimal weightUtil = plan.getWeightUtilization();
        BigDecimal volumeUtil = plan.getVolumeUtilization();
        BigDecimal maxUtil = weightUtil.max(volumeUtil);
        if (maxUtil.signum() <= 0) {
            return TransportTaskLoadingStatus.EMPTY.getCode();
        }
        return maxUtil.compareTo(BigDecimal.valueOf(90)) >= 0
                ? TransportTaskLoadingStatus.FULL.getCode()
                : TransportTaskLoadingStatus.HALF.getCode();
    }

    private BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @Override
    public String generatePlanNo() {
        String date = LocalDate.now().format(PLAN_NO_DATE);
        // 号段表原子取号，替代「count+1」：并发确认不再撞 uk_tenant_plan_no 回滚（P2-#17）
        long seq = nextBizSeq("PLAN_NO", date);
        return "PL" + date + String.format("%06d", seq);
    }

    private String generateSealNo() {
        // 同一毫秒内再补 4 位随机数，降低并发封签同毫秒撞号概率
        return SEAL_PREFIX + System.currentTimeMillis()
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    /**
     * 业务单号原子取号：INSERT ... ON DUPLICATE KEY UPDATE 由数据库行锁保证同一 (biz_type, seq_date)
     * 严格递增、不重号；随后直读 current_value，避开 LAST_INSERT_ID() 在「当天首个号」返回自增主键的坑。
     */
    private long nextBizSeq(String bizType, String date) {
        jdbc().update("INSERT INTO work_biz_seq(biz_type, seq_date, current_value) VALUES(?,?,1) "
                        + "ON DUPLICATE KEY UPDATE current_value = current_value + 1",
                bizType, date);
        Long v = jdbc().queryForObject(
                "SELECT current_value FROM work_biz_seq WHERE biz_type=? AND seq_date=?",
                Long.class, bizType, date);
        return v == null ? 1L : v;
    }
}
