package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderException;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OrderStatusTransitions;
import com.itxinfei.logistics.mapper.OrderExceptionMapper;
import com.itxinfei.logistics.service.IOrderExceptionService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 订单异常记录服务实现（ORD-04）
 *
 * <p>口径：不新增订单状态值，异常以独立表标记+留痕；
 * 订单本体状态仍由 OrderStatusTransitions 状态机管控。</p>
 */
@Slf4j
@Service
public class OrderExceptionServiceImpl extends ServiceImpl<OrderExceptionMapper, OrderException>
        implements IOrderExceptionService {

    /**
     * 异常类型：1滞留 2破损 3退回 4其他（禁硬编码状态数字口径的枚举值范围校验）
     */
    private static final int TYPE_MIN = 1;
    private static final int TYPE_MAX = 4;

    @Autowired
    @Lazy
    private IOrderService orderService;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Override
    public OrderException register(Long orderId, Integer exceptionType, String description, Long operatorId) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        if (exceptionType == null || exceptionType < TYPE_MIN || exceptionType > TYPE_MAX) {
            throw new IllegalArgumentException("异常类型非法（1滞留 2破损 3退回 4其他）");
        }
        if (StringUtils.isBlank(description)) {
            throw new IllegalArgumentException("异常描述不能为空");
        }
        if (description.length() > 500) {
            throw new IllegalArgumentException("异常描述不能超过500字");
        }
        Order order = orderService.getById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        OrderException entity = new OrderException();
        entity.setOrderId(orderId);
        entity.setExceptionType(exceptionType);
        entity.setDescription(description.trim());
        entity.setHandleStatus(1);
        entity.setCreateBy(operatorId);
        entity.setCreateTime(LocalDateTime.now());
        save(entity);
        log.info("[订单异常] 登记成功: orderId={}, type={}, id={}", orderId, exceptionType, entity.getId());
        return entity;
    }

    @Override
    public boolean handle(Long id, String handleResult, String operatorName) {
        if (id == null) {
            return false;
        }
        if (StringUtils.isBlank(handleResult)) {
            throw new IllegalArgumentException("处理结果不能为空");
        }
        if (handleResult.length() > 500) {
            throw new IllegalArgumentException("处理结果不能超过500字");
        }
        OrderException existing = getById(id);
        if (existing == null) {
            log.warn("[订单异常] 处理失败：记录不存在 id={}", id);
            return false;
        }
        // 幂等保护：已处理记录拒绝重复处理
        if (existing.getHandleStatus() != null && existing.getHandleStatus() == 2) {
            log.warn("[订单异常] 记录已处理，拒绝重复处理: id={}", id);
            return false;
        }
        OrderException update = new OrderException();
        update.setId(id);
        update.setHandleStatus(2);
        update.setHandleResult(handleResult.trim());
        update.setHandlerUser(StringUtils.defaultIfBlank(operatorName, "系统"));
        update.setHandleTime(LocalDateTime.now());
        boolean ok = updateById(update);
        if (ok) {
            log.info("[订单异常] 处理完成: id={}, handler={}", id, update.getHandlerUser());
        }
        return ok;
    }

    @Override
    public IPage<OrderException> findByPage(Integer page, Integer pageSize, Long orderId,
                                            Integer exceptionType, Integer handleStatus) {
        Page<OrderException> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<OrderException> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(orderId != null, OrderException::getOrderId, orderId);
        wrapper.eq(exceptionType != null, OrderException::getExceptionType, exceptionType);
        wrapper.eq(handleStatus != null, OrderException::getHandleStatus, handleStatus);
        wrapper.orderByDesc(OrderException::getCreateTime);
        return page(iPage, wrapper);
    }

    @Override
    public Map<String, Object> allowedTransitions(Long orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        Order order = orderService.getById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        Integer current = order.getStatus();
        Set<Integer> allowedCodes = new TreeSet<>(OrderStatusTransitions.allowedNextStatuses(current));
        List<Map<String, Object>> allowed = new ArrayList<>();
        for (Integer code : allowedCodes) {
            OrderStatus status = OrderStatus.lookup(code);
            if (status == null) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", status.getCode());
            item.put("name", status.getLabel());
            allowed.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", orderId);
        data.put("currentStatus", current);
        data.put("currentStatusName", OrderStatus.labelOf(current));
        data.put("allowed", allowed);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OrderException intervene(Long id, Integer targetStatus, String reason,
                                    Long operatorId, String operatorName) {
        if (id == null) {
            throw new IllegalArgumentException("异常记录ID不能为空");
        }
        if (targetStatus == null) {
            throw new IllegalArgumentException("目标状态不能为空");
        }
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("干预原因不能为空");
        }
        String trimmedReason = reason.trim();
        if (trimmedReason.length() > 500) {
            throw new IllegalArgumentException("干预原因不能超过500字");
        }
        OrderException existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("异常记录不存在");
        }
        if (existing.getHandleStatus() != null && existing.getHandleStatus() == 2) {
            throw new IllegalArgumentException("异常记录已处理，不可重复干预");
        }
        Order order = orderService.getById(existing.getOrderId());
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        Integer current = order.getStatus();
        if (current == null) {
            throw new IllegalArgumentException("订单当前状态为空，无法流转");
        }
        if (OrderStatus.lookup(targetStatus) == null) {
            throw new IllegalArgumentException("目标状态非法（有效范围 1~12）");
        }
        if (targetStatus.equals(current)) {
            throw new IllegalArgumentException("目标状态与当前状态相同，无需流转");
        }
        // 状态流转统一校验：唯一真源 StateTransitionValidator（内部委托 OrderStatusTransitions）
        if (!stateTransitionValidator.validateOrderStatusTransition(current, targetStatus)) {
            throw new IllegalArgumentException("当前状态【" + OrderStatus.labelOf(current)
                    + "】不能流转到【" + OrderStatus.labelOf(targetStatus) + "】（允许流转到："
                    + allowedNames(current) + "）");
        }
        // 推进订单状态：复用 OrderServiceImpl#updateById（条件更新 + 状态机校验 + 签收触发结算）
        Order updateOrder = new Order();
        updateOrder.setId(order.getId());
        updateOrder.setStatus(targetStatus);
        boolean ok = orderService.updateById(updateOrder);
        if (!ok) {
            throw new IllegalArgumentException("订单状态流转失败，请刷新后重试");
        }
        String operator = StringUtils.defaultIfBlank(operatorName, "系统");
        LocalDateTime now = LocalDateTime.now();
        OrderException update = new OrderException();
        update.setId(id);
        update.setHandleStatus(2);
        update.setHandlerUser(operator);
        update.setHandleTime(now);
        update.setHandleResult(trimmedReason);
        update.setFromStatus(current);
        update.setToStatus(targetStatus);
        update.setInterveneReason(trimmedReason);
        update.setInterveneBy(operator);
        update.setInterveneTime(now);
        update.setUpdateBy(operatorId);
        boolean updated = updateById(update);
        if (!updated) {
            throw new IllegalArgumentException("异常记录留痕保存失败，请刷新后重试");
        }
        log.info("[订单异常] 人工干预流转成功: id={}, orderId={}, {}->{}, by={}, reason={}",
                id, existing.getOrderId(), OrderStatus.labelOf(current), OrderStatus.labelOf(targetStatus),
                operator, trimmedReason);
        OrderException fresh = getById(id);
        return fresh != null ? fresh : update;
    }

    /**
     * 当前状态允许流转到的状态中文名（用于拒绝提示）
     */
    private String allowedNames(Integer current) {
        Set<Integer> allowed = OrderStatusTransitions.allowedNextStatuses(current);
        if (allowed == null || allowed.isEmpty()) {
            return "无（终态）";
        }
        List<String> names = new ArrayList<>();
        for (Integer code : new TreeSet<>(allowed)) {
            OrderStatus status = OrderStatus.lookup(code);
            if (status != null) {
                names.add(status.getLabel());
            }
        }
        return names.isEmpty() ? "无（终态）" : String.join("、", names);
    }
}
