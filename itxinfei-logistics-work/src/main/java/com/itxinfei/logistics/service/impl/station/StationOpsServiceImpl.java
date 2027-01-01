package com.itxinfei.logistics.service.impl.station;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.station.HandoverOrder;
import com.itxinfei.logistics.entity.station.StationCheckin;
import com.itxinfei.logistics.entity.station.WorkReceipt;
import com.itxinfei.logistics.feign.SettlementRetryFeign;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.station.HandoverOrderMapper;
import com.itxinfei.logistics.mapper.station.StationCheckinMapper;
import com.itxinfei.logistics.mapper.station.WorkReceiptMapper;
import com.itxinfei.logistics.service.station.IStationOpsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 场站作业服务实现（FEAT-027/028）
 *
 * <p>三张轻表与既有方案/任务主数据同库；租户与逻辑删除由 MyBatis-Plus 插件统一处理。
 * 签到/交接单按方案幂等，回单按「任务+运单+来源」幂等。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Slf4j
@Service
public class StationOpsServiceImpl implements IStationOpsService {

    /** 交接单号前缀 */
    private static final String HANDOVER_PREFIX = "HO";

    @Autowired
    private StationCheckinMapper checkinMapper;
    @Autowired
    private HandoverOrderMapper handoverMapper;
    @Autowired
    private WorkReceiptMapper receiptMapper;
    @Autowired
    private WorkLoadPlanMapper loadPlanMapper;
    @Autowired
    private TaskTransportMapper taskTransportMapper;

    /** 内部结算重跑 Feign（POD-02：回单核销后触发应收结算）；非 Spring 单测环境可为空 */
    @Autowired(required = false)
    private SettlementRetryFeign settlementRetryFeign;

    private Long operatorId() {
        try {
            return Long.valueOf(RequestContext.getUserId());
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }

    // ==================== 到场签到 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StationCheckin checkin(StationCheckinDTO dto) {
        if (dto == null || dto.getPlanId() == null) {
            throw new XfException("配载方案ID不能为空", 400);
        }
        StationCheckin existing = findCheckinByPlan(dto.getPlanId());
        if (existing != null) {
            log.info("方案[{}]已签到，幂等返回既有记录: checkinTime={}", dto.getPlanId(), existing.getCheckinTime());
            return existing;
        }
        WorkLoadPlan plan = loadPlanMapper.selectById(dto.getPlanId());
        if (plan == null) {
            throw new XfException("配载方案不存在: " + dto.getPlanId(), 400);
        }
        StationCheckin entity = new StationCheckin();
        entity.setPlanId(plan.getId());
        entity.setTaskTransportId(dto.getTaskTransportId() != null ? dto.getTaskTransportId() : plan.getTaskId());
        entity.setTruckId(dto.getTruckId() != null ? dto.getTruckId() : plan.getTruckId());
        entity.setCheckinTime(LocalDateTime.now());
        entity.setCheckinBy(operatorId());
        entity.setDockCode(StringUtils.trimToNull(dto.getDockCode()));
        entity.setRemark(StringUtils.trimToNull(dto.getRemark()));
        entity.setCreateBy(entity.getCheckinBy());
        entity.setCreateTime(LocalDateTime.now());
        try {
            checkinMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            // 并发签到撞 uk_plan：回读既有记录幂等返回，不抛 500
            StationCheckin concurrent = findCheckinByPlan(dto.getPlanId());
            if (concurrent != null) {
                log.info("方案[{}]并发签到触发唯一键，返回既有记录: id={}", dto.getPlanId(), concurrent.getId());
                return concurrent;
            }
            throw e;
        }

        // 现场分配的月台号回写方案，供后续装车/发车环节沿用同一月台口径
        if (StringUtils.isNotBlank(entity.getDockCode())) {
            loadPlanMapper.update(null, new LambdaUpdateWrapper<WorkLoadPlan>()
                    .eq(WorkLoadPlan::getId, plan.getId())
                    .set(WorkLoadPlan::getDockCode, entity.getDockCode()));
        }
        log.info("方案[{}]到场签到完成：task={}, truck={}, dock={}", plan.getPlanNo(),
                entity.getTaskTransportId(), entity.getTruckId(), entity.getDockCode());
        return entity;
    }

    @Override
    public StationCheckin findCheckinByPlan(Long planId) {
        if (planId == null) {
            return null;
        }
        return checkinMapper.selectOne(new LambdaQueryWrapper<StationCheckin>()
                .eq(StationCheckin::getPlanId, planId)
                .last("limit 1"));
    }

