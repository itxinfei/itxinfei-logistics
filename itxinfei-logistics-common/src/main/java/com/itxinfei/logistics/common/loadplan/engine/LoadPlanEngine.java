package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanBin;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssue;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 确定性配载规则引擎（《77》§5.3）
 *
 * <p>Best Fit Decreasing：货量项按 优先级↓ → 时效↑ → 重量↓ → 体积↓ → 订单ID↑ 排序后，
 * 逐个放入"剩余有效容量最小且装得下"的既有车；放不下则启用满足硬约束的最小容量新车。
 * 同一候选批次内车辆不重复占用；单票超过所有候选车容量记 {@link LoadPlanIssueType#OVERSIZE_SINGLE_ORDER}。</p>
 *
 * <p>纯 POJO 输入输出，不依赖 Spring 与业务域 DTO，相同输入必然得到相同输出。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public class LoadPlanEngine {

    /**
     * 求解配载方案
     *
     * @param items    待配载货量项
     * @param vehicles 候选车辆（调度侧装配，含资格字段）
     * @param config   硬约束配置
     * @param now      当前时间（发车准备时间判定基准）
     * @return 方案与异常清单
     */
    public LoadPlanResult solve(List<LoadCargoItem> items, List<LoadVehicleCandidate> vehicles,
                                LoadPlanRuleConfig config, LocalDateTime now) {
        List<LoadPlanIssue> issues = new ArrayList<>();
        List<LoadPlanBin> bins = new ArrayList<>();

        // 1) 货量完整性校验：件数/重量/体积必须为非空非负，否则该单不参与自动配载
        List<LoadCargoItem> validItems = new ArrayList<>();
        for (LoadCargoItem item : items) {
            if (!isMeasureComplete(item)) {
                issues.add(LoadPlanIssue.of(LoadPlanIssueType.MISSING_CARGO_MEASURE,
                        "订单[" + item.getOrderId() + "]件数/重量/体积缺失或不合法，需补录货量",
                        item.getOrderId(), null));
            } else {
                validItems.add(item);
            }
        }

        // 2) 车辆资格过滤：记录被排除原因（同一车辆只记一次），通过者进入候选池
        List<LoadVehicleCandidate> eligibleVehicles = new ArrayList<>();
        Set<Long> reportedTrucks = new HashSet<>();
        for (LoadVehicleCandidate vehicle : vehicles) {
            Optional<LoadPlanIssueType> ineligible = LoadCapacityCalculator.checkVehicleEligibility(vehicle, now, config);
            if (ineligible.isPresent()) {
                if (vehicle.getTruckId() == null || reportedTrucks.add(vehicle.getTruckId())) {
                    issues.add(LoadPlanIssue.of(ineligible.get(),
                            "车辆[" + vehicle.getTruckId() + "]不满足派车条件：" + ineligible.get().getGuidance(),
                            null, vehicle.getTruckId()));
                }
            } else {
                eligibleVehicles.add(vehicle);
            }
        }

        // 3) 排序：优先级高 → 时效早 → 大件优先 → 订单ID稳定
        // 注意：每个键单独指定方向，禁止整链 .reversed()（会反转此前所有键）
        List<LoadCargoItem> sorted = validItems.stream()
                .sorted(Comparator
                        .comparing((LoadCargoItem i) -> i.getPriority() == null ? 0 : i.getPriority(),
                                Comparator.reverseOrder())
                        .thenComparing(i -> i.getEstimatedArrivalTime() == null
                                ? LocalDateTime.MAX : i.getEstimatedArrivalTime())
                        .thenComparing(i -> weightOf(i), Comparator.reverseOrder())
                        .thenComparing(i -> volumeOf(i), Comparator.reverseOrder())
                        .thenComparing(i -> i.getOrderId() == null ? "" : i.getOrderId()))
                .toList();

        // 4) 逐单装箱（BFD）
        Set<Long> usedTruckIds = new HashSet<>();
        int unassigned = 0;
        for (LoadCargoItem item : sorted) {
            LoadPlanBin bestBin = bins.stream()
                    .filter(bin -> bin.canFit(item, config))
                    .min(Comparator.comparing(bin -> remainingScore(bin, config)))
                    .orElse(null);
            if (bestBin != null) {
                bestBin.add(item, config);
                continue;
            }

            // 没有任何既有车能装下：区分三类根因
            //   a) 所有车容量都不够 → OVERSIZE_SINGLE_ORDER
            //   b) 有车容量够但都没有该货物的类别资格 → NO_FEASIBLE_VEHICLE（P2-⑤）
            //   c) 有车但都已被占用 → 进入启用新车分支（下面的 canFitItem 会过滤资格）
            boolean anyCapacityOk = eligibleVehicles.stream()
                    .anyMatch(v ->
                            LoadCapacityCalculator.effectiveWeight(v, config).compareTo(item.getWeight()) >= 0
                            && LoadCapacityCalculator.effectiveVolume(v, config).compareTo(item.getVolume()) >= 0);
            boolean anyCategoryOk = eligibleVehicles.stream()
                    .anyMatch(v -> LoadCapacityCalculator.isCategoryAllowed(v, item));
            if (!anyCapacityOk) {
                if (eligibleVehicles.isEmpty()) {
                    issues.add(LoadPlanIssue.of(LoadPlanIssueType.NO_FEASIBLE_VEHICLE,
                            "订单[" + item.getOrderId() + "]无可用车辆（全部离线/停用/被占用/发车过近），需人工配载",
                            item.getOrderId(), null));
                } else {
                    issues.add(LoadPlanIssue.of(LoadPlanIssueType.OVERSIZE_SINGLE_ORDER,
                            "订单[" + item.getOrderId() + "]重量" + item.getWeight() + "kg/体积" + item.getVolume()
                                    + "m³ 超过所有候选车有效容量，需人工安排整车/异形车",
                            item.getOrderId(), null));
                }
                unassigned++;
                continue;
            }
            if (!anyCategoryOk) {
                issues.add(LoadPlanIssue.of(LoadPlanIssueType.NO_FEASIBLE_VEHICLE,
                        "订单[" + item.getOrderId() + "]货物类别[" + item.getCategoryCode()
                                + "]无符合资格的候选车辆（所有候选车的 allowedCategories 均不包含该类别），需人工配载",
                        item.getOrderId(), null));
                unassigned++;
                continue;
            }

            // 启用满足条件的最小容量新车（避免大马拉小车）
            LoadVehicleCandidate chosen = eligibleVehicles.stream()
                    .filter(v -> !usedTruckIds.contains(v.getTruckId()))
                    .filter(v -> LoadCapacityCalculator.canFitItem(v, item, config))
                    .min(Comparator
                            .comparing((LoadVehicleCandidate v) ->
                                    LoadCapacityCalculator.effectiveWeight(v, config))
                            .thenComparing(v -> LoadCapacityCalculator.effectiveVolume(v, config))
                            .thenComparing(v -> v.getTruckId() == null ? Long.MAX_VALUE : v.getTruckId()))
                    .orElse(null);
            if (chosen == null) {
                issues.add(LoadPlanIssue.of(LoadPlanIssueType.NO_FEASIBLE_VEHICLE,
                        "订单[" + item.getOrderId() + "]有容量匹配车辆但均已被本批次占用，需人工配载",
                        item.getOrderId(), null));
                unassigned++;
                continue;
            }

            usedTruckIds.add(chosen.getTruckId());
            LoadPlanBin bin = LoadPlanBin.builder().vehicle(chosen).build();
            bin.add(item, config);
            bins.add(bin);
        }

        // 4.5) 空车合并后处理：把装载率低于 30% 的车里的货物挪回其他车，释放空车
        BinMerger.merge(bins, config);

        // 5) 汇总：存在未分配或阻断性异常即不可行
        boolean feasible = unassigned == 0 && validItems.size() == items.size();
        return LoadPlanResult.builder()
                .bins(bins)
                .issues(issues)
                .unassignedCount(unassigned)
                .feasible(feasible)
                .build();
    }

    private static BigDecimal weightOf(LoadCargoItem item) {
        return item.getWeight() == null ? BigDecimal.ZERO : item.getWeight();
    }

    private static BigDecimal volumeOf(LoadCargoItem item) {
        return item.getVolume() == null ? BigDecimal.ZERO : item.getVolume();
    }

    private static boolean isMeasureComplete(LoadCargoItem item) {
        return item.getQuantity() != null && item.getQuantity() > 0
                && item.getWeight() != null && item.getWeight().signum() > 0
                && item.getVolume() != null && item.getVolume().signum() > 0;
    }

    /**
     * BFD 选箱评分：剩余重量 + 剩余体积×1000（把 m³ 折算到 kg 量级，保证两项可比）
     */
    private static BigDecimal remainingScore(LoadPlanBin bin, LoadPlanRuleConfig config) {
        BigDecimal remainWeight = LoadCapacityCalculator.effectiveWeight(bin.getVehicle(), config)
                .subtract(bin.getPlannedWeight() == null ? BigDecimal.ZERO : bin.getPlannedWeight());
        BigDecimal remainVolume = LoadCapacityCalculator.effectiveVolume(bin.getVehicle(), config)
                .subtract(bin.getPlannedVolume() == null ? BigDecimal.ZERO : bin.getPlannedVolume());
        return remainWeight.add(remainVolume.multiply(BigDecimal.valueOf(1000)));
    }
}
