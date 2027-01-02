package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.gps.StayTypeEnum;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.component.OrderAccessException;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TraceFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.kpi.OpsKpiDayFeign;
import com.itxinfei.logistics.vo.TrackFullVO;
import com.itxinfei.logistics.vo.TrackNodeVO;
import com.itxinfei.logistics.vo.TrackNodeType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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

    /**
     * 停留点入全链路里程碑的时长门槛（《93》§SPEC-3.7 规则1：duration ≥ 30min）。
     * 短于该时长的停留（等红灯、短休）不进链路，避免时间线被噪声淹没。
     */
    private static final long MIN_STAY_SECONDS = 1800L;

    private final OrderFeign orderFeign;
    private final TransportOrderFeign transportOrderFeign;
    private final TransportTaskFeign transportTaskFeign;
    private final TraceFeign traceFeign;
    private final OrderAccess orderAccess;
    private final OpsKpiDayFeign opsKpiDayFeign;

    public OrderTraceController(OrderFeign orderFeign,
                                TransportOrderFeign transportOrderFeign,
                                TransportTaskFeign transportTaskFeign,
                                TraceFeign traceFeign,
                                OrderAccess orderAccess,
                                OpsKpiDayFeign opsKpiDayFeign) {
        this.orderFeign = orderFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.traceFeign = traceFeign;
        this.orderAccess = orderAccess;
        this.opsKpiDayFeign = opsKpiDayFeign;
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
     * 全链路轨迹聚合（《112》§SPEC-2.3 / §SPEC-3.7 v1）。
     *
     * <p>顺序：业务时间线节点（oms_order 时间字段）→ 停留点（netty staysByOrder）
     * → GPS 点（netty byTasks），最后按时间升序合并——即规格 Step4「mergeByTime」。</p>
     */
    private TrackFullVO doTraceFull(String orderId, OrderDTO order) {
        List<TrackNodeVO> nodes = new ArrayList<>();

        // 1) 业务时间线节点：现网可取的时间字段（无坐标，进时间线不上图）
        addMilestone(nodes, TrackNodeType.ORDER_CREATED, order.getCreateTime(), "已下单", order.getOrderNo());
        addMilestone(nodes, TrackNodeType.OUTLET_ARRIVED, order.getPickupArriveTime(), "已到自提点", null);
        addMilestone(nodes, TrackNodeType.DELIVERED, order.getPickupVerifyTime(), "已核销签收", null);
        if (order.getStatus() != null && order.getStatus().equals(OrderStatus.CANCELLED.getCode())) {
            addMilestone(nodes, TrackNodeType.CANCELLED, order.getCancelTime(), "已取消", order.getCancelReason());
        }

        // 2) 停留点（M7 §SPEC-3.7：duration ≥ 30min 才作为里程碑入链）
        appendStayNodes(nodes, order.getOrderNo());

        // 3) GPS 轨迹点
        appendGpsNodes(nodes, orderId);

        // 4) 时间升序合并（时间为空的排最后，保证 currentNodeIndex 指向最新的有效节点）
        nodes.sort(Comparator.comparing(TrackNodeVO::time, Comparator.nullsLast(Comparator.naturalOrder())));
        int currentIndex = nodes.isEmpty() ? -1 : nodes.size() - 1;

        return new TrackFullVO(orderId, order.getOrderNo(), order.getStatus(),
                OrderStatus.labelOf(order.getStatus()), nodes, currentIndex);
    }

    /** 加入时间线节点（时间为空则跳过——没有时间的节点进不了时间线） */
    private void addMilestone(List<TrackNodeVO> nodes, TrackNodeType type, LocalDateTime time,
                              String label, String subLabel) {
        if (time == null) {
            return;
        }
        nodes.add(new TrackNodeVO(type.name(), time, null, null, label, subLabel));
    }

    /**
     * 追加上停留点节点（netty `/trace/staysByOrder`）。
     *
     * <p>失败降级为空：轨迹接口的一贯口径是「有订单就能看」，停留点是增强项，
     * 不能因它不可用让整条链路挂掉。</p>
     */
    private void appendStayNodes(List<TrackNodeVO> nodes, String orderNo) {
        if (StringUtils.isBlank(orderNo)) {
            return;
        }
        List<?> stays;
        try {
            Result result = traceFeign.staysByOrder(orderNo.trim(), null, null);
            if (result == null || !(result.get("data") instanceof List<?> list) || list.isEmpty()) {
                return;
            }
            stays = list;
        } catch (Exception e) {
            log.warn("[全链路轨迹] 停留点查询失败，降级为无停留点: orderNo={}, err={}", orderNo, e.getMessage());
            return;
        }
        for (Object item : stays) {
            if (!(item instanceof Map<?, ?> stay)) {
                continue;
            }
            Long duration = asLong(stay.get("durationSeconds"));
            if (duration == null || duration < MIN_STAY_SECONDS) {
                continue;
            }
            String stayType = asString(stay.get("stayType"));
            nodes.add(new TrackNodeVO(TrackNodeType.STAY.name(), parseTime(stay.get("startTime")),
                    asDouble(stay.get("centerLng")), asDouble(stay.get("centerLat")),
                    "停留·" + StayTypeEnum.ofName(stayType).getDescription() + " " + formatDuration(duration),
                    null));
        }
    }

    /** 追加 GPS 轨迹点节点（与 {@link #doTrace} 同数据源；失败降级为仅业务节点） */
    private void appendGpsNodes(List<TrackNodeVO> nodes, String orderId) {
        List<String> taskIds = toTaskIds(resolveTraceSource(orderId).tasks());
        if (taskIds.isEmpty()) {
            return;
        }
        List<?> points;
        try {
            Result traceResult = traceFeign.byTasks(taskIds);
            if (traceResult == null || !(traceResult.get("data") instanceof List<?> list) || list.isEmpty()) {
                return;
            }
            points = list;
        } catch (Exception e) {
            log.warn("[全链路轨迹] GPS 轨迹查询失败，降级为仅业务节点: orderId={}, err={}", orderId, e.getMessage());
            return;
        }
        for (Object item : points) {
            if (!(item instanceof Map<?, ?> point)) {
                continue;
            }
            LocalDateTime time = parseTime(point.get("reportTime"));
            if (time == null) {
                time = parseTime(point.get("time"));
            }
            Double lng = asDouble(point.get("lng"));
            if (lng == null) {
                lng = asDouble(point.get("longitude"));
            }
            Double lat = asDouble(point.get("lat"));
            if (lat == null) {
                lat = asDouble(point.get("latitude"));
            }
            nodes.add(new TrackNodeVO(TrackNodeType.GPS_POINT.name(), time, lng, lat, null, null));
        }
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

    /** 停留点时长文案：「45分钟」/「2小时10分」/「3小时” */
    private static String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours <= 0) {
            return minutes + "分钟";
        }
        return minutes == 0 ? hours + "小时" : hours + "小时" + minutes + "分";
    }

    /** 下游时间字段解析：兼容 ISO（Jackson 默认）与 "yyyy-MM-dd HH:mm:ss"（含可选毫秒） */
    private static LocalDateTime parseTime(Object value) {
        String text = asString(value);
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.trim();
        List<DateTimeFormatter> formatters = List.of(
                DateTimeFormatter.ISO_LOCAL_DATE_TIME,
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        for (DateTimeFormatter formatter : formatters) {
            try {
                return LocalDateTime.parse(normalized, formatter);
            } catch (Exception ignored) {
                // 换上一种格式再试
            }
        }
        return null;
    }

    private static Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double asDouble(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 订单轨迹的运单/任务解析结果（避免两条端点各查一遍下游） */
    private record OrderTraceSource(TransportOrderDTO transportOrder, List<TaskTransportDTO> tasks) {
    }
}
