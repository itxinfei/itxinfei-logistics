package com.itxinfei.logistics.service.statesync;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 跨端状态联动实现：统一 Feign 调用、错误处理、日志口径。
 *
 * <p>核心纪律：Feign updateById 返回值判 {@code null || dto.getId() == null} 视为失败
 * （OMS 状态机拒绝非法流转时会把业务错误体解析成空 DTO）。这点此前散落各处各自处理，
 * 现在统一在 {@link #updateOrderStatus} / {@link #updateTransportOrderStatus}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StateSyncServiceImpl implements StateSyncService {

    private final OrderFeign orderFeign;
    private final TransportOrderFeign transportOrderFeign;

    // ====================== 对外语义化方法 ======================

    @Override
    public StateSyncResult onDriverDepart(List<Long> transportOrderIds, Long startOrgId) {
        StateSyncResult result = new StateSyncResult();
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            log.warn("[StateSync] onDriverDepart: transportOrderIds 为空，跳过");
            return result;
        }
        // 一次批量取回运单，替代逐条 findById（P1-#11：批量发运触发 N 次远程调用）
        List<Long> ids = transportOrderIds.stream().filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, TransportOrderDTO> toMap = batchFind(ids);
        for (Long transportOrderId : ids) {
            try {
                TransportOrderDTO to = toMap.get(transportOrderId);
                if (to == null || to.getOrderId() == null) {
                    result.incrementFail("运单不存在或无关联订单: transportOrderId=" + transportOrderId);
                    continue;
                }
                String orderId = String.valueOf(to.getOrderId());
                OrderDTO orderUpdate = new OrderDTO();
                orderUpdate.setStatus(OrderStatus.IN_TRANSIT.getCode());
                if (startOrgId != null) {
                    orderUpdate.setCurrentAgencyId(String.valueOf(startOrgId));
                }
                boolean ok = updateOrderStatus(orderId, orderUpdate);
                if (ok) {
                    result.incrementSuccess();
                    log.info("[StateSync] onDriverDepart: order[{}] → IN_TRANSIT({})",
                            orderId, OrderStatus.IN_TRANSIT.getCode());
                } else {
                    result.incrementFail("order=" + orderId + " update IN_TRANSIT 失败");
                }
            } catch (Exception e) {
                log.error("[StateSync] onDriverDepart 异常: transportOrderId={}", transportOrderId, e);
                result.incrementFail("transportOrderId=" + transportOrderId + " ex=" + e.getMessage());
            }
        }
        log.info("[StateSync] onDriverDepart 完成: {}", result);
        return result;
    }

    @Override
    public StateSyncResult onTransportTaskComplete(List<Long> transportOrderIds) {
        StateSyncResult result = new StateSyncResult();
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            log.warn("[StateSync] onTransportTaskComplete: transportOrderIds 为空，跳过");
            return result;
        }
        // 一次批量取回运单，供①②两步复用，替代逐条 findById（P1-#11）
        List<Long> ids = transportOrderIds.stream().filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, TransportOrderDTO> toMap = batchFind(ids);
        // ① 运单 → ARRIVED_END(4) + SCHEDULED(3)
        for (Long transportOrderId : ids) {
            try {
                TransportOrderDTO toUpdate = new TransportOrderDTO();
                toUpdate.setStatus(TransportOrderStatus.ARRIVED_END.getCode());
                toUpdate.setSchedulingStatus(TransportOrderSchedulingStatus.SCHEDULED.getCode());
                boolean ok = updateTransportOrderStatus(transportOrderId, toUpdate);
                if (ok) {
                    log.info("[StateSync] onTransportTaskComplete: transportOrder[{}] → ARRIVED_END({})",
                            transportOrderId, TransportOrderStatus.ARRIVED_END.getCode());
                } else {
                    result.incrementFail("transportOrder=" + transportOrderId + " update ARRIVED_END 失败");
                }
            } catch (Exception e) {
                log.error("[StateSync] onTransportTaskComplete 运单更新异常: transportOrderId={}", transportOrderId, e);
                result.incrementFail("transportOrderId=" + transportOrderId + " ex=" + e.getMessage());
            }
        }
        // ② Order → OUTLETS_EX_WAREHOUSE(7)
        for (Long transportOrderId : ids) {
            try {
                TransportOrderDTO to = toMap.get(transportOrderId);
                if (to == null || to.getOrderId() == null) {
                    result.incrementFail("运单不存在或无关联订单: transportOrderId=" + transportOrderId);
                    continue;
                }
                String orderId = String.valueOf(to.getOrderId());
                OrderDTO orderUpdate = new OrderDTO();
                orderUpdate.setStatus(OrderStatus.OUTLETS_EX_WAREHOUSE.getCode());
                boolean ok = updateOrderStatus(orderId, orderUpdate);
                if (ok) {
                    result.incrementSuccess();
                    log.info("[StateSync] onTransportTaskComplete: order[{}] → OUTLETS_EX_WAREHOUSE({})",
                            orderId, OrderStatus.OUTLETS_EX_WAREHOUSE.getCode());
                } else {
                    result.incrementFail("order=" + orderId + " update OUTLETS_EX_WAREHOUSE 失败");
                }
            } catch (Exception e) {
                log.error("[StateSync] onTransportTaskComplete 订单更新异常: transportOrderId={}", transportOrderId, e);
                result.incrementFail("transportOrderId=" + transportOrderId + " ex=" + e.getMessage());
            }
        }
        log.info("[StateSync] onTransportTaskComplete 完成: {}", result);
        return result;
    }

    @Override
    public StateSyncResult onCourierDelivered(Long transportOrderId, boolean received) {
        StateSyncResult result = new StateSyncResult();
        if (transportOrderId == null) {
            log.warn("[StateSync] onCourierDelivered: transportOrderId 为空，跳过");
            return result;
        }
        try {
            TransportOrderDTO to = transportOrderFeign.findById(transportOrderId);
            if (to == null || to.getOrderId() == null) {
                result.incrementFail("运单不存在或无关联订单: transportOrderId=" + transportOrderId);
                return result;
            }
            String orderId = String.valueOf(to.getOrderId());
            String label = received ? "RECEIVED" : "REJECTION";

            // ① 运单 → RECEIVED(5) / REJECTED(6)
            TransportOrderStatus toStatus = received
                    ? TransportOrderStatus.RECEIVED
                    : TransportOrderStatus.REJECTED;
            TransportOrderDTO toUpdate = new TransportOrderDTO();
            toUpdate.setStatus(toStatus.getCode());
            boolean toOk = updateTransportOrderStatus(transportOrderId, toUpdate);
            if (!toOk) {
                result.incrementFail("运单 update " + label + " 失败: transportOrderId=" + transportOrderId);
                return result; // 运单都没推进，订单更不该写
            }
            log.info("[StateSync] onCourierDelivered: transportOrder[{}] → {}({})",
                    transportOrderId, label, toStatus.getCode());

            // ② Order → RECEIVED(10) / REJECTION(11)
            OrderStatus orderStatus = received
                    ? OrderStatus.RECEIVED
                    : OrderStatus.REJECTION;
            OrderDTO orderUpdate = new OrderDTO();
            orderUpdate.setStatus(orderStatus.getCode());
            boolean orderOk = updateOrderStatus(orderId, orderUpdate);
            if (orderOk) {
                result.incrementSuccess();
                log.info("[StateSync] onCourierDelivered: order[{}] → {}({})",
                        orderId, label, orderStatus.getCode());
            } else {
                result.incrementFail("order=" + orderId + " update " + label + " 失败");
            }
        } catch (Exception e) {
            log.error("[StateSync] onCourierDelivered 异常: transportOrderId={}, received={}",
                    transportOrderId, received, e);
            result.incrementFail("transportOrderId=" + transportOrderId + " ex=" + e.getMessage());
        }
        log.info("[StateSync] onCourierDelivered 完成: {}", result);
        return result;
    }

    // ====================== 内部统一 Feign 调用 + 结果判空 ======================

    /**
     * 批量取回运单并按 id 建索引；远程降级返回空列表，由调用方按「查无」计入失败。
     */
    private Map<Long, TransportOrderDTO> batchFind(List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<TransportOrderDTO> list = transportOrderFeign.listByIds(ids);
        if (list == null || list.isEmpty()) {
            return Map.of();
        }
        return list.stream()
                .filter(dto -> dto != null && dto.getId() != null)
                .collect(Collectors.toMap(TransportOrderDTO::getId, Function.identity(), (a, b) -> a));
    }

    /**
     * 更新运单状态并校验返回值。
     * Feign updateById 返回 null 或 DTO.id 为 null 都视为失败（状态机拦截）。
     */
    private boolean updateTransportOrderStatus(Long transportOrderId, TransportOrderDTO dto) {
        TransportOrderDTO result = transportOrderFeign.updateById(transportOrderId, dto);
        if (result == null || result.getId() == null) {
            log.warn("[StateSync] transportOrder[{}] updateById 返回空 DTO（状态机拦截或远程异常）", transportOrderId);
            return false;
        }
        return true;
    }

    /**
     * 更新订单状态并校验返回值。
     * OrderFeign.updateById 返回 String id 的 DTO；null 或 id 为 null/blank 都视为失败。
     */
    private boolean updateOrderStatus(String orderId, OrderDTO dto) {
        OrderDTO result = orderFeign.updateById(orderId, dto);
        if (result == null || result.getId() == null || result.getId().isBlank()) {
            log.warn("[StateSync] order[{}] updateById 返回空 DTO（状态机拦截或远程异常）", orderId);
            return false;
        }
        return true;
    }
}
