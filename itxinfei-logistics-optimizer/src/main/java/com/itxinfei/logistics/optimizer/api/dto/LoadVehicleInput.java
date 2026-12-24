package com.itxinfei.logistics.optimizer.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;
import java.util.Set;

/**
 * 候选车辆最小输入。调用方应先完成业务筛选；求解器仍会对 available/GPS/证照布尔位做硬约束。
 *
 * <p>时间窗字段全部可选（null 表示该维度不约束）；三字段全 null 时 OR-Tools 模型自动跳过时间窗硬/软约束。</p>
 *
 * <p>P2-⑤ 货物混装约束相关字段（全部可选）：
 * <ul>
 *   <li>{@code allowedGoodsTypeIds}：车型允许装的 goodsTypeId 列表（来自 base_truck_type_goods 关联表）</li>
 *   <li>{@code allowedCategories}：本车允许装的货物类别集合（GENERAL/REFRIGERATED/HAZARDOUS/FRESH/FRAGILE）；
 *       null 或空 Set 视为"未配置分类约束"，求解器跳过类别检查（向后兼容）</li>
 * </ul>
 * 调用方（如 dispatch LoadCandidateAssembler）应在调用 optimizer 前通过 GoodsTypeFeign 反查 categoryCode 并填充。
 */
public record LoadVehicleInput(
        @NotBlank String vehicleId,
        String tripsId,
        String driverId,
        String vehicleTypeId,
        Boolean available,
        Boolean gpsOnline,
        Boolean licenseValid,
        @NotNull @Positive Double allowableLoadKg,
        @NotNull @Positive Double allowableVolumeM3,
        @PositiveOrZero Double fixedCost,
        Integer sortNo,
        /** 发车时间（epoch minutes）；null 表示未知，时间窗约束自动跳过。 */
        @PositiveOrZero Long departureTimeMinutes,
        /** 预计耗时（分钟，同一路线单程时间）；null 表示未知。 */
        @PositiveOrZero Integer estimatedTravelMinutes,
        /** 最晚允许到达（epoch minutes）；null 表示不封顶（软约束迟到罚分不启用）。 */
        @PositiveOrZero Long maxArrivalMinutes,
        /**
         * P2-⑤ 车型允许的货物类型 ID 列表（base_truck_type_goods 关联表）。
         */
        List<String> allowedGoodsTypeIds,
        /**
         * P2-⑤ 本车允许的货物类别集合。null/空 Set → 未配置约束，求解器跳过。
         */
        Set<String> allowedCategories
) {
}
