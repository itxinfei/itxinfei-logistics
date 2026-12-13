package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssue;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderLineSimpleDTO;
import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;
import com.itxinfei.logistics.DTO.TripsTruckDriverDTO;
import com.itxinfei.logistics.entity.CacheLineDetailEntity;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.ITaskTripsSchedulingService;
import com.itxinfei.logistics.service.LoadCandidateAssembler;
import com.itxinfei.logistics.utils.IdConvert;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 配载调度：货量 → 候选车辆 → 规则引擎 → 多车拆分（C8《77》§8.8-2/3）
 *
 * <p>替代原「只取第一组车次 + 按最近发车选一台车」的单车决策：</p>
 * <ul>
 *   <li>枚举线路全部车次/车辆/司机（{@link LoadCandidateAssembler}）；</li>
 *   <li>调用 common {@link LoadPlanEngine} 做容量硬约束与 BFD 装箱；</li>
 *   <li>一个货量组可拆成多台车，输出多个分配项；</li>
 *   <li>同一 job 内已分配车辆进入 {@code reservedTruckIds}，防止重复占用；</li>
 *   <li>未分配订单按原因码登记异常单转人工。</li>
 * </ul>
 *
 * @author catpaw
 */
@Service
@Slf4j
public class TaskTripsSchedulingServiceImpl implements ITaskTripsSchedulingService {

    @Autowired
    private LoadCandidateAssembler loadCandidateAssembler;

    @Autowired
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Autowired
    private DynamicConfigService dynamicConfigService;

