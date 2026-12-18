package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TraceFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 客户订单轨迹查询。
 *
 * <p>把"我的订单"串到在途轨迹：订单 → 运单 → 运输任务 → xinfei_tms.iot_truck_location 轨迹点。
 * 对外路径 {@code /api/web-customer/orderTrace/trace}。全程先做 memberId 归属校验，
 * 任何一环缺失都返回空轨迹，不报错，保证小程序在下单后、调度前也能正常展示状态。</p>
 */
@Slf4j
@Tag(name = "客户订单轨迹")
@RestController
@RequestMapping("orderTrace")
public class OrderTraceController {

    private final OrderFeign orderFeign;
    private final TransportOrderFeign transportOrderFeign;
    private final TransportTaskFeign transportTaskFeign;
    private final TraceFeign traceFeign;
    private final OrderAccess orderAccess;

    public OrderTraceController(OrderFeign orderFeign,
                                TransportOrderFeign transportOrderFeign,
                                TransportTaskFeign transportTaskFeign,
                                TraceFeign traceFeign,
                                OrderAccess orderAccess) {
        this.orderFeign = orderFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.traceFeign = traceFeign;
        this.orderAccess = orderAccess;
    }

    @Operation(summary = "按订单查轨迹")
    @GetMapping("trace")
    public Result trace(String orderId) {
        if (StringUtils.isBlank(orderId)) {
            return Result.error(400, "orderId不能为空");
        }
        // 归属校验唯一入口：非本人订单直接拒绝（订单不存在 400 / 越权 403）
        OrderDTO order = orderAccess.requireOwned(orderId);

        Map<String, Object> data = new HashMap<>();
        data.put("orderId", orderId);
        data.put("orderStatus", order.getStatus());

        // 运单可能尚未生成（下单后、调度前），此时轨迹为空属正常
        List<TaskTransportDTO> tasks = Collections.emptyList();
        TransportOrderDTO transportOrder = transportOrderFeign.findByOrderId(Long.valueOf(orderId));
        if (transportOrder != null) {
            // 雪花 ID 下发 App 保持 String，避免 JS 精度丢失
            data.put("transportOrderId",
                    transportOrder.getId() == null ? null : String.valueOf(transportOrder.getId()));
            data.put("transportOrderStatus", transportOrder.getStatus());
            List<TaskTransportDTO> queried =
                    transportTaskFeign.findAllByOrderIdOrTaskId(transportOrder.getId(), null);
            if (queried != null) {
                tasks = queried;
            }
        } else {
            data.put("transportOrderId", null);
            data.put("transportOrderStatus", null);
        }

        // traceFeign.byTasks 形参为 List<String>；运输任务 ID 在此转 String
        List<String> taskIds = tasks.stream()
                .map(TaskTransportDTO::getId)
                .filter(id -> id != null)
                .distinct()
                .map(String::valueOf)
                .collect(Collectors.toList());

        Object tracks = Collections.emptyList();
        if (!taskIds.isEmpty()) {
            Result traceResult = traceFeign.byTasks(taskIds);
            if (traceResult != null && traceResult.get("data") != null) {
                tracks = traceResult.get("data");
            }
        }
        data.put("tracks", tracks);
        log.info("[订单轨迹] orderId={}, 运输任务数={}, 轨迹点已返回", orderId, taskIds.size());
        return Result.ok().put("data", data);
    }
}
