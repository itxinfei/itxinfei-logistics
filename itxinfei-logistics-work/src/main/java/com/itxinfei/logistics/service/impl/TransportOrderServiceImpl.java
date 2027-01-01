package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.enums.transportorder.TransportAggregateStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.service.ITransportOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 运单服务实现类
 */
@Service
@Slf4j
public class TransportOrderServiceImpl extends
        ServiceImpl<TransportOrderMapper, TransportOrder> implements ITransportOrderService {

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Override
    public TransportOrder saveTransportOrder(TransportOrder transportOrder) {
        // Long 雪花主键由 @TableId(ASSIGN_ID) 自动生成
        transportOrder.setCreateTime(LocalDateTime.now());
        transportOrder.setStatus(TransportOrderStatus.CREATED.getCode());
        transportOrder.setSchedulingStatus(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode());
        save(transportOrder);
        return transportOrder;
    }

    /**
     * 修改运单（重写以接入状态流转校验）
     *
     * <p>所有运单状态/调度状态的变更（司机 App、快递员 App、运输任务交付同步、调度等）
     * 最终都会经过 {@code updateById}，因此在此统一校验两个独立维度的状态流转，
     * 仅当状态真正发生变化时才校验，避免普通字段更新被误拦截。</p>
     *
     * @param transportOrder 待更新的运单（需包含 id）
     * @return 是否更新成功；状态流转非法时返回 false 并记录错误日志
     */
    @Override
    public boolean updateById(TransportOrder transportOrder) {
        if (transportOrder == null || transportOrder.getId() == null) {
            log.warn("运单更新失败：运单ID为空");
            return false;
        }

        // 读取当前持久化状态，用于校验流转合法性
        TransportOrder existing = getById(transportOrder.getId());
        if (existing == null) {
            log.warn("运单[{}]不存在，无法更新", transportOrder.getId());
            return false;
        }

        // 状态维度校验（仅在 status 发生变化时校验）
        Integer newStatus = transportOrder.getStatus();
        if (newStatus != null && !newStatus.equals(existing.getStatus())) {
            if (!stateTransitionValidator.validateTransportOrderStatusTransition(existing.getStatus(), newStatus)) {
                log.error("运单[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                    transportOrder.getId(), existing.getStatus(), newStatus);
                return false;
            }
        }

        // 调度状态维度校验（仅在 schedulingStatus 发生变化时校验）
        Integer newSchedulingStatus = transportOrder.getSchedulingStatus();
        if (newSchedulingStatus != null && !newSchedulingStatus.equals(existing.getSchedulingStatus())) {
            if (!stateTransitionValidator.validateTransportOrderSchedulingTransition(
                existing.getSchedulingStatus(), newSchedulingStatus)) {
                log.error("运单[{}]调度状态流转非法：当前调度状态[{}]不能流转到[{}]",
                    transportOrder.getId(), existing.getSchedulingStatus(), newSchedulingStatus);
                return false;
            }
        }

        // 条件写：只允许在「状态/调度状态」仍是刚读到的值时更新，防并发丢失更新（P2-#18）
        LambdaUpdateWrapper<TransportOrder> update = new LambdaUpdateWrapper<>();
        update.eq(TransportOrder::getId, existing.getId())
                .eq(TransportOrder::getStatus, existing.getStatus())
                .eq(TransportOrder::getSchedulingStatus, existing.getSchedulingStatus());
        if (!super.update(transportOrder, update)) {
            log.warn("运单[{}]并发更新冲突：状态/调度状态已被其它请求改变，本次更新丢弃",
                    transportOrder.getId());
            return false;
        }
        // ORD-05：子单状态变化后重算父单聚合展示态（仅写 aggregate_status，不走状态机）
        if (existing.getParentId() != null && newStatus != null && !newStatus.equals(existing.getStatus())) {
            recalculateAggregateStatus(existing.getParentId());
        }
        return true;
    }

    @Override
    public void recalculateAggregateStatus(Long parentId) {
        if (parentId == null) {
            return;
        }
        try {
            List<TransportOrder> children = list(new LambdaQueryWrapper<TransportOrder>()
                    .eq(TransportOrder::getParentId, parentId)
                    .eq(TransportOrder::getMergeStatus, "split_child"));
            if (children.isEmpty()) {
                return;
            }
            Integer aggregate = TransportAggregateStatus.aggregate(
                    children.stream().map(TransportOrder::getStatus).collect(Collectors.toList()));
            if (aggregate != null) {
                lambdaUpdate().eq(TransportOrder::getId, parentId)
                        .set(TransportOrder::getAggregateStatus, aggregate).update();
            }
        } catch (Exception e) {
            log.error("运单[{}]父单聚合展示态重算失败（不阻断主流程）", parentId, e);
        }
    }

    @Override
    public IPage<TransportOrder> findByPage(Integer page, Integer pageSize, Long orderId,
                                            Integer status, Integer schedulingStatus) {
        Page<TransportOrder> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<TransportOrder> wrapper = new LambdaQueryWrapper<>();
        if (orderId != null) {
            wrapper.eq(TransportOrder::getOrderId, orderId);
        }
        if (status != null) {
            wrapper.eq(TransportOrder::getStatus, status);
        }
        if (schedulingStatus != null) {
            wrapper.eq(TransportOrder::getSchedulingStatus, schedulingStatus);
        }
        return page(iPage, wrapper);
    }

    @Override
    public List<TransportOrder> findAll(List<Long> ids, Long orderId, Integer status,
                                        Integer schedulingStatus) {
        LambdaQueryWrapper<TransportOrder> wrapper = new LambdaQueryWrapper<>();
        if (ids != null && !ids.isEmpty()) {
            wrapper.in(TransportOrder::getId, ids);
        }
        if (orderId != null) {
            wrapper.eq(TransportOrder::getOrderId, orderId);
        }
        if (status != null) {
            wrapper.eq(TransportOrder::getStatus, status);
        }
        if (schedulingStatus != null) {
            wrapper.eq(TransportOrder::getSchedulingStatus, schedulingStatus);
        }
        return list(wrapper);
    }

    /**
     * 按订单 id 查运单
     *
     * <p>L-9 修复：同一订单存在多条运单（历史脏数据）时，getOne 会抛
     * TooManyResultsException，经 Feign 传导到 itxinfei-logistics-dispatch 调度链路后
     * 中断整轮调度，导致新订单漏推 网点入库(4)→待装车(5)。改为按 id
     * 倒序取最新一条并告警，让调度流程继续，脏数据留待清理。</p>
     *
     * @param orderId 订单 id
     * @return 最新一条运单；不存在时返回 null
     */
    @Override
    public TransportOrder findByOrderId(Long orderId) {
        List<TransportOrder> orders = list(new LambdaQueryWrapper<TransportOrder>()
                .eq(TransportOrder::getOrderId, orderId)
                .orderByDesc(TransportOrder::getId));
        if (orders.size() > 1) {
            log.warn("订单[{}]存在{}条运单（历史脏数据），取最新一条[id={}]继续，其余待清理",
                    orderId, orders.size(), orders.get(0).getId());
        }
        return orders.isEmpty() ? null : orders.get(0);
    }
}