    @Override
    public List<OrderLineTripsTruckDriverDTO> execute(List<OrderLineSimpleDTO> orderLineSimpleDTOS,
                                                       Long businessId, Long jobId, Long logId, Long agencyId) {
        log.info("[C8] 配载调度开始，线路数={}", orderLineSimpleDTOS == null ? 0 : orderLineSimpleDTOS.size());
        List<OrderLineTripsTruckDriverDTO> assignments = new ArrayList<>();
        if (CollectionUtils.isEmpty(orderLineSimpleDTOS)) {
            return assignments;
        }

        // 同一 job 内批次预留车辆，防止不同货量组/线路重复占用同一台车
        Set<Long> reservedTruckIds = new HashSet<>();
        LocalDateTime now = LocalDateTime.now();
        LoadPlanRuleConfig ruleConfig = resolveRuleConfig();

        for (OrderLineSimpleDTO line : orderLineSimpleDTOS) {
            CacheLineDetailEntity cache = line.getCacheLineDetailEntity();
            List<OrderClassifyGroupDTO> groups = line.getOrderClassifyGroupDTOS();
            if (cache == null || cache.getTransportLineId() == null) {
                // 线路缓存缺失时无法定位车次，但订单不能静默丢弃，按分组登记异常单转人工
                registerGroupsManual(groups, agencyId,
                        LoadPlanIssueType.NO_TRIP_BINDING, "线路缓存缺失，无法定位可用车次");
                continue;
            }
            List<LoadCargoItem> items = collectCargoItems(groups, cache);
            if (items.isEmpty()) {
                registerGroupsManual(groups, agencyId,
                        LoadPlanIssueType.MISSING_CARGO_MEASURE, "货量未装配，需补录后重新调度");
                continue;
            }

            // 复制成可变列表：装配器契约未保证返回可变集合，直接 removeIf 遇不可变实现会抛
            // UnsupportedOperationException（2026-12-13 单测用 List.of 复现）
            List<LoadVehicleCandidate> candidates =
                    new ArrayList<>(loadCandidateAssembler.assemble(cache.getTransportLineId(), now));
            if (candidates.isEmpty()) {
                registerManual(items, agencyId, LoadPlanIssueType.NO_TRIP_BINDING, "线路无可用车次/车辆/司机绑定");
                continue;
            }
            candidates.removeIf(c -> c.getTruckId() != null && reservedTruckIds.contains(c.getTruckId()));

            LoadPlanResult result = new LoadPlanEngine().solve(items, candidates, ruleConfig, now);
            log.info("[C8] 线路[{}]配载求解：可行={} 车次数={} 未分配={} 异常={}",
                    cache.getTransportLineId(), result.isFeasible(), result.getBins().size(),
                    result.getUnassignedCount(), result.getIssues().size());

            Set<String> assignedOrderIds = new HashSet<>();
            for (int i = 0; i < result.getBins().size(); i++) {
                var bin = result.getBins().get(i);
                LoadVehicleCandidate vehicle = bin.getVehicle();
                if (vehicle == null || vehicle.getTruckId() == null) {
                    continue;
                }
                reservedTruckIds.add(vehicle.getTruckId());
                for (LoadCargoItem item : bin.getOrders()) {
                    assignedOrderIds.add(item.getOrderId());
                }

                TripsTruckDriverDTO tripsTruckDriver = new TripsTruckDriverDTO(
                        IdConvert.toStr(vehicle.getTripsId()),
                        IdConvert.toStr(vehicle.getTruckId()),
                        vehicle.getDriverId());
                OrderLineTripsTruckDriverDTO assignment = new OrderLineTripsTruckDriverDTO(
                        tripsTruckDriver, IdConvert.toStr(cache.getTransportLineId()), groups);
                assignment.setClassifyId(firstGroupId(groups));
                assignment.setStartOrgId(cache.getStartOrgId());
                assignment.setEndOrgId(cache.getEndOrgId());
                assignment.setTruckTypeId(vehicle.getTruckTypeId());
                assignment.setAllowableLoad(vehicle.getAllowableLoad());
                assignment.setAllowableVolume(vehicle.getAllowableVolume());
                assignment.setMeasureLong(vehicle.getMeasureLong());
                assignment.setMeasureWidth(vehicle.getMeasureWidth());
                assignment.setMeasureHigh(vehicle.getMeasureHigh());
                assignment.setDepartureTime(vehicle.getDepartureTime());
                assignment.setCargoItems(bin.getOrders());
                assignments.add(assignment);
            }

            // 未分配订单：按引擎原因码登记异常单转人工（缺货量/超载/单票超限/无车等）
            for (LoadCargoItem item : items) {
                if (assignedOrderIds.contains(item.getOrderId())) {
                    continue;
                }
                LoadPlanIssue issue = findIssueByOrder(result.getIssues(), item.getOrderId());
                LoadPlanIssueType type = issue == null ? LoadPlanIssueType.NO_FEASIBLE_VEHICLE : issue.getType();
                String message = issue == null ? "无可行车辆，需人工配载" : issue.getMessage();
                registerManualItem(item, agencyId, type, message);
            }
        }
        log.info("[C8] 配载调度完成，分配项={}，批次预留车辆={}", assignments.size(), reservedTruckIds.size());
        return assignments;
    }

    /**
     * 汇总本线全部货量项并补全线路/机构信息（分类阶段已批量装配）
     */
    private List<LoadCargoItem> collectCargoItems(List<OrderClassifyGroupDTO> groups, CacheLineDetailEntity cache) {
        List<LoadCargoItem> items = new ArrayList<>();
        if (CollectionUtils.isEmpty(groups)) {
            return items;
        }
        for (OrderClassifyGroupDTO group : groups) {
            if (!CollectionUtils.isEmpty(group.getCargoItems())) {
                for (LoadCargoItem item : group.getCargoItems()) {
                    item.setTransportLineId(cache.getTransportLineId());
                    if (item.getStartOrgId() == null) {
                        item.setStartOrgId(group.getStartOrgId());
                    }
                    if (item.getEndOrgId() == null) {
                        item.setEndOrgId(group.getEndOrgId());
                    }
                    items.add(item);
                }
                continue;
            }
            // 兜底：分类阶段未装配货量（理论不发生），构造空项让引擎判缺货量转人工
            if (!CollectionUtils.isEmpty(group.getOrders())) {
                for (String orderId : group.getOrders()) {
                    items.add(LoadCargoItem.builder()
                            .orderId(orderId)
                            .currentOrgId(group.getCurrentOrgId())
                            .startOrgId(group.getStartOrgId())
                            .endOrgId(group.getEndOrgId())
                            .transportLineId(cache.getTransportLineId())
                            .build());
                }
            }
        }
        return items;
    }

