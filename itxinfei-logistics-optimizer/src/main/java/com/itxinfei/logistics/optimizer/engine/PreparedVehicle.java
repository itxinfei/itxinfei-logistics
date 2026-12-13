package com.itxinfei.logistics.optimizer.engine;

import com.itxinfei.logistics.optimizer.api.dto.LoadVehicleInput;

import java.util.List;
import java.util.Set;

/**
 * 归一化后的候选车辆。effective* 是应用安全系数/填充系数后的硬约束容量。
 *
 * <p>P2-⑤ 货物混装约束：allowedCategories 为 null 或空 Set 表示"未配置分类约束"，
 * 求解器（Rule 引擎的 common.LoadPlanEngine 或 OrTools MIP）跳过类别检查。</p>
 */
public record PreparedVehicle(
        LoadVehicleInput source,
        boolean eligible,
        String ineligibleReason,
        double effectiveWeightKg,
        double effectiveVolumeM3
) {
    public String vehicleId() {
        return source.vehicleId();
    }

    public double allowableWeightKg() {
        return source.allowableLoadKg();
    }

    public double allowableVolumeM3() {
        return source.allowableVolumeM3();
    }

    public double fixedCost() {
        return source.fixedCost() == null ? 0d : source.fixedCost();
    }

    /** 发车时间（epoch minutes）。null 表示未知，时间窗约束自动跳过。 */
    public Long departureTimeMinutes() { return source.departureTimeMinutes(); }

    /** 预计单程耗时（分钟）。null 表示未知。 */
    public Integer estimatedTravelMinutes() { return source.estimatedTravelMinutes(); }

    /** 最晚到达（epoch minutes）。null 表示不封顶。 */
    public Long maxArrivalMinutes() { return source.maxArrivalMinutes(); }

    /**
     * P2-⑤ 本车允许的货物类别集合。null 或空 Set → 未配置约束，求解器跳过。
     * 直接透传 Input.allowedCategories，调用方（如 dispatch LoadCandidateAssembler）应已通过
     * GoodsTypeFeign 把 truck_type_goods 关联表反查为 categoryCode 集合。
     */
    public Set<String> allowedCategories() {
        return source.allowedCategories();
    }

    /** P2-⑤ 车型允许的货物类型 ID 列表（base_truck_type_goods 原始数据）。 */
    public List<String> allowedGoodsTypeIds() {
        return source.allowedGoodsTypeIds();
    }
}
