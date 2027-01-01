package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CostShareConfig;
import com.itxinfei.logistics.entity.TaskCost;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.entity.WorkCostAllocation;
import com.itxinfei.logistics.mapper.CostShareConfigMapper;
import com.itxinfei.logistics.mapper.TaskCostMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.TransportOrderTaskMapper;
import com.itxinfei.logistics.mapper.WorkCostAllocationMapper;
import com.itxinfei.logistics.service.ICostAllocationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * C26 精细分摊引擎实现（《96》§SPEC-4）。
 *
 * <p>分摊源＝{@code work_task_cost} 趟成本合计（与 {@link ProfitServiceImpl} 同口径）；
 * 分摊粒度＝订单（趟→work_transport_order_task→work_transport_order.order_id，去重）。
 * 重算采用「软删该趟旧有效批次 + 插入新批次」，重复调用结果幂等覆盖、不重复累加。</p>
 *
 * <p>第一版 MILEAGE/DURATION/WEIGHT/VOLUME 的<b>订单级权重数据尚未采集</b>，取数层统一给 null，
 * 由 {@link CostAllocationCalculator} 自动降级 EQUAL 并在结果与明细上标注；算法本身已由单测覆盖，
 * 待运单货物指标/采集接入后只需在 {@link #resolveTargets(Long)} 填充 metricValue。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Slf4j
@Service
public class CostAllocationServiceImpl implements ICostAllocationService {

    private static final Set<String> STRATEGIES = Set.of(
            WorkCostAllocation.STRATEGY_EQUAL,
            WorkCostAllocation.STRATEGY_RATIO,
            WorkCostAllocation.STRATEGY_MILEAGE,
            WorkCostAllocation.STRATEGY_DURATION,
            WorkCostAllocation.STRATEGY_WEIGHT,
            WorkCostAllocation.STRATEGY_VOLUME);

    @Autowired
    private TaskTransportMapper taskTransportMapper;
    @Autowired
    private TransportOrderTaskMapper transportOrderTaskMapper;
    @Autowired
    private TransportOrderMapper transportOrderMapper;
    @Autowired
    private TaskCostMapper taskCostMapper;
    @Autowired
    private WorkCostAllocationMapper allocationMapper;
    @Autowired
    private CostShareConfigMapper shareConfigMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> allocateTask(Long taskId, String strategyOverride, Long operatorId) {
        if (taskId == null) {
            throw new XfException("趟次ID不能为空", 400);
        }
        TaskTransport task = taskTransportMapper.selectById(taskId);
        if (task == null) {
            throw new XfException("趟次不存在：" + taskId, 404);
        }

        List<CostAllocationCalculator.Target> targets = resolveTargets(taskId);
        if (targets.isEmpty()) {
            throw new XfException("该趟未关联有效订单，无法分摊", 400);
        }

        BigDecimal tripCost = sumTaskCost(taskId);

        String requested = (strategyOverride != null && !strategyOverride.isBlank())
                ? strategyOverride.trim().toUpperCase()
                : resolveConfiguredStrategy(taskId);

        Map<Long, BigDecimal> ratioConfig = WorkCostAllocation.STRATEGY_RATIO.equals(requested)
                ? loadRatios(taskId) : null;

        CostAllocationCalculator.WeightResult weight =
                CostAllocationCalculator.resolveWeights(requested, targets, ratioConfig);
        CostAllocationCalculator.AmountResult amount =
                CostAllocationCalculator.allocateAmount(tripCost, weight.ratios());

        String batchNo = "C26-" + System.currentTimeMillis();

        // 幂等覆盖：逻辑删除该趟旧有效明细（@TableLogic 生成 UPDATE deleted=1）
        allocationMapper.delete(new LambdaQueryWrapper<WorkCostAllocation>()
                .eq(WorkCostAllocation::getTaskTransportId, taskId));

        List<WorkCostAllocation> items = new ArrayList<>();
        BigDecimal allocatedSum = BigDecimal.ZERO;
        for (int i = 0; i < targets.size(); i++) {
            CostAllocationCalculator.Target t = targets.get(i);
            WorkCostAllocation a = new WorkCostAllocation();
            a.setTaskTransportId(taskId);
            a.setTransportOrderId(t.transportOrderId());
            a.setOrderId(t.orderId());
            a.setStrategy(weight.strategy());
            a.setShareRatio(amount.ratios()[i]);
            a.setShareAmount(amount.amounts()[i]);
            a.setBasisValue(weight.basisValues() == null ? null : weight.basisValues()[i]);
            a.setBasisTotal(weight.basisTotal());
            a.setDegraded(weight.degraded() ? 1 : 0);
            a.setDegradeReason(weight.degradeReason());
            a.setBatchNo(batchNo);
            a.setCreateBy(operatorId);
            allocationMapper.insert(a);
            items.add(a);
            allocatedSum = allocatedSum.add(amount.amounts()[i]);
        }

        log.info("C26 趟成本重算 taskId={} strategy={} degraded={} orders={} total={} allocated={} batch={}",
                taskId, weight.strategy(), weight.degraded(), targets.size(), tripCost, allocatedSum, batchNo);

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("taskId", taskId);
        vo.put("requestedStrategy", requested);
        vo.put("strategy", weight.strategy());
        vo.put("degraded", weight.degraded());
        vo.put("degradeReason", weight.degradeReason());
        vo.put("batchNo", batchNo);
        vo.put("totalCost", tripCost);
        vo.put("allocatedSum", allocatedSum);
        vo.put("orderCount", targets.size());
        vo.put("items", items);
        return vo;
    }

    @Override
    public List<WorkCostAllocation> listByTask(Long taskId) {
        return allocationMapper.selectList(new LambdaQueryWrapper<WorkCostAllocation>()
                .eq(WorkCostAllocation::getTaskTransportId, taskId)
                .orderByAsc(WorkCostAllocation::getId));
    }

    @Override
    public List<WorkCostAllocation> listByOrder(Long orderId) {
        return allocationMapper.selectList(new LambdaQueryWrapper<WorkCostAllocation>()
                .eq(WorkCostAllocation::getOrderId, orderId)
                .orderByDesc(WorkCostAllocation::getId));
    }

    @Override
    public List<CostShareConfig> listConfigs(Long taskId) {
        LambdaQueryWrapper<CostShareConfig> wrapper = new LambdaQueryWrapper<>();
        if (taskId != null) {
            wrapper.and(q -> q.eq(CostShareConfig::getTaskTransportId, taskId)
                    .or().isNull(CostShareConfig::getTaskTransportId));
        }
        // 趟级（非空）在前，全局默认（NULL）在后；同级新配置在前
        wrapper.orderByDesc(CostShareConfig::getTaskTransportId)
                .orderByDesc(CostShareConfig::getId);
        return shareConfigMapper.selectList(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<CostShareConfig> saveConfig(Long taskId, String strategy,
                                            Map<Long, BigDecimal> orderRatios,
                                            String remark, Long operatorId) {
        String s = (strategy == null || strategy.isBlank())
                ? WorkCostAllocation.STRATEGY_EQUAL : strategy.trim().toUpperCase();
        if (!STRATEGIES.contains(s)) {
            throw new XfException("非法分摊策略：" + strategy, 400);
        }
        if (taskId == null && WorkCostAllocation.STRATEGY_RATIO.equals(s)) {
            throw new XfException("RATIO 人工比例必须配置到具体趟次，不能设为全局默认", 400);
        }
        if (taskId != null && taskTransportMapper.selectById(taskId) == null) {
            throw new XfException("趟次不存在：" + taskId, 404);
        }

        // 软删旧配置（趟级＝该趟头+明细；全局＝仅全局头），再整体重插，保证幂等覆盖
        if (taskId != null) {
            shareConfigMapper.delete(new LambdaQueryWrapper<CostShareConfig>()
                    .eq(CostShareConfig::getTaskTransportId, taskId));
        } else {
            shareConfigMapper.delete(new LambdaQueryWrapper<CostShareConfig>()
                    .isNull(CostShareConfig::getTaskTransportId)
                    .isNull(CostShareConfig::getOrderId));
        }

        CostShareConfig head = new CostShareConfig();
        head.setTaskTransportId(taskId);
        head.setStrategy(s);
        head.setOrderId(null);
        head.setShareRatio(null);
        head.setPriority(0);
        head.setEnabled(1);
        head.setRemark(remark);
        head.setCreateBy(operatorId);
        shareConfigMapper.insert(head);

        if (WorkCostAllocation.STRATEGY_RATIO.equals(s) && orderRatios != null) {
            orderRatios.forEach((orderId, ratio) -> {
                if (orderId == null || ratio == null) {
                    return;
                }
                CostShareConfig detail = new CostShareConfig();
                detail.setTaskTransportId(taskId);
                detail.setStrategy(WorkCostAllocation.STRATEGY_RATIO);
                detail.setOrderId(orderId);
                detail.setShareRatio(ratio);
                detail.setPriority(0);
                detail.setEnabled(1);
                detail.setCreateBy(operatorId);
                shareConfigMapper.insert(detail);
            });
        }
        return listConfigs(taskId);
    }

    // ============================ 内部方法 ============================

    /** 趟 → 关联运单 → 订单（按 link 顺序、orderId 去重）；metricValue 第一版统一为 null。 */
    private List<CostAllocationCalculator.Target> resolveTargets(Long taskId) {
        List<TransportOrderTask> links = transportOrderTaskMapper.selectList(
                new LambdaQueryWrapper<TransportOrderTask>()
                        .eq(TransportOrderTask::getTaskId, taskId)
                        .orderByAsc(TransportOrderTask::getId));
        if (links.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> toIds = links.stream()
                .map(TransportOrderTask::getTransportOrderId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, TransportOrder> toMap = new HashMap<>();
        if (!toIds.isEmpty()) {
            transportOrderMapper.selectList(new LambdaQueryWrapper<TransportOrder>()
                            .in(TransportOrder::getId, toIds))
                    .forEach(to -> toMap.put(to.getId(), to));
        }

        Map<Long, Long> orderToTransportOrder = new LinkedHashMap<>();
        for (TransportOrderTask link : links) {
            if (link.getTransportOrderId() == null) {
                continue;
            }
            TransportOrder to = toMap.get(link.getTransportOrderId());
            if (to == null || to.getOrderId() == null) {
                continue;
            }
            orderToTransportOrder.putIfAbsent(to.getOrderId(), to.getId());
        }

        List<CostAllocationCalculator.Target> targets = new ArrayList<>();
        // TODO C26 后续：按策略填充订单级 metricValue（MILEAGE 订单里程 / DURATION 订单时长 /
        //  WEIGHT 运单重量 / VOLUME 运单体积）；当前数据源缺失，传 null 触发计算器降级 EQUAL。
        orderToTransportOrder.forEach((orderId, toId) ->
                targets.add(new CostAllocationCalculator.Target(orderId, toId, null)));
        return targets;
    }

    private BigDecimal sumTaskCost(Long taskId) {
        return taskCostMapper.selectList(new LambdaQueryWrapper<TaskCost>()
                        .eq(TaskCost::getTaskTransportId, taskId))
                .stream()
                .map(c -> c.getAmount() == null ? BigDecimal.ZERO : c.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String resolveConfiguredStrategy(Long taskId) {
        CostShareConfig head = shareConfigMapper.selectOne(new LambdaQueryWrapper<CostShareConfig>()
                .eq(CostShareConfig::getTaskTransportId, taskId)
                .isNull(CostShareConfig::getOrderId)
                .eq(CostShareConfig::getEnabled, 1)
                .orderByDesc(CostShareConfig::getPriority)
                .orderByDesc(CostShareConfig::getId)
                .last("limit 1"));
        if (head == null) {
            head = shareConfigMapper.selectOne(new LambdaQueryWrapper<CostShareConfig>()
                    .isNull(CostShareConfig::getTaskTransportId)
                    .isNull(CostShareConfig::getOrderId)
                    .eq(CostShareConfig::getEnabled, 1)
                    .orderByDesc(CostShareConfig::getId)
                    .last("limit 1"));
        }
        if (head == null || head.getStrategy() == null || head.getStrategy().isBlank()) {
            return WorkCostAllocation.STRATEGY_EQUAL;
        }
        return head.getStrategy().trim().toUpperCase();
    }

    private Map<Long, BigDecimal> loadRatios(Long taskId) {
        List<CostShareConfig> rows = shareConfigMapper.selectList(new LambdaQueryWrapper<CostShareConfig>()
                .eq(CostShareConfig::getTaskTransportId, taskId)
                .isNotNull(CostShareConfig::getOrderId)
                .eq(CostShareConfig::getEnabled, 1));
        Map<Long, BigDecimal> ratios = new HashMap<>();
        for (CostShareConfig row : rows) {
            if (row.getOrderId() != null && row.getShareRatio() != null) {
                ratios.putIfAbsent(row.getOrderId(), row.getShareRatio());
            }
        }
        return ratios;
    }
}