    /**
     * 兜底登记：线路信息缺失/货量未装配时，按分组订单登记异常单，禁止静默丢弃
     */
    private void registerGroupsManual(List<OrderClassifyGroupDTO> groups, Long orgId,
                                      LoadPlanIssueType type, String message) {
        if (CollectionUtils.isEmpty(groups)) {
            log.warn("[C8] 线路分组为空，无订单可登记异常单: {}", message);
            return;
        }
        for (OrderClassifyGroupDTO group : groups) {
            if (group == null) {
                continue;
            }
            if (!CollectionUtils.isEmpty(group.getCargoItems())) {
                registerManual(group.getCargoItems(), orgId, type, message);
                continue;
            }
            if (!CollectionUtils.isEmpty(group.getOrders())) {
                for (String orderId : group.getOrders()) {
                    registerManualItem(LoadCargoItem.builder()
                            .orderId(orderId)
                            .currentOrgId(group.getCurrentOrgId())
                            .startOrgId(group.getStartOrgId())
                            .endOrgId(group.getEndOrgId())
                            .build(), orgId, type, message);
                }
            }
        }
    }

    private Long firstGroupId(List<OrderClassifyGroupDTO> groups) {
        if (CollectionUtils.isEmpty(groups)) {
            return null;
        }
        return groups.get(0).getId();
    }

    private LoadPlanIssue findIssueByOrder(List<LoadPlanIssue> issues, String orderId) {
        if (CollectionUtils.isEmpty(issues) || orderId == null) {
            return null;
        }
        return issues.stream()
                .filter(i -> orderId.equals(i.getOrderId()))
                .findFirst()
                .orElse(null);
    }

    private void registerManual(List<LoadCargoItem> items, Long orgId, LoadPlanIssueType type, String message) {
        for (LoadCargoItem item : items) {
            registerManualItem(item, orgId, type, message);
        }
    }

    private void registerManualItem(LoadCargoItem item, Long orgId, LoadPlanIssueType type, String message) {
        try {
            String reason = type == null ? "待人工配载" : type.name() + "：" + type.getGuidance();
            if (message != null && !message.isBlank()) {
                reason = reason + "（" + message + "）";
            }
            scheduleExceptionOrderService.registerExceptionOrder(item.getOrderId(), orgId, reason);
        } catch (Exception e) {
            log.error("[C8] 登记异常调度订单失败: orderId={}", item.getOrderId(), e);
        }
    }

    /**
     * 读取《77》§5.2 动态配置，缺省回落默认值（禁止字面量散落在调用处）
     */
    private LoadPlanRuleConfig resolveRuleConfig() {
        LoadPlanRuleConfig.LoadPlanRuleConfigBuilder builder = LoadPlanRuleConfig.builder();
        builder.weightSafetyFactor(parseDecimal(dynamicConfigService.get(
                "dispatch.load.weight-safety-factor", "0.98")));
        builder.volumeFillFactor(parseDecimal(dynamicConfigService.get(
                "dispatch.load.volume-fill-factor", "0.85")));
        builder.fullThresholdPercent(dynamicConfigService.getInt(
                "dispatch.load.full-threshold-percent", 90));
        builder.minDepartureLeadMinutes(dynamicConfigService.getInt(
                "dispatch.load.min-departure-lead-minutes", 30));
        builder.autoConfirm(dynamicConfigService.getBoolean("dispatch.load.auto-confirm", true));
        return builder.build();
    }

    private BigDecimal parseDecimal(String value) {
        try {
            return new BigDecimal(value.trim());
        } catch (Exception e) {
            return new BigDecimal("0.98");
        }
    }
}
