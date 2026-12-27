package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.entity.TaskCost;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.entity.WorkCostAllocation;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.TaskCostMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.TransportOrderTaskMapper;
import com.itxinfei.logistics.mapper.WorkCostAllocationMapper;
import com.itxinfei.logistics.service.IProfitService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 利润查询 Service 实现（P0-6d / FIN-4）
 *
 * <p>数据链（《21》§FIN-4）：work_task_cost(task_transport_id) + TransportOrderTask →
 * TransportOrder.orderId → OrderFeign.findByIds → Order.amount。
 * 一次 feign 批量聚合，避免逐趟 N+1。</p>
 *
 * <p>C26（《96》§SPEC-4）：订单成本分摊优先读 {@code work_cost_allocation} 持久化批次；
 * 无批次时用 {@link CostAllocationCalculator} 实时 EQUAL 计算（GET 不写库），替换原内联 divide。</p>
 */
@Slf4j
@Service
public class ProfitServiceImpl implements IProfitService {

    private static final int SUMMARY_TRIP_LIMIT = 200;
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    @Autowired
    private TaskCostMapper taskCostMapper;
    @Autowired
    private TaskTransportMapper taskTransportMapper;
    @Autowired
    private TransportOrderMapper transportOrderMapper;
    @Autowired
    private TransportOrderTaskMapper transportOrderTaskMapper;
    @Autowired
    private WorkCostAllocationMapper workCostAllocationMapper;
    @Autowired
    private OrderFeign orderFeign;

    @Override
    public Map<String, Object> taskProfit(Long taskTransportId) {
        // 成本
        List<TaskCost> costItems = taskCostMapper.selectList(new LambdaQueryWrapper<TaskCost>()
                .eq(TaskCost::getTaskTransportId, taskTransportId)
                .orderByDesc(TaskCost::getOccurTime));
        BigDecimal cost = sumCost(costItems);
        // 收入
        List<OrderDTO> orders = tripOrders(taskTransportId);
        BigDecimal income = sumAmount(orders);
        BigDecimal profit = income.subtract(cost);
        Map<String, Object> vo = baseVo(income, cost, profit);
        vo.put("taskId", taskTransportId);
        vo.put("orderCount", orders.size());
        vo.put("costItems", costItems);
        return vo;
    }

    @Override
    public Map<String, Object> orderProfit(Long orderId) {
        // 找该单的运单（V1 取最近一条）→ 其趟
        List<TransportOrder> tos = transportOrderMapper.selectList(new LambdaQueryWrapper<TransportOrder>()
                .eq(TransportOrder::getOrderId, orderId)
                .orderByDesc(TransportOrder::getId));
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal costShare = BigDecimal.ZERO;
        Long taskId = null;
        String allocStrategy = WorkCostAllocation.STRATEGY_EQUAL;
        Integer allocDegraded = 0;
        String allocReason = null;
        String allocBatch = null;
        boolean allocPersisted = false;
        if (!tos.isEmpty()) {
            TransportOrder to = tos.get(0);
            // taskId 语义＝趟次 work_task_transport.id，须由运单反查关联表取得（R-work-002）。
            TransportOrderTask link = transportOrderTaskMapper.selectOne(new LambdaQueryWrapper<TransportOrderTask>()
                    .eq(TransportOrderTask::getTransportOrderId, to.getId())
                    .orderByDesc(TransportOrderTask::getId)
                    .last("limit 1"));
            if (link != null) {
                taskId = link.getTaskId();
            }
            // 趟成本（与 C26 分摊引擎同口径）；查不到趟次关联时保持 0 分摊，不虚构数据
            List<TaskCost> costItems = taskId == null ? List.of()
                    : taskCostMapper.selectList(new LambdaQueryWrapper<TaskCost>()
                            .eq(TaskCost::getTaskTransportId, taskId));
            BigDecimal tripCost = sumCost(costItems);

            // C26：优先读该订单在该趟的持久化分摊结果；无批次时用统一计算器实时 EQUAL（GET 不写库）
            if (taskId != null) {
                WorkCostAllocation saved = workCostAllocationMapper.selectOne(
                        new LambdaQueryWrapper<WorkCostAllocation>()
                                .eq(WorkCostAllocation::getTaskTransportId, taskId)
                                .eq(WorkCostAllocation::getOrderId, orderId)
                                .orderByDesc(WorkCostAllocation::getId)
                                .last("limit 1"));
                if (saved != null && saved.getShareAmount() != null) {
                    costShare = saved.getShareAmount();
                    allocStrategy = saved.getStrategy();
                    allocDegraded = saved.getDegraded() == null ? 0 : saved.getDegraded();
                    allocReason = saved.getDegradeReason();
                    allocBatch = saved.getBatchNo();
                    allocPersisted = true;
                } else {
                    List<Long> tripOrderIds = tripOrderIds(taskId);
                    int idx = tripOrderIds.indexOf(orderId);
                    if (!tripOrderIds.isEmpty() && idx >= 0) {
                        List<CostAllocationCalculator.Target> targets = tripOrderIds.stream()
                                .map(oid -> new CostAllocationCalculator.Target(oid, null, null))
                                .collect(Collectors.toList());
                        CostAllocationCalculator.WeightResult wr = CostAllocationCalculator.resolveWeights(
                                WorkCostAllocation.STRATEGY_EQUAL, targets, null);
                        CostAllocationCalculator.AmountResult ar =
                                CostAllocationCalculator.allocateAmount(tripCost, wr.ratios());
                        costShare = ar.amounts()[idx];
                    }
                }
            }
            List<OrderDTO> orders = orderFeign.findByIds(List.of(String.valueOf(orderId)));
            income = sumAmount(orders);
        }
        BigDecimal profit = income.subtract(costShare);
        Map<String, Object> vo = baseVo(income, costShare, profit);
        vo.put("orderId", orderId);
        vo.put("taskTransportId", taskId);
        vo.put("allocationStrategy", allocStrategy);
        vo.put("allocationDegraded", allocDegraded);
        vo.put("allocationDegradeReason", allocReason);
        vo.put("allocationBatchNo", allocBatch);
        vo.put("allocationPersisted", allocPersisted);
        vo.put("allocation", buildAllocationText(allocStrategy, allocDegraded, allocReason, allocPersisted));
        return vo;
    }

