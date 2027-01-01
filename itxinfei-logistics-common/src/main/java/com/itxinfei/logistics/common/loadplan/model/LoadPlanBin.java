package com.itxinfei.logistics.common.loadplan.model;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.engine.LoadCapacityCalculator;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 配载箱（一辆车/一个方案的分配结果，《77》§5.3）
 *
 * <p>装载率与装载状态由 {@link LoadCapacityCalculator} 重算，禁止外部手工 set 覆盖。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadPlanBin {

    /**
     * 车辆候选快照
     */
    private LoadVehicleCandidate vehicle;

    /**
     * 已分配货量项（按装车顺序追加）
     */
    @Builder.Default
    private List<LoadCargoItem> orders = new ArrayList<>();

    /**
     * 计划件数
     */
    private Integer plannedQuantity;

    /**
     * 计划总重量 kg
     */
    private BigDecimal plannedWeight;

    /**
     * 计划总体积 m³
     */
    private BigDecimal plannedVolume;

    /**
     * 载重利用率(%)
     */
    private BigDecimal weightUtilization;

    /**
     * 容积利用率(%)
     */
    private BigDecimal volumeUtilization;

    /**
     * 装载状态 1空载 2半载 3满载
     */
    private Integer loadingStatus;

    /**
     * 剩余有效载重是否还能装下该货量项
     *
     * <p>三重硬约束全部内聚在这里，调用方只需调 canFit：
     * <ol>
     *   <li>容量约束（剩余载重/容积是否够）</li>
     *   <li>P2-⑤ 车辆类别资格（车辆 allowedCategories 是否包含货物 categoryCode）</li>
     *   <li>P2-⑤ 同车混装兼容（新货类别与车内已装特殊类别是否互斥）</li>
     * </ol>
     * </p>
     */
    public boolean canFit(LoadCargoItem item, LoadPlanRuleConfig config) {
        BigDecimal remainWeight = LoadCapacityCalculator.effectiveWeight(vehicle, config)
                .subtract(plannedWeight == null ? BigDecimal.ZERO : plannedWeight);
        BigDecimal remainVolume = LoadCapacityCalculator.effectiveVolume(vehicle, config)
                .subtract(plannedVolume == null ? BigDecimal.ZERO : plannedVolume);
        if (remainWeight.compareTo(item.getWeight()) < 0
                || remainVolume.compareTo(item.getVolume()) < 0) {
            return false;
        }
        // P2-⑤ 车辆类别资格（allowedCategories 配置约束）
        if (!LoadCapacityCalculator.isCategoryAllowed(vehicle, item)) {
            return false;
        }
        // P2-⑤ 同车混装兼容（车内已装特殊类别与新货类别不互斥）
        if (!isCompatibleWithExistingCargoes(item)) {
            return false;
        }
        return true;
    }

    /**
     * 新货与车内已装货的类别兼容性：特殊类别之间不能互混；GENERAL/null 通配。
     */
    private boolean isCompatibleWithExistingCargoes(LoadCargoItem newItem) {
        String newCat = newItem.getCategoryCode();
        // 新货无类别标记或 GENERAL → 通配
        if (newCat == null || GoodsCategoryCode.GENERAL.equals(newCat)) {
            return true;
        }
        // 收集已装货的特殊类别集合
        Set<String> existingSpecialCats = new HashSet<>();
        for (LoadCargoItem existing : orders) {
            String ec = existing.getCategoryCode();
            if (ec != null && !GoodsCategoryCode.GENERAL.equals(ec)) {
                existingSpecialCats.add(ec);
            }
        }
        // 车内没装任何特殊类别 → 放行
        if (existingSpecialCats.isEmpty()) {
            return true;
        }
        // 新货类别已在车内存在 → 同类别可以
        if (existingSpecialCats.contains(newCat)) {
            return true;
        }
        // 车内有其他特殊类别 → 互斥，拒绝
        return false;
    }

    /**
     * 放入一单并重算装载指标
     */
    public void add(LoadCargoItem item, LoadPlanRuleConfig config) {
        orders.add(item);
        recalculate(config);
    }

    /**
     * 重算件数/重量/体积/利用率/装载状态
     */
    public void recalculate(LoadPlanRuleConfig config) {
        int qty = 0;
        BigDecimal weight = BigDecimal.ZERO;
        BigDecimal volume = BigDecimal.ZERO;
        for (LoadCargoItem item : orders) {
            qty += item.getQuantity() == null ? 0 : item.getQuantity();
            weight = weight.add(item.getWeight() == null ? BigDecimal.ZERO : item.getWeight());
            volume = volume.add(item.getVolume() == null ? BigDecimal.ZERO : item.getVolume());
        }
        this.plannedQuantity = qty;
        this.plannedWeight = weight;
        this.plannedVolume = volume;

        // 利用率按原始准载值计算（非安全系数折算值），口径见《77》§5.5
        this.weightUtilization = LoadCapacityCalculator.utilizationPercent(weight, vehicle.getAllowableLoad());
        this.volumeUtilization = LoadCapacityCalculator.utilizationPercent(volume, vehicle.getAllowableVolume());
        BigDecimal maxUtilization = this.weightUtilization.max(this.volumeUtilization);
        this.loadingStatus = LoadCapacityCalculator.resolveLoadingStatus(
                maxUtilization, config.getFullThresholdPercent());
    }
}
