package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.ReceiptSuspense;
import com.itxinfei.logistics.mapper.ReceiptSuspenseMapper;
import com.itxinfei.logistics.service.IReceiptSuspenseService;
import com.itxinfei.logistics.service.SettlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 回单缺失挂账清单服务实现（FEAT-028）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Slf4j
@Service
public class ReceiptSuspenseServiceImpl extends ServiceImpl<ReceiptSuspenseMapper, ReceiptSuspense>
        implements IReceiptSuspenseService {

    /**
     * 结算服务（POD-02：挂账处理解除阻断后重跑应收结算）。
     * SettlementServiceImpl 依赖本服务做挂账阻断判断，这里用 @Lazy 打破构造期循环依赖。
     */
    @Lazy
    @Autowired
    private SettlementService settlementService;

    @Override
    public boolean hasBlocking(Long orderId) {
        if (orderId == null) {
            return false;
        }
        Long count = baseMapper.selectCount(new LambdaQueryWrapper<ReceiptSuspense>()
                .eq(ReceiptSuspense::getOrderId, orderId)
                .eq(ReceiptSuspense::getStatus, ReceiptSuspense.STATUS_PENDING)
                .eq(ReceiptSuspense::getSettleBlocked, 1));
        return count != null && count > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReceiptSuspense register(Long orderId, Long transportTaskId, Long operatorId, String remark) {
        if (orderId == null) {
            throw new XfException("订单ID不能为空", 400);
        }
        ReceiptSuspense existing = getOne(new LambdaQueryWrapper<ReceiptSuspense>()
                .eq(ReceiptSuspense::getOrderId, orderId)
                .eq(ReceiptSuspense::getReason, ReceiptSuspense.REASON_RECEIPT_MISSING)
                .last("limit 1"));
        if (existing != null) {
            log.info("[回单挂账] 订单[{}]已登记，幂等返回: status={}", orderId, existing.getStatus());
            return existing;
        }
        LocalDateTime now = LocalDateTime.now();
        ReceiptSuspense entity = new ReceiptSuspense();
        entity.setOrderId(orderId);
        entity.setTransportTaskId(transportTaskId);
        entity.setReason(ReceiptSuspense.REASON_RECEIPT_MISSING);
        entity.setStatus(ReceiptSuspense.STATUS_PENDING);
        entity.setSettleBlocked(1);
        entity.setRegisterBy(operatorId);
        entity.setRegisterTime(now);
        entity.setRemark(remark);
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        try {
            save(entity);
        } catch (DuplicateKeyException e) {
            ReceiptSuspense existed = getOne(new LambdaQueryWrapper<ReceiptSuspense>()
                    .eq(ReceiptSuspense::getOrderId, orderId)
                    .eq(ReceiptSuspense::getReason, ReceiptSuspense.REASON_RECEIPT_MISSING)
                    .last("limit 1"));
            log.info("[回单挂账] 订单[{}]并发登记，返回既有记录: id={}", orderId,
                    existed == null ? "unknown" : existed.getId());
            if (existed != null) {
                return existed;
            }
            throw e;
        }
        log.warn("[回单挂账] 订单[{}]回单缺失已登记，阻断结算：taskId={}, operator={}",
                orderId, transportTaskId, operatorId);
        return entity;
    }

    @Override
    public Page<ReceiptSuspense> page(Integer page, Integer pageSize, Long status, Long orderId, String reason) {
        // 空串也要当“没填”：管理端查询框清空后传的是 ''，按 '' 匹配会一条都查不到
        LambdaQueryWrapper<ReceiptSuspense> wrapper = new LambdaQueryWrapper<ReceiptSuspense>()
                .eq(status != null, ReceiptSuspense::getStatus, status)
                .eq(orderId != null, ReceiptSuspense::getOrderId, orderId)
                .eq(org.springframework.util.StringUtils.hasText(reason), ReceiptSuspense::getReason, reason)
                .orderByDesc(ReceiptSuspense::getCreateTime);
        Page<ReceiptSuspense> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        return page(iPage, wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int handle(Long id, Integer status, String fileUrl, String remark, Long operatorId) {
        if (id == null || status == null) {
            throw new XfException("挂账记录ID与处理状态不能为空", 400);
        }
        if (!List.of(ReceiptSuspense.STATUS_UPLOADED, ReceiptSuspense.STATUS_VERIFIED).contains(status)) {
            throw new XfException("处理状态仅支持 2已补传 / 3已核销", 400);
        }
        ReceiptSuspense entity = getById(id);
        if (entity == null) {
            throw new XfException("挂账记录不存在: " + id, 400);
        }
        if (entity.getStatus() == null || entity.getStatus() != ReceiptSuspense.STATUS_PENDING) {
            throw new XfException("该挂账已处理，无需重复操作", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<ReceiptSuspense> update = new LambdaUpdateWrapper<ReceiptSuspense>()
                .eq(ReceiptSuspense::getId, id)
                .eq(ReceiptSuspense::getStatus, ReceiptSuspense.STATUS_PENDING)
                .set(ReceiptSuspense::getStatus, status)
                .set(ReceiptSuspense::getSettleBlocked, 0)
                .set(ReceiptSuspense::getFileUrl, fileUrl)
                .set(ReceiptSuspense::getHandleBy, operatorId)
                .set(ReceiptSuspense::getHandleTime, now)
                .set(ReceiptSuspense::getRemark, remark)
                .set(ReceiptSuspense::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows > 0) {
            log.info("[回单挂账] 订单[{}]挂账[{}]已处理: status={}，解除结算阻断",
                    entity.getOrderId(), id, status);
            triggerSettlementAfterCommit(entity.getOrderId());
        }
        return rows;
    }

    /**
     * 挂账处理提交后重跑应收结算。
     *
     * <p>本方法带事务，若直接调用 REQUIRES_NEW 的 settle，新事务看不到本事务尚未提交的
     * settle_blocked=0，会再次判定仍有阻断而跳过；因此注册 afterCommit 回调，
     * 等本事务提交后再触发。</p>
     */
    private void triggerSettlementAfterCommit(Long orderId) {
        if (orderId == null || settlementService == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doTriggerSettlement(orderId);
                }
            });
        } else {
            doTriggerSettlement(orderId);
        }
    }

    private void doTriggerSettlement(Long orderId) {
        try {
            boolean settled = settlementService.settle(String.valueOf(orderId), null);
            log.info("[回单挂账] 订单[{}]挂账解除后重跑结算: settled={}", orderId, settled);
        } catch (Exception e) {
            log.warn("[回单挂账] 订单[{}]挂账解除后重跑结算失败（不影响挂账处理结果）", orderId, e);
        }
    }
}