    @Override
    public List<Map<String, Object>> summary() {
        List<Map<String, Object>> trips = tripProfitList(SUMMARY_TRIP_LIMIT);
        Map<String, List<Map<String, Object>>> byMonth = trips.stream()
                .collect(Collectors.groupingBy(t -> String.valueOf(t.get("month")), LinkedHashMap::new, Collectors.toList()));
        return byMonth.entrySet().stream()
                .sorted(Map.Entry.<String, List<Map<String, Object>>>comparingByKey().reversed())
                .map(e -> {
                    List<Map<String, Object>> list = e.getValue();
                    BigDecimal income = list.stream().map(t -> (BigDecimal) t.get("income")).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal cost = list.stream().map(t -> (BigDecimal) t.get("cost")).reduce(BigDecimal.ZERO, BigDecimal::add);
                    Map<String, Object> m = baseVo(income, cost, income.subtract(cost));
                    m.put("month", e.getKey());
                    m.put("tripCount", list.size());
                    return m;
                }).collect(Collectors.toList());
    }

    @Override
    public Map<String, Object> ranking() {
        List<Map<String, Object>> trips = tripProfitList(SUMMARY_TRIP_LIMIT);
        trips.sort(Comparator.comparing(t -> (BigDecimal) t.get("profit"), Comparator.reverseOrder()));
        List<Map<String, Object>> top = trips.stream().limit(5).collect(Collectors.toList());
        List<Map<String, Object>> bottom = trips.stream()
                .skip(Math.max(0, trips.size() - 5))
                .sorted(Comparator.comparing(t -> (BigDecimal) t.get("profit")))
                .collect(Collectors.toList());
        Map<String, Object> vo = new HashMap<>();
        vo.put("top", top);
        vo.put("bottom", bottom);
        return vo;
    }

