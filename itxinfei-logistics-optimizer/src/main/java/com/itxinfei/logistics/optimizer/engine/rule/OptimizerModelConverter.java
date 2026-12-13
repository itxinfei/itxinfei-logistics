package com.itxinfei.logistics.optimizer.engine.rule;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanBin;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssue;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.optimizer.api.dto.ConstraintViolationDto;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.engine.BinAssignment;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadOrder;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadProblem;
import com.itxinfei.logistics.optimizer.engine.PreparedVehicle;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * optimizer ↔ common 配载模型双向转换器。
 *
 * <p>核心设计：optimizer Rule 引擎不再自己跑 BFD，而是委托 common.LoadPlanEngine.solve()。
 * 因为两边模型字段口径不同，这里做纯函数转换：
 * <ul>
 *   <li>optimizer PreparedLoadOrder / PreparedVehicle → common LoadCargoItem / LoadVehicleCandidate（入）</li>
 *   <li>common LoadPlanBin / LoadPlanIssue → optimizer BinAssignment / ConstraintViolationDto（出）</li>
 * </ul>
 *
 * <p>资格检查跳过：optimizer LoadPlanPreparator 在 prepare 阶段已经完成 available/GPS/license 等过滤，
 * 不合格车辆在 PreparedLoadProblem.vehicles() 里已被排除（eligible=false 的 filter 掉了）。
 * 所以 converter 把 LoadVehicleCandidate 的资格字段硬设为"通过状态"（truckStatus=1, onlineStatus=1,
 * driverStatus=1, occupied=false, departureTime=now+lead），common 引擎的 checkVehicleEligibility
 * 会全部通过。</p>
 *
 * <p>P2-⑤ 货物混装约束：categoryCode/allowedCategories 直接透传——
 * PreparedLoadOrder.categoryCode() 取 Input.categoryCode（已按最严格者填），
 * PreparedVehicle.allowedCategories() 取 Input.allowedCategories（已由 dispatch LoadCandidateAssembler
 * 通过 GoodsTypeFeign 把 truck_type_goods 反查为 categoryCode）。</p>
 *
 * @see LoadPlanEngine
 * @since 2026-12-13
 */
public final class OptimizerModelConverter {

    private OptimizerModelConverter() {
    }

    // ==================== optimizer → common（入） ====================

    public static List<LoadCargoItem> toCommonCargoItems(List<PreparedLoadOrder> orders,
                                                         LocalDateTime now) {
        List<LoadCargoItem> items = new ArrayList<>(orders.size());
        for (PreparedLoadOrder o : orders) {
            LocalDateTime estimatedArrival = null;
            if (o.estimatedArrivalMinutes() != null) {
                estimatedArrival = now.plusMinutes(o.estimatedArrivalMinutes());
            }
            items.add(LoadCargoItem.builder()
                    .orderId(o.orderId())
                    .transportOrderId(o.transportOrderId())
                    .priority(o.priority())
                    .quantity(o.pieceCount())
                    .weight(BigDecimal.valueOf(o.weightKg()))
                    .volume(BigDecimal.valueOf(o.volumeM3()))
                    .estimatedArrivalTime(estimatedArrival)
                    // P2-⑤ 货物类别透传（PreparedLoadOrder.categoryCode() 已含 fallback GENERAL）
                    .categoryCode(o.categoryCode())
                    // P2-⑤ 货物类型 ID 集合（供下游 enrich 或调试使用）
                    .goodsTypeIds(o.goodsTypeIds())
                    .build());
        }
        return items;
    }

