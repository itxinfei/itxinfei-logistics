package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.OrderStatusHistory;
import com.itxinfei.logistics.mapper.OrderStatusHistoryMapper;
import com.itxinfei.logistics.service.IOrderStatusHistoryService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单状态流转历史服务实现（《112》§3.2 末端节点数据源）。
 *
 * <p>记录失败一律降级为告警：调用点在 {@code OrderServiceImpl.updateById}，
 * 那时订单状态已经写成功；若历史写入异常往外抛，会把正常业务回滚掉，
 * 代价远大于「少一行轨迹」。缺失行可按 oms_order 现值对账补。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@Slf4j
@Service
public class OrderStatusHistoryServiceImpl
        extends ServiceImpl<OrderStatusHistoryMapper, OrderStatusHistory>
        implements IOrderStatusHistoryService {

    @Override
    public void record(Long orderId, Integer fromStatus, Integer toStatus, Long operatorId, String source) {
        if (orderId == null || toStatus == null) {
            return;
        }
        try {
            OrderStatusHistory row = new OrderStatusHistory();
            row.setOrderId(orderId);
            row.setFromStatus(fromStatus);
            row.setToStatus(toStatus);
            row.setChangeTime(LocalDateTime.now());
            row.setOperatorId(operatorId);
            row.setSource(StringUtils.isBlank(source)
                    ? OrderStatusHistory.SOURCE_UPDATE_BY_ID : source.trim());
            save(row);
        } catch (Exception e) {
            log.error("订单状态历史落库失败（不阻断状态变更）orderId={} {}->{} source={}",
                    orderId, fromStatus, toStatus, source, e);
        }
    }

    @Override
    public List<OrderStatusHistory> listByOrderId(Long orderId) {
        if (orderId == null) {
            return List.of();
        }
        return lambdaQuery()
                .eq(OrderStatusHistory::getOrderId, orderId)
                .orderByAsc(OrderStatusHistory::getChangeTime)
                .list();
    }

    @Override
    public List<OrderStatusHistory> listByOrderIds(List<Long> orderIds) {
        // 空集合直接返回：MP 的 in(Collection) 遇空会拼出 IN ()，MySQL 语法错误
        if (orderIds == null || orderIds.isEmpty()) {
            return List.of();
        }
        return lambdaQuery()
                .in(OrderStatusHistory::getOrderId, orderIds)
                .orderByAsc(OrderStatusHistory::getChangeTime)
                .list();
    }
}
