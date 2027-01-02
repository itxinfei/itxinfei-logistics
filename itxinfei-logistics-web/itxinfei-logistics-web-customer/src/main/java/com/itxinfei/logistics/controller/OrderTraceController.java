package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.component.OrderAccessException;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TraceFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.kpi.OpsKpiDayFeign;
import com.itxinfei.logistics.track.TrackAssembler;
import com.itxinfei.logistics.track.TrackFullVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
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
    private final OpsKpiDayFeign opsKpiDayFeign;
    private final OrgFeign orgFeign;

    public OrderTraceController(OrderFeign orderFeign,
                                TransportOrderFeign transportOrderFeign,
                                TransportTaskFeign transportTaskFeign,
                                TraceFeign traceFeign,
                                OrderAccess orderAccess,
                                OpsKpiDayFeign opsKpiDayFeign,
                                OrgFeign orgFeign) {
        this.orderFeign = orderFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.traceFeign = traceFeign;
        this.orderAccess = orderAccess;
        this.opsKpiDayFeign = opsKpiDayFeign;
        this.orgFeign = orgFeign;
    }

    @Operation(summary = "按订单查轨迹")
    @GetMapping("trace")
    public Result trace(String orderId) {
        if (StringUtils.isBlank(orderId)) {
            recordTraceAsync("", false, "customer_app", "orderId为空");
            return Result.error(400, "orderId不能为空");
        }
        // 归属校验唯一入口：非本人订单直接拒绝（订单不存在 400 / 越权 403）
        OrderDTO order;
        try {
            order = orderAccess.requireOwned(orderId);
        } catch (OrderAccessException e) {
            recordTraceAsync(orderId, false, "customer_app", e.getMessage());
            throw e;
        } catch (Exception e) {
            recordTraceAsync(orderId, false, "customer_app", "归属校验异常");
            throw e;
        }

        try {
            Result result = doTrace(orderId, order);
            recordTraceAsync(orderId, true, "customer_app", null);
            return result;
        } catch (Exception e) {
            recordTraceAsync(orderId, false, "customer_app", "查询异常");
            throw e;
        }
    }

    /**
     * 客户全链路轨迹（《112》§SPEC-3.2 客户 full 接口，v1；M7 §SPEC-3.7 联动的首个消费方）。
     *
     * <p>与 {@link #trace(String)} 的区别：旧接口只回 GPS 点串，本接口把「业务时间线节点
     * （下单/到自提点/核销/取消）+ 停留点（M7 识别，duration ≥ 30min 才入链）+ GPS 点」
     * 按时间升序合成一条链路，出参见 {@link TrackFullVO}。</p>
     *
     * <p><b>归属</b>：先过 {@link OrderAccess#requireOwned(String)}（与 trace 同一入口），
     * 越权直接 403 且不触发任何下游查询。停留点二次判权在 netty 侧同口径复核。</p>
     *
     * <p><b>降级</b>：停留点或 GPS 任一查询失败都只丢那一段，不整体报错——移动端
     * 「有订单就能看轨迹」的既有口径不变。</p>
     */
    @Operation(summary = "客户全链路轨迹（GPS+停留点+业务节点）")
    @GetMapping("full/{orderId}")
    public Result traceFull(@PathVariable("orderId") String orderId) {
        if (StringUtils.isBlank(orderId)) {
            recordTraceAsync("", false, "customer_app", "orderId为空");
            return Result.error(400, "orderId不能为空");
        }
        // 归属校验唯一入口：非本人订单直接拒绝（订单不存在 400 / 越权 403）
        OrderDTO order;
        try {
            order = orderAccess.requireOwned(orderId);
        } catch (OrderAccessException e) {
            recordTraceAsync(orderId, false, "customer_app", e.getMessage());
            throw e;
        } catch (Exception e) {
            recordTraceAsync(orderId, false, "customer_app", "归属校验异常");
            throw e;
        }

        try {
            TrackFullVO vo = doTraceFull(orderId, order);
            recordTraceAsync(orderId, true, "customer_app", null);
            return Result.ok().put("data", vo);
        } catch (Exception e) {
            recordTraceAsync(orderId, false, "customer_app", "查询异常");
            throw e;
        }
    }

    /**
     * 查单埋点：异步上报 base，绝不因埋点失败影响查单主流程（《55》附录 B.1「查单成功率」）。
     */
    private void recordTraceAsync(String orderId, boolean success, String channel, String failReason) {
        try {
            CompletableFuture.runAsync(() -> {
                try {
                    opsKpiDayFeign.traceQuery(orderId, success, channel, failReason);
                } catch (Exception e) {
                    log.warn("[查单埋点] 上报失败: orderId={}", orderId, e);
                }
            });
        } catch (Exception e) {
            log.warn("[查单埋点] 提交异步任务失败: orderId={}", orderId, e);
        }
    }

    /** 查单主流程（抽出以便统一包裹埋点，逻辑与原实现一致） */
    private Result doTrace(String orderId, OrderDTO order) {
        Map<String, Object> data = new HashMap<>();
        data.put("orderId", orderId);
        data.put("orderStatus", order.getStatus());

        // 运单可能尚未生成（下单后、调度前），此时轨迹为空属正常
        OrderTraceSource source = resolveTraceSource(orderId);
        TransportOrderDTO transportOrder = source.transportOrder();
        if (transportOrder != null) {
            // 雪花 ID 下发 App 保持 String，避免 JS 精度丢失
            data.put("transportOrderId",
                    transportOrder.getId() == null ? null : String.valueOf(transportOrder.getId()));
            data.put("transportOrderStatus", transportOrder.getStatus());
        } else {
            data.put("transportOrderId", null);
            data.put("transportOrderStatus", null);
        }

        List<String> taskIds = toTaskIds(source.tasks());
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

    /**
     * 全链路轨迹聚合（《112》§SPEC-2.3 / §SPEC-3.7 v1；2027-01-02 起聚合口径下沉到
     * service-oms-api 的 {@link TrackAssembler}，管理端 full/batch 复用同一实现）。
     *
     * <p>本方法只负责取数与降级：停留点/GPS 任一查询失败都只丢那一段，不整体报错——
     * 移动端「有订单就能看轨迹」的既有口径不变。</p>
     */
    private TrackFullVO doTraceFull(String orderId, OrderDTO order) {
        return TrackAssembler.assemble(order, fetchStays(order.getOrderNo()), fetchGps(orderId),
                fetchOutletArrived(orderId, order));
    }

    /**
     * 取末端「网点入库」节点原始行（《112》§SPEC-2.2；M7 批次11，与本仓管理端同口径）。
     *
     * <p>口径：状态历史里最后一次进入状态 4（OUTLETS_WAREHOUSE）的时间 + 订单当前所属网点
     * （{@code current_org_id}）的名称/层级/坐标。level 缺失时聚合器只出「已到网点」，
     * 不编造层级词。查询失败一律降级为空表——末端节点是增强项，不能拖垮整条轨迹。</p>
     */
    private List<?> fetchOutletArrived(String orderId, OrderDTO order) {
        Long id = IdUtils.parseOrNull(orderId);
        if (id == null) {
            return Collections.emptyList();
        }
        try {
            List<OrderStatusHistoryDTO> rows = orderFeign.statusHistories(String.valueOf(id));
            OrderStatusHistoryDTO last = null;
            if (rows != null) {
                Integer warehouseStatus = OrderStatus.OUTLETS_WAREHOUSE.getCode();
                for (OrderStatusHistoryDTO row : rows) {
                    if (!Integer.valueOf(warehouseStatus).equals(row.getToStatus())) {
                        continue;
                    }
                    if (last == null || (row.getChangeTime() != null
                            && (last.getChangeTime() == null || row.getChangeTime().isAfter(last.getChangeTime())))) {
                        last = row;
                    }
                }
            }
            if (last == null) {
                return Collections.emptyList();
            }
            Long orgId = IdUtils.parseOrNull(order.getCurrentAgencyId());
            OrgDTO org = null;
            if (orgId != null) {
                List<OrgDTO> orgs = orgFeign.list(null, Collections.singletonList(orgId), null, null, null);
                if (orgs != null && !orgs.isEmpty()) {
                    org = orgs.get(0);
                }
            }
            Map<String, Object> node = new HashMap<>();
            node.put("changeTime", last.getChangeTime() == null ? null
                    : last.getChangeTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            node.put("outletName", org == null ? null : org.getName());
            node.put("level", org == null ? null : org.getLevel());
            node.put("lng", org == null ? null : org.getLongitude());
            node.put("lat", org == null ? null : org.getLatitude());
            return List.of(node);
        } catch (Exception e) {
            log.warn("[全链路轨迹] 末端节点取数失败，降级为无末端节点: orderId={}, err={}", orderId, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 取停留点原始行（netty `/trace/staysByOrder`）。
     *
     * <p>失败降级为空：停留点是增强项，不能因它不可用让整条链路挂掉。</p>
     */
    private List<?> fetchStays(String orderNo) {
        if (StringUtils.isBlank(orderNo)) {
            return Collections.emptyList();
        }
        try {
            Result result = traceFeign.staysByOrder(orderNo.trim(), null, null);
            if (result != null && result.get("data") instanceof List<?> list) {
                return list;
            }
        } catch (Exception e) {
            log.warn("[全链路轨迹] 停留点查询失败，降级为无停留点: orderNo={}, err={}", orderNo, e.getMessage());
        }
        return Collections.emptyList();
    }

    /** 取 GPS 轨迹点原始行（与 {@link #doTrace} 同数据源；失败降级为空） */
    private List<?> fetchGps(String orderId) {
        List<String> taskIds = toTaskIds(resolveTraceSource(orderId).tasks());
        if (taskIds.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            Result result = traceFeign.byTasks(taskIds);
            if (result != null && result.get("data") instanceof List<?> list) {
                return list;
            }
        } catch (Exception e) {
            log.warn("[全链路轨迹] GPS 轨迹查询失败，降级为仅业务节点: orderId={}, err={}", orderId, e.getMessage());
        }
        return Collections.emptyList();
    }

    /**
     * 订单 → 运单 → 运输任务解析（trace 与 full 共用，只查一次）。
     * 运单未生成（下单后、调度前）时返回空任务列表，属正常。
     */
    private OrderTraceSource resolveTraceSource(String orderId) {
        TransportOrderDTO transportOrder = transportOrderFeign.findByOrderId(Long.valueOf(orderId));
        List<TaskTransportDTO> tasks = Collections.emptyList();
        if (transportOrder != null) {
            List<TaskTransportDTO> queried =
                    transportTaskFeign.findAllByOrderIdOrTaskId(transportOrder.getId(), null);
            if (queried != null) {
                tasks = queried;
            }
        }
        return new OrderTraceSource(transportOrder, tasks);
    }

    /** 任务列表 → netty 需要的 List&lt;String&gt;（去空去重） */
    private List<String> toTaskIds(List<TaskTransportDTO> tasks) {
        return tasks.stream()
                .map(TaskTransportDTO::getId)
                .filter(id -> id != null)
                .distinct()
                .map(String::valueOf)
                .collect(Collectors.toList());
    }

    /** 订单轨迹的运单/任务解析结果（避免两条端点各查一遍下游） */
    private record OrderTraceSource(TransportOrderDTO transportOrder, List<TaskTransportDTO> tasks) {
    }
}
