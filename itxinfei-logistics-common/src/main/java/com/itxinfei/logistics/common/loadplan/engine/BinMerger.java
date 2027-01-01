package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanBin;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
/**
 * BFD 空车合并后处理。
 *
 * <p>贪心 BFD 可能开出"只装了少量货物的空车"（高优先级大件先占位，剩余小件散在各车）。
 * BinMerger 在 BFD 完成后，尝试把装载率低于阈值的"空车"里的所有货物逐步挪到其他非空车里；
 * 能全部挪走则释放这辆车，否则原地不动。</p>
 *
 * <h3>合并策略</h3>
 * <ol>
 *     <li>对 bins 按 max(weightUtilization, volumeUtilization) 升序排列，装载率最低的先处理</li>
 *     <li>阈值默认 30%，只对低于阈值的车尝试合并</li>
 *     <li>每辆空车的货物按"小件优先"（体积小的先挪）顺序尝试挪入其他 bin</li>
 *     <li>所有货物都挪入成功 → 从 bins 中释放；有一件挪不进去 → 整辆放弃，恢复原状</li>
 * </ol>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
@Slf4j
public final class BinMerger {

    /** 空车装载率阈值（低于此值才尝试合并）。 */
    private static final BigDecimal LOW_LOAD_THRESHOLD = new BigDecimal("30.00");

    /** 最大合并迭代轮次，防止长列表反复重试。 */
    private static final int MAX_PASSES = 3;

    private BinMerger() {
    }

    /**
     * 执行空车合并，原地修改 bins 列表。
     *
     * @param bins   BFD 求解出的配载方案
     * @param config 硬约束配置
     */
    public static void merge(List<LoadPlanBin> bins, LoadPlanRuleConfig config) {
        if (bins == null || bins.size() <= 1) {
            return;
        }

        int originalCount = bins.size();
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            boolean mergedThisPass = false;
            // 装载率最低的先尝试
            List<LoadPlanBin> candidates = new ArrayList<>(bins);
            candidates.sort(Comparator.comparingDouble(bin -> maxUtilization(bin).doubleValue()));

            for (LoadPlanBin candidate : candidates) {
                if (!bins.contains(candidate)) {
                    continue;
                }
                BigDecimal util = maxUtilization(candidate);
                if (util.compareTo(LOW_LOAD_THRESHOLD) >= 0) {
                    continue; // 不低，跳过
                }
                if (candidate.getOrders() == null || candidate.getOrders().isEmpty()) {
                    bins.remove(candidate);
                    mergedThisPass = true;
                    continue;
                }

                // 逐个货物尝试挪到其他 bin；所有都成功则释放当前车
                List<LoadCargoItem> sortedItems = new ArrayList<>(candidate.getOrders());
                sortedItems.sort(Comparator
                        .comparing((LoadCargoItem i) -> i.getVolume() == null ? BigDecimal.ZERO : i.getVolume())
                        .thenComparing(i -> i.getWeight() == null ? BigDecimal.ZERO : i.getWeight()));

                boolean allMoved = true;
                List<LoadCargoItem> movedItems = new ArrayList<>();
                for (LoadCargoItem item : sortedItems) {
                    LoadPlanBin target = bins.stream()
                            .filter(b -> b != candidate)
                            // canFit 内聚三重约束（容量 + 车辆类别资格 + 同车混装兼容），调用方不再各补
                            .filter(b -> b.canFit(item, config))
                            .min(Comparator.comparing(b -> {
                                BigDecimal remainW = LoadCapacityCalculator.effectiveWeight(b.getVehicle(), config)
                                        .subtract(b.getPlannedWeight() == null ? BigDecimal.ZERO : b.getPlannedWeight());
                                BigDecimal remainV = LoadCapacityCalculator.effectiveVolume(b.getVehicle(), config)
                                        .subtract(b.getPlannedVolume() == null ? BigDecimal.ZERO : b.getPlannedVolume());
                                return remainW.add(remainV.multiply(BigDecimal.valueOf(1000)));
                            }))
                            .orElse(null);
                    if (target == null) {
                        allMoved = false;
                        break;
                    }
                    target.add(item, config);
                    movedItems.add(item);
                }

                if (allMoved) {
                    bins.remove(candidate);
                    mergedThisPass = true;
                    log.debug("[BinMerger] 合并成功: 原车辆[{}] 装载率={}%, 释放; 本轮释放 {} 辆",
                            candidate.getVehicle().getTruckId(), util.stripTrailingZeros().toPlainString(),
                            movedItems.size());
                } else {
                    // 回滚：只把已挪入目标车的货物撤回。
                    // candidate 的 orders 自始至终未被移除（挪动阶段只往目标车 add），
                    // 这里若再 add 回去会造成候选车货物重复、plannedWeight 虚高。
                    for (LoadCargoItem item : movedItems) {
                        // 从目标车辆移除（最后一个加的通常是这个 item，从后往前找）
                        for (LoadPlanBin targetBin : bins) {
                            if (targetBin == candidate) {
                                continue;
                            }
                            int idx = targetBin.getOrders().lastIndexOf(item);
                            if (idx >= 0) {
                                targetBin.getOrders().remove(idx);
                                targetBin.recalculate(config);
                                break;
                            }
                        }
                    }
                    candidate.recalculate(config);
                }
            }
            if (!mergedThisPass) {
                break;
            }
        }

        int released = originalCount - bins.size();
        if (released > 0) {
            log.info("[BinMerger] BFD 空车合并完成: 原 {} 辆 → 合并后 {} 辆, 释放 {} 辆",
                    originalCount, bins.size(), released);
        }
    }

    private static BigDecimal maxUtilization(LoadPlanBin bin) {
        BigDecimal w = bin.getWeightUtilization() == null ? BigDecimal.ZERO : bin.getWeightUtilization();
        BigDecimal v = bin.getVolumeUtilization() == null ? BigDecimal.ZERO : bin.getVolumeUtilization();
        return w.max(v);
    }
}
