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
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 回单缺失挂账清单服务实现（FEAT-028）
 *
 * @author itxinfei
 * @since 2026-12-20
 */
@Slf4j
@Service
public class ReceiptSuspenseServiceImpl extends ServiceImpl<ReceiptSuspenseMapper, ReceiptSuspense>
        implements IReceiptSuspenseService {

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
        }
        return rows;
    }
}