    /**
     * 近 limit 趟的利润列表（一次 feign 批量取订单金额）。
     * 每项：{taskId, month, income, cost, profit, orderCount}
     */
    private List<Map<String, Object>> tripProfitList(int limit) {
        List<TaskTransport> tasks = taskTransportMapper.selectList(new LambdaQueryWrapper<TaskTransport>()
                .orderByDesc(TaskTransport::getId)
                .last("limit " + limit));
        if (tasks.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> taskIds = tasks.stream().map(TaskTransport::getId).collect(Collectors.toList());
        // 趟 → 运单 → 订单
        List<TransportOrderTask> links = transportOrderTaskMapper.selectList(
                new LambdaQueryWrapper<TransportOrderTask>().in(TransportOrderTask::getTaskId, taskIds));
        Map<Long, List<Long>> taskToToIds = links.stream().collect(Collectors.groupingBy(
                TransportOrderTask::getTaskId,
                Collectors.mapping(TransportOrderTask::getTransportOrderId, Collectors.toList())));
        List<Long> toIds = links.stream().map(TransportOrderTask::getTransportOrderId).distinct().collect(Collectors.toList());
        Map<Long, Long> toIdToOrderId = new HashMap<>();
        if (!toIds.isEmpty()) {
            transportOrderMapper.selectList(new LambdaQueryWrapper<TransportOrder>().in(TransportOrder::getId, toIds))
                    .forEach(to -> toIdToOrderId.put(to.getId(), to.getOrderId()));
        }
        // 一次 feign 批量取订单金额
        List<Long> orderIds = toIdToOrderId.values().stream().filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        Map<String, BigDecimal> orderAmount = new HashMap<>();
        if (!orderIds.isEmpty()) {
            List<String> idStrs = orderIds.stream().map(String::valueOf).collect(Collectors.toList());
            List<OrderDTO> orders = orderFeign.findByIds(idStrs);
            if (orders != null) {
                orders.forEach(o -> orderAmount.put(String.valueOf(o.getId()), o.getAmount() == null ? BigDecimal.ZERO : o.getAmount()));
            }
        }
        // 成本按趟分组
        Map<Long, BigDecimal> costByTask = taskCostMapper.selectList(
                        new LambdaQueryWrapper<TaskCost>().in(TaskCost::getTaskTransportId, taskIds))
                .stream().collect(Collectors.groupingBy(TaskCost::getTaskTransportId,
                        Collectors.reducing(BigDecimal.ZERO, c -> c.getAmount() == null ? BigDecimal.ZERO : c.getAmount(), BigDecimal::add)));
        // 逐趟组装
        List<Map<String, Object>> result = new ArrayList<>();
        for (TaskTransport task : tasks) {
            BigDecimal income = taskToToIds.getOrDefault(task.getId(), List.of()).stream()
                    .map(toIdToOrderId::get).filter(java.util.Objects::nonNull)
                    .map(oid -> orderAmount.getOrDefault(String.valueOf(oid), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cost = costByTask.getOrDefault(task.getId(), BigDecimal.ZERO);
            Map<String, Object> vo = baseVo(income, cost, income.subtract(cost));
            vo.put("taskId", task.getId());
            vo.put("month", task.getCreateTime() == null ? "" : task.getCreateTime().format(MONTH_FMT));
            result.add(vo);
        }
        return result;
    }

    /** 单趟关联订单（趟→运单→订单，Feign 取详情） */
    private List<OrderDTO> tripOrders(Long taskTransportId) {
        List<TransportOrderTask> links = transportOrderTaskMapper.selectList(
                new LambdaQueryWrapper<TransportOrderTask>().eq(TransportOrderTask::getTaskId, taskTransportId));
        if (links.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> toIds = links.stream().map(TransportOrderTask::getTransportOrderId).collect(Collectors.toList());
        List<Long> orderIds = transportOrderMapper.selectList(
                        new LambdaQueryWrapper<TransportOrder>().in(TransportOrder::getId, toIds))
                .stream().map(TransportOrder::getOrderId).filter(java.util.Objects::nonNull).collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<OrderDTO> orders = orderFeign.findByIds(
                orderIds.stream().map(String::valueOf).collect(Collectors.toList()));
        return orders == null ? new ArrayList<>() : orders;
    }

    /** 趟内去重订单ID（仅本地 mapper，不触发 Feign），顺序与关联记录一致。 */
    private List<Long> tripOrderIds(Long taskTransportId) {
        List<TransportOrderTask> links = transportOrderTaskMapper.selectList(
                new LambdaQueryWrapper<TransportOrderTask>().eq(TransportOrderTask::getTaskId, taskTransportId));
        if (links.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> toIds = links.stream().map(TransportOrderTask::getTransportOrderId)
                .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        if (toIds.isEmpty()) {
            return new ArrayList<>();
        }
        return transportOrderMapper.selectList(new LambdaQueryWrapper<TransportOrder>()
                        .in(TransportOrder::getId, toIds))
                .stream().map(TransportOrder::getOrderId)
                .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
    }

    private String buildAllocationText(String strategy, Integer degraded, String reason, boolean persisted) {
        String s = strategy == null ? WorkCostAllocation.STRATEGY_EQUAL : strategy;
        String label;
        if (WorkCostAllocation.STRATEGY_RATIO.equals(s)) {
            label = "人工比例分摊";
        } else if (WorkCostAllocation.STRATEGY_MILEAGE.equals(s)) {
            label = "里程分摊";
        } else if (WorkCostAllocation.STRATEGY_DURATION.equals(s)) {
            label = "时长分摊";
        } else if (WorkCostAllocation.STRATEGY_WEIGHT.equals(s)) {
            label = "重量分摊";
        } else if (WorkCostAllocation.STRATEGY_VOLUME.equals(s)) {
            label = "体积分摊";
        } else {
            label = "均摊";
        }
        String text = (persisted ? "" : "实时") + label;
        if (degraded != null && degraded == 1) {
            text += "（已降级均摊" + (reason == null || reason.isBlank() ? "" : "：" + reason) + "）";
        } else if (!persisted) {
            text += "（未生成持久化批次，可调用重算接口落库）";
        }
        return text;
    }

    private BigDecimal sumCost(List<TaskCost> items) {
        return items.stream().map(c -> c.getAmount() == null ? BigDecimal.ZERO : c.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumAmount(List<OrderDTO> orders) {
        return orders.stream().map(o -> o.getAmount() == null ? BigDecimal.ZERO : o.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Map<String, Object> baseVo(BigDecimal income, BigDecimal cost, BigDecimal profit) {
        Map<String, Object> vo = new HashMap<>();
        vo.put("income", income);
        vo.put("cost", cost);
        vo.put("profit", profit);
        if (income.compareTo(BigDecimal.ZERO) > 0) {
            vo.put("marginRate", profit.multiply(BigDecimal.valueOf(100))
                    .divide(income, 2, RoundingMode.HALF_UP) + "%");
        } else {
            vo.put("marginRate", null);
        }
        return vo;
    }
}
