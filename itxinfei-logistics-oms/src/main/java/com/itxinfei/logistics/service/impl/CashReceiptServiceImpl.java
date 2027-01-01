package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CashReceipt;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.mapper.CashReceiptMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ICashReceiptService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 线下现金收款登记服务实现（C18）。
 *
 * <p>幂等口径：一单一笔有效登记（uk_order_id），司机重复上报返回既有记录；
 * 状态机仅允许待核对 → 已确认 / 有争议，确认后不可再改，争议必须带原因。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Slf4j
@Service
public class CashReceiptServiceImpl extends ServiceImpl<CashReceiptMapper, CashReceipt>
        implements ICashReceiptService {

    private final OrderMapper orderMapper;

    public CashReceiptServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CashReceipt submit(Long orderId, Long driverId, BigDecimal amount, String photoUrl, String remark) {
        if (orderId == null) {
            throw new XfException("订单ID不能为空", 400);
        }
        if (driverId == null) {
            throw new XfException("登录状态已过期，请重新登录", 401);
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("收款金额必须大于0", 400);
        }
        // 验收①：凭证必传在后端强制，不能只靠前端拦截
        if (StringUtils.isBlank(photoUrl)) {
            throw new XfException("请上传收款凭证照片", 400);
        }
        // 订单存在性校验：oms 租户插件自动隔离，跨租户/不存在统一报“不存在或无权操作”
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new XfException("订单不存在或无权操作", 400);
        }

        // 验收②：同 order_id 已有登记（含已确认/争议）直接幂等返回，不新建
        CashReceipt existing = findByOrderId(orderId);
        if (existing != null) {
            log.info("[线下收款] 订单[{}]已登记，司机重复上报幂等返回: id={}, status={}",
                    orderId, existing.getId(), existing.getStatus());
            return existing;
        }

        LocalDateTime now = LocalDateTime.now();
        CashReceipt entity = new CashReceipt();
        entity.setOrderId(orderId);
        entity.setDriverId(driverId);
        entity.setAmount(amount);
        entity.setPhotoUrl(photoUrl.trim());
        entity.setStatus(CashReceipt.STATUS_PENDING);
        entity.setRemark(StringUtils.trimToNull(remark));
        entity.setCreateBy(driverId);
        entity.setCreateTime(now);
        try {
            save(entity);
        } catch (DuplicateKeyException e) {
            // 并发重复上报：唯一键兜底，返回已落库记录
            CashReceipt raced = findByOrderId(orderId);
            if (raced != null) {
                log.info("[线下收款] 订单[{}]并发上报，返回既有记录: id={}", orderId, raced.getId());
                return raced;
            }
            throw e;
        }
        log.warn("[线下收款] 订单[{}]司机[{}]上报现金收款 {} 元，待财务核对 id={}",
                orderId, driverId, amount, entity.getId());
        return entity;
    }

    @Override
    public Page<CashReceipt> page(Integer page, Integer pageSize, Integer status, Long orderId, Long driverId) {
        LambdaQueryWrapper<CashReceipt> wrapper = new LambdaQueryWrapper<CashReceipt>()
                .eq(status != null, CashReceipt::getStatus, status)
                .eq(orderId != null, CashReceipt::getOrderId, orderId)
                .eq(driverId != null, CashReceipt::getDriverId, driverId)
                .orderByDesc(CashReceipt::getCreateTime);
        Page<CashReceipt> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        return page(iPage, wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int confirm(Long id, Long operatorId, String remark) {
        mustGetPending(id);
        LocalDateTime now = LocalDateTime.now();
        // 条件更新带 status=PENDING，并发核对只有一方成功
        LambdaUpdateWrapper<CashReceipt> update = new LambdaUpdateWrapper<CashReceipt>()
                .eq(CashReceipt::getId, id)
                .eq(CashReceipt::getStatus, CashReceipt.STATUS_PENDING)
                .set(CashReceipt::getStatus, CashReceipt.STATUS_CONFIRMED)
                .set(CashReceipt::getConfirmBy, operatorId)
                .set(CashReceipt::getConfirmTime, now)
                .set(CashReceipt::getRemark, StringUtils.trimToNull(remark))
                .set(CashReceipt::getUpdateBy, operatorId)
                .set(CashReceipt::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows > 0) {
            log.info("[线下收款] 收款单[{}]确认到账，操作人={}", id, operatorId);
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int dispute(Long id, Long operatorId, String remark) {
        // 验收③：争议必须带备注，后端强制
        if (StringUtils.isBlank(remark)) {
            throw new XfException("标记有争议必须填写原因", 400);
        }
        mustGetPending(id);
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<CashReceipt> update = new LambdaUpdateWrapper<CashReceipt>()
                .eq(CashReceipt::getId, id)
                .eq(CashReceipt::getStatus, CashReceipt.STATUS_PENDING)
                .set(CashReceipt::getStatus, CashReceipt.STATUS_DISPUTED)
                .set(CashReceipt::getConfirmBy, operatorId)
                .set(CashReceipt::getConfirmTime, now)
                .set(CashReceipt::getRemark, remark.trim())
                .set(CashReceipt::getUpdateBy, operatorId)
                .set(CashReceipt::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows > 0) {
            log.warn("[线下收款] 收款单[{}]标记争议，操作人={}，原因={}", id, operatorId, remark);
        }
        return rows;
    }

    private CashReceipt findByOrderId(Long orderId) {
        return getOne(new LambdaQueryWrapper<CashReceipt>()
                .eq(CashReceipt::getOrderId, orderId)
                .last("limit 1"));
    }

    private CashReceipt mustGetPending(Long id) {
        if (id == null) {
            throw new XfException("收款记录ID不能为空", 400);
        }
        CashReceipt entity = getById(id);
        if (entity == null) {
            throw new XfException("收款记录不存在", 400);
        }
        if (entity.getStatus() == null || entity.getStatus() != CashReceipt.STATUS_PENDING) {
            // 验收③：确认后状态不可再改
            throw new XfException("该收款单已核对，确认后不可再改", 400);
        }
        return entity;
    }
}