    // ==================== 交接单 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public HandoverOrder createHandover(Long planId) {
        if (planId == null) {
            throw new XfException("配载方案ID不能为空", 400);
        }
        HandoverOrder existing = findHandoverByPlan(planId);
        if (existing != null) {
            log.info("方案[{}]已有交接单[{}]，幂等返回", planId, existing.getHandoverNo());
            return existing;
        }
        WorkLoadPlan plan = loadPlanMapper.selectById(planId);
        if (plan == null) {
            throw new XfException("配载方案不存在: " + planId, 400);
        }
        HandoverOrder entity = new HandoverOrder();
        entity.setHandoverNo(HANDOVER_PREFIX + System.currentTimeMillis());
        entity.setPlanId(plan.getId());
        entity.setTaskTransportId(plan.getTaskId());
        entity.setStatus(HandoverOrder.STATUS_PENDING);
        entity.setFromOrgId(plan.getStartOrgId());
        entity.setToOrgId(plan.getEndOrgId());
        entity.setCreateBy(operatorId());
        entity.setCreateTime(LocalDateTime.now());
        try {
            handoverMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            // 并发建交接单撞 uk_plan：回读既有单幂等返回，不抛 500
            HandoverOrder concurrent = findHandoverByPlan(planId);
            if (concurrent != null) {
                log.info("方案[{}]并发建交接单触发唯一键，返回既有单: {}", planId, concurrent.getHandoverNo());
                return concurrent;
            }
            throw e;
        }
        log.info("方案[{}]创建交接单[{}]，待双方确认", plan.getPlanNo(), entity.getHandoverNo());
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public HandoverOrder confirm(HandoverConfirmDTO dto) {
        if (dto == null || dto.getHandoverId() == null || StringUtils.isBlank(dto.getSide())) {
            throw new XfException("交接单ID与确认方不能为空", 400);
        }
        HandoverOrder entity = handoverMapper.selectById(dto.getHandoverId());
        if (entity == null) {
            throw new XfException("交接单不存在: " + dto.getHandoverId(), 400);
        }
        if (entity.getStatus() != null && entity.getStatus() == HandoverOrder.STATUS_CONFIRMED) {
            log.info("交接单[{}]已双方确认，幂等返回", entity.getHandoverNo());
            return entity;
        }
        if (entity.getStatus() == null || entity.getStatus() != HandoverOrder.STATUS_PENDING) {
            throw new XfException("交接单状态不允许确认，当前状态: " + entity.getStatus(), 400);
        }
        String side = dto.getSide().trim().toUpperCase();
        LocalDateTime now = LocalDateTime.now();
        if (HandoverOrder.SIDE_FROM.equals(side)) {
            entity.setFromUserId(operatorId());
            entity.setFromSignImg(StringUtils.trimToNull(dto.getSignImg()));
            entity.setFromConfirmTime(now);
        } else if (HandoverOrder.SIDE_TO.equals(side)) {
            entity.setToUserId(operatorId());
            entity.setToSignImg(StringUtils.trimToNull(dto.getSignImg()));
            entity.setToConfirmTime(now);
        } else {
            throw new XfException("确认方仅支持 FROM（交方）或 TO（接方）", 400);
        }
        // 破损登记：任一方确认时均可填写，后填覆盖先填（以最后一次现场登记为准）
        if (dto.getDamagedQuantity() != null) {
            entity.setDamagedQuantity(dto.getDamagedQuantity());
        }
        if (StringUtils.isNotBlank(dto.getDamageRemark())) {
            entity.setDamageRemark(StringUtils.trimToNull(dto.getDamageRemark()));
        }
        if (entity.getFromConfirmTime() != null && entity.getToConfirmTime() != null) {
            entity.setStatus(HandoverOrder.STATUS_CONFIRMED);
            log.info("交接单[{}]双方确认完成：damaged={}", entity.getHandoverNo(), entity.getDamagedQuantity());
        } else {
            log.info("交接单[{}]一方已确认：side={}", entity.getHandoverNo(), side);
        }
        entity.setUpdateBy(operatorId());
        entity.setUpdateTime(now);
        handoverMapper.updateById(entity);
        return entity;
    }

    @Override
    public HandoverOrder findHandoverByPlan(Long planId) {
        if (planId == null) {
            return null;
        }
        return handoverMapper.selectOne(new LambdaQueryWrapper<HandoverOrder>()
                .eq(HandoverOrder::getPlanId, planId)
                .ne(HandoverOrder::getStatus, HandoverOrder.STATUS_CANCELLED)
                .last("limit 1"));
    }

    @Override
    public boolean isHandoverConfirmed(Long planId) {
        HandoverOrder order = findHandoverByPlan(planId);
        return order != null && order.getStatus() != null
                && order.getStatus() == HandoverOrder.STATUS_CONFIRMED;
    }

