package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ManagerTraceFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.track.TrackAssembler;
import com.itxinfei.logistics.track.TrackFullVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 管理端订单全链路轨迹（《112》§SPEC-3.2 接口清单第 2、3 行：full / batch）。
 *
 * <p>聚合逻辑不在本类重复实现——统一走 service-oms-api 的 {@link TrackAssembler}，
 * 与 web-customer 的 {@code OrderTraceController.traceFull} 同口径（节点类型、停留门槛、
 * 文案、排序），避免客户端与管理端两套时间线。</p>
 *
 * <p><b>判权</b>：管理端看全部订单，不做 member 归属校验（客户侧才校验），沿用仓库既有
 * permission 码 {@code order:detail}（full）/ {@code order:list}（batch）——这两个码已在
 * 基线 {@code sql/xinfei_tms_full_20261223.sql} 播种；新造权限码会因 *.sql 不入库导致
 * 他人拉取后 403。《112》§SPEC-3.2.1 写的 {@code @SaCheckRole("DISPATCHER"/"OPERATIONS_MANAGER")}
 * 属角色矩阵目标态，需在 sys_role_menu 绑定后由调用方叠加，本批先按现网可落地的最小权限落地。</p>
 *
 * <p><b>降级</b>：停留点/GPS 任一查询失败只丢那一段；批量场景下单订单聚合失败返回空链路
 * 占位（{@code currentNodeIndex=-1}），不影响整批——大屏要的是「有多少单能画」而不是整屏报错。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Tag(name = "订单轨迹")
@RestController
@RequestMapping("/orderTrace")
public class ManagerOrderTraceController {

    /** 批量轨迹单次上限（《112》§SPEC-3.2 性能 AC 的目标场景：100 单） */
    private static final int MAX_BATCH_ORDERS = 100;

    /** netty /trace/byTasks 的单次任务上限（netty GpsTraceController.MAX_TASK_QUERY_SIZE=50） */
    private static final int NETTY_TASK_BATCH = 50;