    /**
     * optimizer 侧已提前过滤过不合格车辆（eligible=true 才进候选池），
     * 这里把资格字段硬设为"通过状态"，common 引擎的资格检查会全部通过。
     *
     * <p>P2-⑤ allowedCategories/allowedGoodsTypeIds 直接透传，
     * null 或空 Set 由 common 引擎 isCategoryAllowed 自行降级为"未配置约束"。</p>
     */
    public static List<LoadVehicleCandidate> toCommonVehicles(List<PreparedVehicle> vehicles,
                                                              LocalDateTime now,
                                                              LoadPlanRuleConfig config) {
        List<LoadVehicleCandidate> result = new ArrayList<>(vehicles.size());
        for (PreparedVehicle v : vehicles) {
            // eligible=false 的车辆（optimizer prepare 阶段判定为 unavailable/gps-offline/license-invalid）跳过
            if (!v.eligible()) {
                continue;
            }
            Long truckId;
            try {
                truckId = Long.valueOf(v.vehicleId());
            } catch (NumberFormatException e) {
                // optimizer vehicleId 可能是非数字（如 uuid），用 hashCode 生成稳定的 fallback Long truckId
                truckId = (long) Math.abs(v.vehicleId().hashCode());
            }
            Long truckTypeId = null;
            if (v.source() != null && v.source().vehicleTypeId() != null) {
                try {
                    truckTypeId = Long.valueOf(v.source().vehicleTypeId());
                } catch (NumberFormatException ignored) { /* 非数字类型 ID 忽略 */ }
            }
            // driverId：Optimizer LoadVehicleInput 的 driverId 也是 String，可能非数字
            Long driverId = null;
            if (v.source() != null && v.source().driverId() != null) {
                try {
                    driverId = Long.valueOf(v.source().driverId());
                } catch (NumberFormatException ignored) {
                    driverId = (long) Math.abs(v.source().driverId().hashCode());
                }
            }
            LocalDateTime departureTime = v.source() != null && v.source().departureTimeMinutes() != null
                    ? LocalDateTime.ofEpochSecond(v.source().departureTimeMinutes() * 60L, 0, java.time.ZoneOffset.UTC)
                    : now.plusMinutes(config.getMinDepartureLeadMinutes());

            // P2-⑧ maxArrivalMinutes 补算：有显式值就用显式，没有但前两字段齐就用 softBuffer 兜底
            Long maxArrivalMinutes = v.source() != null ? v.source().maxArrivalMinutes() : null;
            if (maxArrivalMinutes == null
                    && v.source() != null
                    && v.source().departureTimeMinutes() != null
                    && v.estimatedTravelMinutes() != null) {
                int softBuffer = config.getTimeWindowSoftBufferMinutes() != null
                        ? config.getTimeWindowSoftBufferMinutes() : 60;
                maxArrivalMinutes = v.source().departureTimeMinutes()
                        + v.estimatedTravelMinutes()
                        + (long) softBuffer;
            }

            result.add(LoadVehicleCandidate.builder()
                    .truckId(truckId)
                    .truckTypeId(truckTypeId)
                    .driverId(driverId)
                    .allowableLoad(BigDecimal.valueOf(v.allowableWeightKg()))
                    .allowableVolume(BigDecimal.valueOf(v.allowableVolumeM3()))
                    .departureTime(departureTime)
                    // P2-⑦ 时间窗软约束：estimatedTravelMinutes 透传
                    .estimatedTravelMinutes(v.estimatedTravelMinutes())
                    // P2-⑧ 最晚到达时间：显式值优先，否则自动补算（departure + travel + softBuffer）
                    .maxArrivalMinutes(maxArrivalMinutes)
                    // 硬设为通过状态（optimizer prepare 阶段已过滤）
                    .truckStatus(1)
                    .onlineStatus(1)
                    .driverStatus(1)
                    .occupied(false)
                    // P2-⑤ 车辆类别资格透传
                    .allowedCategories(v.allowedCategories())
                    .allowedGoodsTypeIds(v.allowedGoodsTypeIds() == null ? null : new ArrayList<>(v.allowedGoodsTypeIds()))
                    .build());
        }
        return result;
    }

    public static LoadPlanRuleConfig toCommonConfig(OptimizerProperties properties) {
        return LoadPlanRuleConfig.builder()
                .weightSafetyFactor(new BigDecimal(String.valueOf(
                        properties.weightSafetyFactor() != null ? properties.weightSafetyFactor() : 0.98d)))
                .volumeFillFactor(new BigDecimal(String.valueOf(
                        properties.volumeFillFactor() != null ? properties.volumeFillFactor() : 0.85d)))
                .fullThresholdPercent(properties.fullThresholdPercent() != null
                        ? properties.fullThresholdPercent() : 90)
                .minDepartureLeadMinutes(30)
                .build();
    }

    // ==================== common → optimizer（出） ====================

    /**
     * 把 common.LoadPlanResult 转回 optimizer 侧可用的数据结构。
     * 需要 PreparedVehicle 索引（按 vehicleId 字符串）来重建 BinAssignment。
     */
    public static ConvertedResult fromCommonResult(LoadPlanResult commonResult,
                                                   PreparedLoadProblem problem,
                                                   List<PreparedLoadOrder> allOrders) {
        Map<Long, PreparedVehicle> vehicleIndex = new HashMap<>();
        for (PreparedVehicle pv : problem.vehicles()) {
            Long key;
            try {
                key = Long.valueOf(pv.vehicleId());
            } catch (NumberFormatException e) {
                // 非数字 vehicleId（如 "V1"），与 toCommonVehicles 的 hashCode fallback 保持一致
                key = (long) Math.abs(pv.vehicleId().hashCode());
            }
            vehicleIndex.put(key, pv);
        }

        Map<String, PreparedLoadOrder> orderIndex = new HashMap<>();
        for (PreparedLoadOrder o : allOrders) {
            orderIndex.put(o.orderId(), o);
        }

        List<BinAssignment> bins = new ArrayList<>();
        for (LoadPlanBin bin : commonResult.getBins()) {
            PreparedVehicle pv = vehicleIndex.get(bin.getVehicle().getTruckId());
            if (pv == null) continue;
            BinAssignment ba = new BinAssignment(pv);
            for (LoadCargoItem ci : bin.getOrders()) {
                PreparedLoadOrder order = orderIndex.get(ci.getOrderId());
                if (order != null) {
                    ba.add(order);
                }
            }
            bins.add(ba);
        }

        List<ConstraintViolationDto> violations = new ArrayList<>();
        for (LoadPlanIssue issue : commonResult.getIssues()) {
            violations.add(toConstraintViolation(issue));
        }

        return new ConvertedResult(bins, violations, commonResult.isFeasible(), commonResult.getUnassignedCount());
    }

    private static ConstraintViolationDto toConstraintViolation(LoadPlanIssue issue) {
        LoadPlanIssueType type = issue.getType();
        String code = type == null ? "UNKNOWN" : type.name();
        return ConstraintViolationDto.hard(code,
                issue.getMessage(),
                issue.getOrderId(),
                issue.getTruckId() != null ? String.valueOf(issue.getTruckId()) : null,
                null, null);
    }

    // ==================== 汇总 DTO ====================

    /**
     * common → optimizer 转换结果。
     */
    public record ConvertedResult(List<BinAssignment> bins,
                                  List<ConstraintViolationDto> violations,
                                  boolean feasible,
                                  int unassignedCount) {
    }
}