    // ==================== 回单 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkReceipt upload(ReceiptUploadDTO dto) {
        if (dto == null || dto.getTaskTransportId() == null || StringUtils.isBlank(dto.getFileUrl())) {
            throw new XfException("运输任务ID与回单文件地址不能为空", 400);
        }
        Integer source = dto.getSource() != null ? dto.getSource() : WorkReceipt.SOURCE_MANUAL;
        LambdaQueryWrapper<WorkReceipt> same = new LambdaQueryWrapper<WorkReceipt>()
                .eq(WorkReceipt::getTaskTransportId, dto.getTaskTransportId())
                .ge(WorkReceipt::getState, WorkReceipt.STATE_UPLOADED);
        if (dto.getTransportOrderId() != null) {
            same.eq(WorkReceipt::getTransportOrderId, dto.getTransportOrderId());
        }
        if (dto.getOrderId() != null) {
            same.eq(WorkReceipt::getOrderId, dto.getOrderId());
        }
        WorkReceipt existing = receiptMapper.selectOne(same.last("limit 1"));
        LocalDateTime now = LocalDateTime.now();
        if (existing != null) {
            existing.setFileUrl(dto.getFileUrl().trim());
            existing.setSource(source);
            existing.setState(WorkReceipt.STATE_UPLOADED);
            existing.setUploadBy(operatorId());
            existing.setUploadTime(now);
            existing.setRemark(StringUtils.trimToNull(dto.getRemark()));
            existing.setUpdateTime(now);
            receiptMapper.updateById(existing);
            log.info("回单[{}]更新为已上传，不重复建行", existing.getId());
            return existing;
        }
        WorkReceipt entity = new WorkReceipt();
        entity.setTaskTransportId(dto.getTaskTransportId());
        entity.setTransportOrderId(dto.getTransportOrderId());
        entity.setOrderId(dto.getOrderId());
        entity.setSource(source);
        entity.setFileUrl(dto.getFileUrl().trim());
        entity.setState(WorkReceipt.STATE_UPLOADED);
        entity.setUploadBy(operatorId());
        entity.setUploadTime(now);
        entity.setRemark(StringUtils.trimToNull(dto.getRemark()));
        entity.setCreateBy(entity.getUploadBy());
        entity.setCreateTime(now);
        try {
            receiptMapper.insert(entity);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发/重复提交：唯一键 uk_tenant_task_order 兜底，回读既有回单按幂等更新，不外抛
            WorkReceipt concurrent = receiptMapper.selectOne(same.last("limit 1"));
            if (concurrent == null) {
                throw e;
            }
            log.info("运输任务[{}]回单并发上传冲突，回读既有回单: id={}",
                    dto.getTaskTransportId(), concurrent.getId());
            concurrent.setFileUrl(dto.getFileUrl().trim());
            concurrent.setSource(source);
            concurrent.setState(WorkReceipt.STATE_UPLOADED);
            concurrent.setUploadBy(operatorId());
            concurrent.setUploadTime(now);
            concurrent.setRemark(StringUtils.trimToNull(dto.getRemark()));
            concurrent.setUpdateTime(now);
            receiptMapper.updateById(concurrent);
            return concurrent;
        }
        log.info("运输任务[{}]回单上传成功：source={}, file={}", entity.getTaskTransportId(), source, entity.getFileUrl());
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void archive(Long id, Long operatorId) {
        WorkReceipt entity = requireReceipt(id);
        if (entity.getState() == null || entity.getState() != WorkReceipt.STATE_UPLOADED) {
            throw new XfException("仅已上传回单可归档，当前状态: " + entity.getState(), 400);
        }
        entity.setState(WorkReceipt.STATE_ARCHIVED);
        entity.setArchiveBy(operatorId != null ? operatorId : operatorId());
        entity.setArchiveTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        receiptMapper.updateById(entity);
        log.info("回单[{}]归档", id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void verify(Long id, Long operatorId) {
        WorkReceipt entity = requireReceipt(id);
        if (entity.getState() == null || entity.getState() != WorkReceipt.STATE_ARCHIVED) {
            throw new XfException("仅已归档回单可核销，当前状态: " + entity.getState(), 400);
        }
        entity.setState(WorkReceipt.STATE_VERIFIED);
        entity.setVerifyBy(operatorId != null ? operatorId : operatorId());
        entity.setVerifyTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        receiptMapper.updateById(entity);
        log.info("回单[{}]核销", id);
        triggerSettlement(entity);
    }

    /**
     * 回单核销后触发应收结算重跑（POD-02）。
     *
     * <p>fail-open：Feign 降级/网络异常只记告警，不影响核销本身；结算侧幂等，
     * 已有结算单或仍有挂账阻断时不会重复落单。</p>
     */
    private void triggerSettlement(WorkReceipt entity) {
        if (settlementRetryFeign == null || entity.getOrderId() == null) {
            return;
        }
        try {
            settlementRetryFeign.settleRetry(
                    String.valueOf(entity.getOrderId()),
                    entity.getTransportOrderId() == null ? null : String.valueOf(entity.getTransportOrderId()));
        } catch (Exception e) {
            log.warn("回单[{}]核销后触发订单[{}]应收结算失败（不影响核销结果）",
                    entity.getId(), entity.getOrderId(), e);
        }
    }

    @Override
    public Page<WorkReceipt> page(ReceiptQueryDTO query) {
        ReceiptQueryDTO q = query != null ? query : new ReceiptQueryDTO();
        LambdaQueryWrapper<WorkReceipt> wrapper = new LambdaQueryWrapper<WorkReceipt>()
                .eq(q.getTaskTransportId() != null, WorkReceipt::getTaskTransportId, q.getTaskTransportId())
                .eq(q.getOrderId() != null, WorkReceipt::getOrderId, q.getOrderId())
                .eq(q.getState() != null, WorkReceipt::getState, q.getState())
                .eq(q.getSource() != null, WorkReceipt::getSource, q.getSource())
                .orderByDesc(WorkReceipt::getCreateTime);
        Page<WorkReceipt> iPage = new Page<>(PageQuery.normalizePage(q.getPage(), q.getPageSize()),
                PageQuery.normalizeSize(q.getPage(), q.getPageSize()));
        return receiptMapper.selectPage(iPage, wrapper);
    }

    @Override
    public List<WorkReceipt> listByTask(Long taskTransportId) {
        if (taskTransportId == null) {
            return List.of();
        }
        return receiptMapper.selectList(new LambdaQueryWrapper<WorkReceipt>()
                .eq(WorkReceipt::getTaskTransportId, taskTransportId)
                .orderByDesc(WorkReceipt::getCreateTime));
    }

    @Override
    public boolean hasValidReceipt(Long taskTransportId) {
        if (taskTransportId == null) {
            return false;
        }
        Long count = receiptMapper.selectCount(new LambdaQueryWrapper<WorkReceipt>()
                .eq(WorkReceipt::getTaskTransportId, taskTransportId)
                .ge(WorkReceipt::getState, WorkReceipt.STATE_UPLOADED));
        return count != null && count > 0;
    }

    /** 缺省/最大时间窗：from/to 全空时默认近 90 天；跨度过大截断到 366 天，避免无界全表扫 */
    private static final int MISSING_RECEIPT_DEFAULT_DAYS = 90;
    private static final int MISSING_RECEIPT_MAX_DAYS = 366;

    @Override
    public List<TaskTransport> missingReceiptTasks(LocalDateTime from, LocalDateTime to) {
        LocalDateTime now = LocalDateTime.now();
        if (from == null && to == null) {
            from = now.minusDays(MISSING_RECEIPT_DEFAULT_DAYS);
            to = now;
        }
        if (to == null) {
            to = from.plusDays(MISSING_RECEIPT_MAX_DAYS);
        } else if (from == null) {
            from = to.minusDays(MISSING_RECEIPT_DEFAULT_DAYS);
        } else if (from.isBefore(to.minusDays(MISSING_RECEIPT_MAX_DAYS))) {
            log.warn("缺失回单核对时间窗超过 {} 天，已截断起点: from={}, to={}", MISSING_RECEIPT_MAX_DAYS, from, to);
            from = to.minusDays(MISSING_RECEIPT_MAX_DAYS);
        }
        LambdaQueryWrapper<TaskTransport> wrapper = new LambdaQueryWrapper<TaskTransport>()
                .isNotNull(TaskTransport::getActualDeliveryTime)
                .ge(TaskTransport::getActualDeliveryTime, from)
                .le(TaskTransport::getActualDeliveryTime, to)
                .orderByDesc(TaskTransport::getActualDeliveryTime)
                // 单次最多核对 500 条已送达任务，防大租户一次性 load 拖垮内存（P2-#21）
                .last("limit 500");
        List<TaskTransport> delivered = taskTransportMapper.selectList(wrapper);
        if (delivered.isEmpty()) {
            return List.of();
        }
        List<Long> taskIds = delivered.stream().map(TaskTransport::getId).collect(Collectors.toList());
        List<WorkReceipt> valid = receiptMapper.selectList(new LambdaQueryWrapper<WorkReceipt>()
                .in(WorkReceipt::getTaskTransportId, taskIds)
                .ge(WorkReceipt::getState, WorkReceipt.STATE_UPLOADED)
                .select(WorkReceipt::getTaskTransportId));
        List<Long> covered = valid.stream().map(WorkReceipt::getTaskTransportId).distinct().collect(Collectors.toList());
        return delivered.stream().filter(t -> !covered.contains(t.getId())).collect(Collectors.toList());
    }

    private WorkReceipt requireReceipt(Long id) {
        WorkReceipt entity = receiptMapper.selectById(id);
        if (entity == null) {
            throw new XfException("回单记录不存在: " + id, 400);
        }
        return entity;
    }
}