    /**
     * 批量聚合专用守护线程池：逐单取数要打下游 Feign（运单/任务/停留点），串行会把 100 单拖成分钟级。
     * 必须 daemon——进程退出时未完成的聚合直接丢弃，不阻塞关停。
     */
    private static final ExecutorService TRACE_EXECUTOR = Executors.newFixedThreadPool(
            Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors())),
            runnable -> {
                Thread thread = new Thread(runnable, "mgr-order-trace-batch");
                thread.setDaemon(true);
                return thread;
            });

    private final OrderFeign orderFeign;
    private final TransportOrderFeign transportOrderFeign;
    private final TransportTaskFeign transportTaskFeign;
    private final ManagerTraceFeign traceFeign;

    public ManagerOrderTraceController(OrderFeign orderFeign,
                                       TransportOrderFeign transportOrderFeign,
                                       TransportTaskFeign transportTaskFeign,
                                       ManagerTraceFeign traceFeign) {
        this.orderFeign = orderFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.traceFeign = traceFeign;
    }

    /**
     * 管理端全链路轨迹。
     *
     * <p>路径对外是 {@code /api/manager/orderTrace/full/{orderId}}（网关补 /api/manager 前缀，
     * 参照 DispatchOpsController 注释口径）。</p>
     */
    @Operation(summary = "管理端全链路轨迹（业务节点+停留点+GPS）")
    @GetMapping("/full/{orderId}")
    @SaCheckPermission("order:detail")
    public Result full(@PathVariable("orderId") String orderId) {
        Long id = IdUtils.parseOrNull(orderId);
        if (id == null) {
            // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
            throw new XfException("订单ID不合法", 400);
        }
        OrderDTO order = orderFeign.findById(String.valueOf(id));
        if (order == null) {
            return Result.error(400, "订单不存在");
        }
        return Result.ok().put("data", assemble(order, taskIdsOf(order)));
    }

    /**
     * 批量全链路轨迹（调度大屏用，《112》§SPEC-3.2 第 3 行）。
     *
     * @param orderIds 逗号分隔订单ID（去空去重，最多 100 个）
     * @return 与入参顺序一一对应的 {@link TrackFullVO} 列表；订单不存在或聚合失败的位置返回空链路占位
     */
    @Operation(summary = "批量全链路轨迹（调度大屏）")
    @GetMapping("/batch")
    @SaCheckPermission("order:list")
    public Result batch(@RequestParam("orderIds") String orderIds) {
        List<Long> ids = parseDistinctIds(orderIds);
        if (ids.isEmpty()) {
            return Result.error(400, "orderIds不能为空");
        }
        if (ids.size() > MAX_BATCH_ORDERS) {
            return Result.error(400, "单次最多查询" + MAX_BATCH_ORDERS + "个订单");
        }
        Map<Long, OrderDTO> orderMap = indexOrders(fetchOrders(ids));

        // 阶段1：并行解析各单的运输任务ID（单挂只丢该单 GPS，不拖累整批）
        Map<Long, List<String>> taskIdsByOrder = new HashMap<>();
        runAll(ids.stream()
                .<Callable<Void>>map(id -> () -> {
                    OrderDTO order = orderMap.get(id);
                    if (order != null) {
                        try {
                            taskIdsByOrder.put(id, taskIdsOf(order));
                        } catch (Exception e) {
                            log.warn("[批量轨迹] 任务解析失败，该单降级为无GPS: orderId={}, err={}", id, e.getMessage());
                        }
                    }
                    return null;
                })
                .toList());

        // 阶段2：任务ID合并去重后分片查 GPS（netty 单批上限 50），按订单归组
        Map<String, Long> taskOwner = new LinkedHashMap<>();
        for (Map.Entry<Long, List<String>> entry : taskIdsByOrder.entrySet()) {
            for (String taskId : entry.getValue()) {
                taskOwner.putIfAbsent(taskId, entry.getKey());
            }
        }
        Map<Long, List<Object>> gpsByOrder = fetchGpsGrouped(new ArrayList<>(taskOwner.keySet()), taskOwner);

        // 阶段3：并行聚合成出参，保持入参顺序；单挂返回空链路占位
        List<TrackFullVO> result = new ArrayList<>(Collections.nCopies(ids.size(), null));
        List<Callable<Void>> jobs = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            final int index = i;
            final Long id = ids.get(i);
            jobs.add(() -> {
                OrderDTO order = orderMap.get(id);
                if (order == null) {
                    result.set(index, emptyTrack(id));
                    return null;
                }
                try {
                    result.set(index, TrackAssembler.assemble(order,
                            fetchStays(order.getOrderNo()),
                            gpsByOrder.getOrDefault(id, Collections.emptyList())));
                } catch (Exception e) {
                    log.warn("[批量轨迹] 单订单聚合失败，占位返回: orderId={}, err={}", id, e.getMessage());
                    result.set(index, emptyTrack(id));
                }
                return null;
            });
        }
        runAll(jobs);
        return Result.ok().put("data", result);
    }

    /** 单个订单聚合（full 与 batch 阶段3 共用） */
    private TrackFullVO assemble(OrderDTO order, List<String> taskIds) {
        return TrackAssembler.assemble(order, fetchStays(order.getOrderNo()), fetchGps(taskIds));
    }

    /** 订单 → 运单 → 运输任务ID；任一步缺失都返回空列表（下单后、调度前无运单属正常） */
    private List<String> taskIdsOf(OrderDTO order) {
        Long orderId = IdUtils.parseOrNull(order.getId());
        if (orderId == null) {
            return Collections.emptyList();
        }
        TransportOrderDTO waybill = transportOrderFeign.findByOrderId(orderId);
        if (waybill == null || waybill.getId() == null) {
            return Collections.emptyList();
        }
        List<TaskTransportDTO> tasks = transportTaskFeign.findAllByOrderIdOrTaskId(waybill.getId(), null);
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyList();
        }
        return tasks.stream()
                .map(TaskTransportDTO::getId)
                .filter(taskId -> taskId != null)
                .distinct()
                .map(String::valueOf)
                .toList();
    }

    /** 取停留点原始行（netty staysByOrder）；失败降级为空——停留点是增强项，不能让它挂掉整条链路 */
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

    /** 取 GPS 点（按 50 个任务一片多次调用，合并结果）；单片失败只丢该片 */
    private List<?> fetchGps(List<String> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Object> all = new ArrayList<>();
        for (List<String> slice : partition(taskIds, NETTY_TASK_BATCH)) {
            all.addAll(fetchRaw(slice));
        }
        return all;
    }

    /** 批量场景：一次取回全部任务的 GPS 并按订单归组（分片调用，单片失败只丢该片） */
    private Map<Long, List<Object>> fetchGpsGrouped(List<String> taskIds, Map<String, Long> taskOwner) {
        Map<Long, List<Object>> grouped = new HashMap<>();
        if (taskIds.isEmpty()) {
            return grouped;
        }
        for (List<String> slice : partition(taskIds, NETTY_TASK_BATCH)) {
            for (Object row : fetchRaw(slice)) {
                if (!(row instanceof Map<?, ?> point)) {
                    continue;
                }
                Long taskId = IdUtils.parseOrNull(point.get("transportTaskId"));
                if (taskId == null) {
                    taskId = IdUtils.parseOrNull(point.get("transport_task_id"));
                }
                Long owner = taskId == null ? null : taskOwner.get(String.valueOf(taskId));
                if (owner == null) {
                    continue;
                }
                grouped.computeIfAbsent(owner, key -> new ArrayList<>()).add(row);
            }
        }
        return grouped;
    }

    /** 单次 byTasks 调用；失败降级为空并告警 */
    private List<?> fetchRaw(List<String> taskIds) {
        try {
            Result result = traceFeign.byTasks(taskIds);
            if (result != null && result.get("data") instanceof List<?> list) {
                return list;
            }
        } catch (Exception e) {
            log.warn("[全链路轨迹] GPS 轨迹查询失败，该批任务降级: taskCount={}, err={}", taskIds.size(), e.getMessage());
        }
        return Collections.emptyList();
    }

    /** 批量取单；findByIds 整体失败时降级为逐单查询（逐单再失败只丢该单） */
    private List<OrderDTO> fetchOrders(List<Long> ids) {
        try {
            List<OrderDTO> orders = orderFeign.findByIds(ids.stream().map(String::valueOf).toList());
            return orders == null ? Collections.emptyList() : orders;
        } catch (Exception e) {
            log.warn("[批量轨迹] 批量取单失败，降级逐单查询: err={}", e.getMessage());
        }
        List<OrderDTO> fallback = new ArrayList<>();
        for (Long id : ids) {
            try {
                OrderDTO order = orderFeign.findById(String.valueOf(id));
                if (order != null) {
                    fallback.add(order);
                }
            } catch (Exception e) {
                log.warn("[批量轨迹] 单订单查询失败，跳过: orderId={}, err={}", id, e.getMessage());
            }
        }
        return fallback;
    }

    /** 批量取单结果按订单ID建索引（OrderDTO.id 是 String 过渡口径，统一回转 Long） */
    private static Map<Long, OrderDTO> indexOrders(List<OrderDTO> orders) {
        Map<Long, OrderDTO> map = new HashMap<>();
        if (orders == null) {
            return map;
        }
        for (OrderDTO order : orders) {
            if (order == null) {
                continue;
            }
            Long id = IdUtils.parseOrNull(order.getId());
            if (id != null) {
                map.put(id, order);
            }
        }
        return map;
    }

    /** 逗号分隔ID解析：去空、逐项校验、保序去重；空白返回空列表 */
    private static List<Long> parseDistinctIds(String raw) {
        if (StringUtils.isBlank(raw)) {
            return Collections.emptyList();
        }
        List<Long> ids = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (String part : StringUtils.split(raw, ',')) {
            Long id = IdUtils.parseOrNull(part);
            if (id != null && seen.add(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** 空链路占位：订单不存在 / 单订单聚合失败时返回，保证批量出参与入参等长、位置可对应 */
    private static TrackFullVO emptyTrack(Long orderId) {
        return new TrackFullVO(String.valueOf(orderId), null, null, null, Collections.emptyList(), -1);
    }

    private static <T> List<List<T>> partition(List<T> source, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < source.size(); i += size) {
            parts.add(new ArrayList<>(source.subList(i, Math.min(i + size, source.size()))));
        }
        return parts;
    }

    /** 提交全部子任务并等待完成；单个子任务异常只记日志（任务内部已自降级），不中断整批 */
    private static void runAll(List<Callable<Void>> jobs) {
        try {
            for (Future<Void> future : TRACE_EXECUTOR.invokeAll(jobs)) {
                try {
                    future.get();
                } catch (ExecutionException e) {
                    log.warn("[批量轨迹] 子任务异常: {}", e.getMessage());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[批量轨迹] 被中断，剩余子任务不再等待");
        }
    }
}
