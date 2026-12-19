package com.itxinfei.logistics.optimizer.engine.rule;

import com.itxinfei.logistics.optimizer.engine.BinAssignment;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadOrder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 规则引擎空车合并后处理（与 common 模块 {@code BinMerger} 算法一致）。
 *
 * <p>optimizer 模块当前未依赖 itxinfei-logistics-common（两套引擎独立演进），
 * 此处对 BinAssignment 做同构合并：装载率低于 30% 的车辆，货物尽量挪到其他车。</p>
 *
 * @author itxinfei
 * @since 2026-12-13
 */
public final class RuleBinMerger {

    private static final double LOW_LOAD_THRESHOLD = 0.30d;
    private static final int MAX_PASSES = 3;

    private RuleBinMerger() {
    }

    public static void merge(List<BinAssignment> bins) {
        if (bins == null || bins.size() <= 1) {
            return;
        }
        int originalCount = bins.size();
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            boolean mergedThisPass = false;
            List<BinAssignment> candidates = new ArrayList<>(bins);
            candidates.sort(Comparator.comparingDouble(RuleBinMerger::maxUtilization));
            for (BinAssignment candidate : candidates) {
                if (!bins.contains(candidate)) continue;
                double util = maxUtilization(candidate);
                if (util >= LOW_LOAD_THRESHOLD) continue;
                if (candidate.orders().isEmpty()) {
                    bins.remove(candidate);
                    mergedThisPass = true;
                    continue;
                }

                List<PreparedLoadOrder> sortedItems = new ArrayList<>(candidate.orders());
                sortedItems.sort(Comparator
                        .comparingDouble(PreparedLoadOrder::volumeM3)
                        .thenComparingDouble(PreparedLoadOrder::weightKg));

                boolean allMoved = true;
                List<PreparedLoadOrder> movedItems = new ArrayList<>();
                // 记录每个 item 被挪到哪个 target（用于回滚时精确 remove）
                List<BinAssignment> targets = new ArrayList<>();
                for (PreparedLoadOrder item : sortedItems) {
                    BinAssignment target = bins.stream()
                            .filter(b -> b != candidate)
                            .filter(b -> b.canFit(item))
                            .min(Comparator.comparingDouble(b ->
                                    b.remainingWeightKg() + b.remainingVolumeM3() * 1000d))
                            .orElse(null);
                    if (target == null) {
                        allMoved = false;
                        break;
                    }
                    target.add(item);
                    movedItems.add(item);
                    targets.add(target);
                }

                if (allMoved) {
                    bins.remove(candidate);
                    mergedThisPass = true;
                } else {
                    // 回滚：把已挪走的 item 从各自目标 vehicle remove，放回 candidate
                    for (int i = 0; i < movedItems.size(); i++) {
                        BinAssignment tb = targets.get(i);
                        PreparedLoadOrder mi = movedItems.get(i);
                        tb.remove(mi);
                    }
                }
            }
            if (!mergedThisPass) break;
        }
        // optimizer 模块未引入 Slf4j，合并结果静默（common BinMerger 负责结构化日志）
    }

    private static double maxUtilization(BinAssignment bin) {
        double weightCap = bin.vehicle().effectiveWeightKg();
        double volCap = bin.vehicle().effectiveVolumeM3();
        double w = weightCap > 0 ? bin.totalWeightKg() / weightCap : 0d;
        double v = volCap > 0 ? bin.totalVolumeM3() / volCap : 0d;
        return Math.max(w, v);
    }
}
