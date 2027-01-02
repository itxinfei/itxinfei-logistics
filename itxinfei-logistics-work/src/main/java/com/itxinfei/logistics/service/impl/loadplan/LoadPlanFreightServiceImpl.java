package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.WorkCostAllocation;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanFreight;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanFreightMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.service.impl.CostAllocationCalculator;
import com.itxinfei.logistics.service.loadplan.ILoadPlanFreightService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * POD-07 零担拼车运费按比例拆分实现。
 *
 * <p>分摊源＝调度在配载方案上录入的整车运费总额（{@code work_load_plan} 无运费字段，
 * 口径由调用方传入，不从客户账单反推：拼车组与客户账单不是一一对应关系）；
 * 分摊粒度＝装车清单 {@code work_load_plan_order} 的订单（同订单多行按运单合并权重）；
 * 权重优先取<b>实际已装</b>（{@code loaded_*}），未装车时回落<b>计划量</b>（{@code planned_*}），
 * 两者都为空的订单不参与拆分并计入 {@code skipped}。</p>
 *
 * <p>金额拆分直接复用 {@link CostAllocationCalculator#allocateAmount}（最大余数法、单位分、
 * 末单吸收尾差），保证 Σ 分摊额与整车运费分毫不差；重算＝软删该方案旧有效批次 + 插新批次，
 * 重复调用幂等覆盖、不重复累加。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class LoadPlanFreightServiceImpl implements ILoadPlanFreightService {

    /** 默认策略：零担拼车计费以计费重量为主口径 */
    private static final String DEFAULT_STRATEGY = WorkLoadPlanFreight.STRATEGY_WEIGHT;

    private static final Set<String> STRATEGIES = Set.of(
            WorkLoadPlanFreight.STRATEGY_QUANTITY,
            WorkLoadPlanFreight.STRATEGY_WEIGHT,
            WorkLoadPlanFreight.STRATEGY_VOLUME,
            WorkLoadPlanFreight.STRATEGY_EQUAL);

    @Autowired
    private WorkLoadPlanMapper planMapper;
    @Autowired
    private WorkLoadPlanOrderMapper planOrderMapper;
    @Autowired
    private WorkLoadPlanFreightMapper freightMapper;

    @Override
    public Map<String, Object> preview(Long planId, BigDecimal totalFreight, String strategy) {
        Calc calc = calculate(planId, totalFreight, strategy);
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < calc.aggs.size(); i++) {
            Agg agg = calc.aggs.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("orderId", agg.orderId);
            item.put("transportOrderId", agg.transportOrderId);
            item.put("basisValue", calc.basisValues == null ? null : calc.basisValues[i]);
            item.put("shareRatio", calc.ratios[i]);
            item.put("shareAmount", calc.amounts[i]);
            items.add(item);
        }
        Map<String, Object> vo = head(calc);
        vo.put("preview", true);
        vo.put("items", items);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> allocate(Long planId, BigDecimal totalFreight, String strategy, Long operatorId) {
        Calc calc = calculate(planId, totalFreight, strategy);
        if (calc.aggs.isEmpty()) {
            throw new XfException("该配载方案无可分摊订单，无法拆分运费", 400);
        }

        String batchNo = "POD07-" + System.currentTimeMillis();
        // 幂等覆盖：逻辑删除该方案旧有效明细（@TableLogic 生成 UPDATE deleted=1）
        freightMapper.delete(new LambdaQueryWrapper<WorkLoadPlanFreight>()
                .eq(WorkLoadPlanFreight::getPlanId, planId));

        LocalDateTime now = LocalDateTime.now();
        List<WorkLoadPlanFreight> items = new ArrayList<>();
        BigDecimal allocatedSum = BigDecimal.ZERO;
        for (int i = 0; i < calc.aggs.size(); i++) {
            Agg agg = calc.aggs.get(i);
            WorkLoadPlanFreight row = new WorkLoadPlanFreight();
            row.setPlanId(planId);
            row.setTransportOrderId(agg.transportOrderId);
            row.setOrderId(agg.orderId);
            row.setStrategy(calc.strategy);
            row.setShareRatio(calc.ratios[i]);
            row.setShareAmount(calc.amounts[i]);
            row.setBasisValue(calc.basisValues == null ? null : calc.basisValues[i]);
            row.setBasisTotal(calc.basisTotal);
            row.setTotalFreight(calc.totalFreight);
            row.setDegraded(calc.degraded ? 1 : 0);
            row.setDegradeReason(calc.degradeReason);
            row.setBatchNo(batchNo);
            row.setCreateBy(operatorId);
            row.setUpdateBy(operatorId);
            row.setCreateTime(now);
            row.setUpdateTime(now);
            freightMapper.insert(row);
            items.add(row);
            allocatedSum = allocatedSum.add(calc.amounts[i]);
        }

        log.info("POD-07 运费分摊 planId={} requested={} strategy={} degraded={} orders={} total={} allocated={} batch={}",
                planId, calc.requested, calc.strategy, calc.degraded, calc.aggs.size(),
                calc.totalFreight, allocatedSum, batchNo);

        Map<String, Object> vo = head(calc);
        vo.put("preview", false);
        vo.put("batchNo", batchNo);
        vo.put("allocatedSum", allocatedSum);
        vo.put("items", items);
        return vo;
    }

    @Override
    public List<WorkLoadPlanFreight> listByPlan(Long planId) {
        if (planId == null) {
            throw new XfException("配载方案ID不能为空", 400);
        }
        return freightMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanFreight>()
                .eq(WorkLoadPlanFreight::getPlanId, planId)
                .orderByAsc(WorkLoadPlanFreight::getId));
    }

    @Override
    public List<WorkLoadPlanFreight> listByOrder(Long orderId) {
        if (orderId == null) {
            throw new XfException("订单ID不能为空", 400);
        }
        // 按方案倒序、方案内按 id 升序：同一订单跨多车时，最近一次分摊排在前面
        return freightMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanFreight>()
                .eq(WorkLoadPlanFreight::getOrderId, orderId)
                .orderByDesc(WorkLoadPlanFreight::getPlanId)
                .orderByAsc(WorkLoadPlanFreight::getId));
    }

    // ============================ 内部方法 ============================

    /** 视图对象公共部分：入参回显 + 实际策略 + 降级标注 + 合计快照 */
    private Map<String, Object> head(Calc calc) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("planId", calc.planId);
        vo.put("requestedStrategy", calc.requested);
        vo.put("strategy", calc.strategy);
        vo.put("degraded", calc.degraded);
        vo.put("degradeReason", calc.degradeReason);
        vo.put("totalFreight", calc.totalFreight);
        vo.put("basisTotal", calc.basisTotal);
        vo.put("orderCount", calc.aggs.size());
        vo.put("skipped", calc.skipped);
        return vo;
    }

    /** 解析权重 → 算比例 → 拆金额；preview 与 allocate 共用，不触碰数据库写操作 */
    private Calc calculate(Long planId, BigDecimal totalFreight, String strategy) {
        if (planId == null) {
            throw new XfException("配载方案ID不能为空", 400);
        }
        if (totalFreight == null) {
            throw new XfException("整车运费总额不能为空", 400);
        }
        if (totalFreight.signum() < 0) {
            throw new XfException("整车运费总额不能为负数", 400);
        }
        WorkLoadPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new XfException("配载方案不存在：" + planId, 404);
        }
        if (plan.getStatus() != null && plan.getStatus() == WorkLoadPlan.STATUS_CANCELLED) {
            throw new XfException("配载方案已取消，不能分摊运费", 400);
        }

        String requested = normalize(strategy);
        List<Agg> aggs = loadAggregates(planId);
        List<CostAllocationCalculator.Target> targets = new ArrayList<>();
        int skipped = 0;
        for (Agg agg : aggs) {
            BigDecimal metric = metricOf(agg, requested);
            if (metric == null) {
                skipped++;
            }
            targets.add(new CostAllocationCalculator.Target(agg.orderId, agg.transportOrderId, metric));
        }

        CostAllocationCalculator.WeightResult weight =
                CostAllocationCalculator.resolveWeights(requested, targets, null);
        CostAllocationCalculator.AmountResult amount =
                CostAllocationCalculator.allocateAmount(totalFreight, weight.ratios());

        Calc calc = new Calc();
        calc.planId = planId;
        calc.requested = requested;
        calc.strategy = weight.strategy();
        calc.degraded = weight.degraded();
        calc.degradeReason = degradeReason(weight.degradeReason(), weight.degraded(), requested);
        calc.totalFreight = totalFreight;
        calc.basisTotal = weight.basisTotal();
        calc.ratios = amount.ratios();
        calc.amounts = amount.amounts();
        calc.basisValues = weight.basisValues();
        calc.aggs = aggs;
        calc.skipped = skipped;
        return calc;
    }

    /**
     * 装车清单 → 订单聚合。
     *
     * <p>同一订单可能因拆合单出现多行（不同运单），件数/重量/体积按行累加；
     * 无客户订单号的行（纯运力/内部运单）不参与客户运费分摊，计入 skipped。</p>
     */
    private List<Agg> loadAggregates(Long planId) {
        List<WorkLoadPlanOrder> rows = planOrderMapper.selectList(
                new LambdaQueryWrapper<WorkLoadPlanOrder>()
                        .eq(WorkLoadPlanOrder::getPlanId, planId)
                        .orderByAsc(WorkLoadPlanOrder::getLoadSeq)
                        .orderByAsc(WorkLoadPlanOrder::getId));
        Map<Long, Agg> byOrder = new LinkedHashMap<>();
        for (WorkLoadPlanOrder row : rows) {
            if (row.getOrderId() == null) {
                continue;
            }
            Agg agg = byOrder.computeIfAbsent(row.getOrderId(), id -> new Agg(id));
            if (agg.transportOrderId == null && row.getTransportOrderId() != null) {
                agg.transportOrderId = row.getTransportOrderId();
            }
            agg.quantity += effectiveQty(row.getLoadedQuantity(), row.getPlannedQuantity());
            agg.weight = agg.weight.add(nullSafe(row.getLoadedWeight()).signum() > 0
                    ? nullSafe(row.getLoadedWeight()) : nullSafe(row.getPlannedWeight()));
            agg.volume = agg.volume.add(nullSafe(row.getLoadedVolume()).signum() > 0
                    ? nullSafe(row.getLoadedVolume()) : nullSafe(row.getPlannedVolume()));
            agg.hasQty = agg.hasQty || effectiveQty(row.getLoadedQuantity(), row.getPlannedQuantity()) > 0;
            agg.hasWeight = agg.hasWeight || (nullSafe(row.getLoadedWeight()).signum() > 0
                    || nullSafe(row.getPlannedWeight()).signum() > 0);
            agg.hasVolume = agg.hasVolume || (nullSafe(row.getLoadedVolume()).signum() > 0
                    || nullSafe(row.getPlannedVolume()).signum() > 0);
        }
        return new ArrayList<>(byOrder.values());
    }

    /** 按策略取本单权重原始值；该策略下无有效数据返回 null（交由计算器统一降级） */
    private BigDecimal metricOf(Agg agg, String strategy) {
        return switch (strategy) {
            case WorkLoadPlanFreight.STRATEGY_QUANTITY -> agg.hasQty ? BigDecimal.valueOf(agg.quantity) : null;
            case WorkLoadPlanFreight.STRATEGY_WEIGHT -> agg.hasWeight && agg.weight.signum() > 0 ? agg.weight : null;
            case WorkLoadPlanFreight.STRATEGY_VOLUME -> agg.hasVolume && agg.volume.signum() > 0 ? agg.volume : null;
            default -> null;
        };
    }

    /** 已装优先、计划回落：0/空都视为"未装车"，避免「已装 0 件」把计划量顶掉 */
    private int effectiveQty(Integer loaded, Integer planned) {
        if (loaded != null && loaded > 0) {
            return loaded;
        }
        return planned == null ? 0 : Math.max(planned, 0);
    }

    private BigDecimal nullSafe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String normalize(String strategy) {
        if (strategy == null || strategy.isBlank()) {
            return DEFAULT_STRATEGY;
        }
        String s = strategy.trim().toUpperCase();
        if (!STRATEGIES.contains(s)) {
            throw new XfException("非法分摊策略：" + strategy + "（可选 QUANTITY/WEIGHT/VOLUME/EQUAL）", 400);
        }
        return s;
    }

    /** 计算器给的是通用文案，这里补上"下一步可改什么策略"，避免运营看到降级不知道怎么处理 */
    private String degradeReason(String origin, boolean degraded, String requested) {
        if (!degraded || origin == null) {
            return origin;
        }
        String tip = WorkCostAllocation.STRATEGY_EQUAL.equals(requested)
                ? "（该方案未维护车型载重/体积基线时属正常）"
                : "，可改按件数/重量/体积中已有数据的口径再试";
        return origin + tip;
    }

    /** 装车清单按订单聚合后的权重载体 */
    private static final class Agg {
        private final Long orderId;
        private Long transportOrderId;
        private int quantity;
        private BigDecimal weight = BigDecimal.ZERO;
        private BigDecimal volume = BigDecimal.ZERO;
        private boolean hasQty;
        private boolean hasWeight;
        private boolean hasVolume;

        private Agg(Long orderId) {
            this.orderId = orderId;
        }
    }

    /** 试算/落库共用的中间结果 */
    private static final class Calc {
        private Long planId;
        private String requested;
        private String strategy;
        private boolean degraded;
        private String degradeReason;
        private BigDecimal totalFreight;
        private BigDecimal basisTotal;
        private BigDecimal[] ratios;
        private BigDecimal[] amounts;
        private BigDecimal[] basisValues;
        private List<Agg> aggs;
        private int skipped;
    }
}
