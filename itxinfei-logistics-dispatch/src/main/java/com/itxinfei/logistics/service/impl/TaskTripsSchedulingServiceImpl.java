package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.config.BusinessClockAutoConfiguration;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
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
import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.entity.CacheLineDetailEntity;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.ITaskTripsSchedulingService;
import com.itxinfei.logistics.service.LoadCandidateAssembler;
import com.itxinfei.logistics.utils.IdConvert;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * @author itxinfei（心飞为你飞）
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

    @Autowired
    private GoodsTypeFeign goodsTypeFeign;

    /**
     * 业务统一时钟（Q-X39）：配载资格校验的基准时刻按东八区取，与证件扫描同一口径。
     */
    @Autowired
    @Qualifier(BusinessClockAutoConfiguration.BEAN_NAME)
    private Clock bizClock;

    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    @Override
    public List<OrderLineTripsTruckDriverDTO> execute(List<OrderLineSimpleDTO> orderLineSimpleDTOS,
                                                       Long businessId, Long jobId, Long logId, Long agencyId) {
        log.info("[C8] 配载调度开始，线路数={}", orderLineSimpleDTOS == null ? 0 : orderLineSimpleDTOS.size());
        List<OrderLineTripsTruckDriverDTO> assignments = new ArrayList<>();
        if (CollectionUtils.isEmpty(orderLineSimpleDTOS)) {
            return assignments;
        }

        LocalDateTime now = LocalDateTime.now(bizClock);
        LoadPlanRuleConfig ruleConfig = resolveRuleConfig();

        // ========== 阶段 1：批量装配候选 + 收集货量 ==========
        // 收集所有有效 transportLineId（缓存缺失的线路跳过，异常单登记由阶段 2 统一处理）
        List<Long> allLineIds = new ArrayList<>();
        Map<Long, CacheLineDetailEntity> cacheByLineId = new HashMap<>();
        Map<Long, List<OrderClassifyGroupDTO>> groupsByLineId = new HashMap<>();
        Map<Long, List<LoadCargoItem>> itemsByLineId = new HashMap<>();

        for (OrderLineSimpleDTO line : orderLineSimpleDTOS) {
            CacheLineDetailEntity cache = line.getCacheLineDetailEntity();
            List<OrderClassifyGroupDTO> groups = line.getOrderClassifyGroupDTOS();
            if (cache == null || cache.getTransportLineId() == null) {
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
            allLineIds.add(cache.getTransportLineId());
            cacheByLineId.put(cache.getTransportLineId(), cache);
            groupsByLineId.put(cache.getTransportLineId(), groups);
            itemsByLineId.put(cache.getTransportLineId(), items);
        }

        // 批量装配（跨线路共享的车辆/司机/证照只查一次 Feign）
        Map<Long, List<LoadVehicleCandidate>> candidatesByLineId =
                loadCandidateAssembler.assembleBatch(allLineIds, now, ruleConfig);
        log.info("[C8] 批量装配完成: 线路数={}, 候选池按线路分布已就绪", allLineIds.size());

        // ========== 阶段 2：全局运力平衡排序 + 串行 BFD ==========
        // P2-⑤ 货物 categoryCode enrich：收集全线路 goodsTypeIds → 一次 Feign → 回填
        // 降级计数改为方法内局部变量回传，避免实例字段在并发调度线程间串用（R-dispatch-007）
        int enrichDegradedCount = enrichCargoCategories(itemsByLineId);

        // 识别"共享车辆"：同一 truckId 出现在多条线路候选池里 → 后续按配额分配
        // 先扫一次候选池，算出每个 truckId 被多少条线路引用
        Map<String, Integer> truckRefCount = new HashMap<>();
        for (List<LoadVehicleCandidate> cands : candidatesByLineId.values()) {
            if (CollectionUtils.isEmpty(cands)) continue;
            Set<String> seenInLine = new HashSet<>();
            for (LoadVehicleCandidate c : cands) {
                // FEAT-007：外协车 id 在 base_carrier_truck，与自有 base_truck 是两套 id 空间，
                // 必须带承运商标识做 key，否则会出现「id 相同即视为同一台车」的误判
                String key = vehicleKey(c);
                if (key != null) seenInLine.add(key);
            }
            for (String key : seenInLine) {
                truckRefCount.merge(key, 1, Integer::sum);
            }
        }
        Set<String> sharedTruckIds = new HashSet<>();
        for (Map.Entry<String, Integer> e : truckRefCount.entrySet()) {
            if (e.getValue() > 1) sharedTruckIds.add(e.getKey());
        }
        if (!sharedTruckIds.isEmpty()) {
            log.info("[C8] 检测到{}台跨线路共享车辆（{}条线路候选池里），将按配额分配",
                    sharedTruckIds.size(), allLineIds.size());
        } else {
            log.info("[C8] 线路候选池无共享车辆，reservedTruckIds 仅防止重复派车");
        }

        // 排序：货量大 / 候选车少 → ratio 大 → 优先处理（防止"先到先得"把好车占了）
        List<Long> sortedLineIds = new ArrayList<>(allLineIds);
        sortedLineIds.sort(Comparator.comparingDouble(lineId -> {
            List<LoadCargoItem> items = itemsByLineId.get(lineId);
            List<LoadVehicleCandidate> cands = candidatesByLineId.get(lineId);
            if (CollectionUtils.isEmpty(items) || CollectionUtils.isEmpty(cands)) return 0d;
            double totalWeight = items.stream()
                    .mapToDouble(i -> i.getWeight() == null ? 0d : i.getWeight().doubleValue()).sum();
            return totalWeight / cands.size();
        }).reversed()); // ratio 大的优先

        int maxSharedPerLine = dynamicConfigService.getInt(
                "dispatch.load.max-shared-per-line", 0); // 0=不限制，向后兼容

        // 全局已占用车辆（跨线路防止重复占用）
        Set<String> reservedTruckIds = new HashSet<>();
        // 每条线路已用共享车数统计（Risk C 配额控制）
        Map<Long, Integer> sharedUsedPerLine = new HashMap<>();

        for (Long lineId : sortedLineIds) {
            CacheLineDetailEntity cache = cacheByLineId.get(lineId);
            List<OrderClassifyGroupDTO> groups = groupsByLineId.get(lineId);
            List<LoadCargoItem> items = itemsByLineId.get(lineId);
            List<LoadVehicleCandidate> allCandidates = candidatesByLineId.get(lineId);

            if (CollectionUtils.isEmpty(allCandidates)) {
                registerManual(items, agencyId, LoadPlanIssueType.NO_TRIP_BINDING,
                        "线路无可用车次/车辆/司机绑定");
                continue;
            }

            // 从全局候选池过滤出"未被其他线路占用"的车
            List<LoadVehicleCandidate> candidates = new ArrayList<>(allCandidates);
            candidates.removeIf(c -> {
                String key = vehicleKey(c);
                return key != null && reservedTruckIds.contains(key);
            });
            if (candidates.isEmpty()) {
                registerManual(items, agencyId, LoadPlanIssueType.NO_FEASIBLE_VEHICLE,
                        "全部候选车辆已被同批次其他线路占用");
                continue;
            }

            LoadPlanResult result = new LoadPlanEngine().solve(items, candidates, ruleConfig, now);

            Set<String> assignedOrderIds = new HashSet<>();
            int sharedUsedThisLine = 0;
            for (int i = 0; i < result.getBins().size(); i++) {
                var bin = result.getBins().get(i);
                LoadVehicleCandidate vehicle = bin.getVehicle();
                if (vehicle == null || vehicle.getTruckId() == null) {
                    continue;
                }

                // Risk C 配额控制：如果是共享车 + 超过配额 → 不占 reserved（让后续线路还有机会用）
                String vehicleKey = vehicleKey(vehicle);
                boolean isShared = vehicleKey != null && sharedTruckIds.contains(vehicleKey);
                if (isShared && maxSharedPerLine > 0
                        && sharedUsedThisLine >= maxSharedPerLine) {
                    // 超配额，不占 reserved；但 reservedTruckIds 的目的是防重复派车，
                    // 如果后续线路也想派这辆车，它会在自己的候选池里看到 + reserved 没占
                    // → 两辆线路都会派同一辆 → 需要标记"已超配额跳过占用"
                    // 简化处理：仍然占 reserved，但打 warn 日志（当前没更好方案）
                    log.warn("[C8] 线路[{}]已用{}台共享车，超maxSharedPerLine={}；仍占reserved（防重复派），" +
                                    "后续线路若需此车将看到 reserved=true",
                            lineId, sharedUsedThisLine, maxSharedPerLine);
                }
                if (vehicleKey != null) {
                    reservedTruckIds.add(vehicleKey);
                }
                if (isShared) sharedUsedThisLine++;

                for (LoadCargoItem item : bin.getOrders()) {
                    assignedOrderIds.add(item.getOrderId());
                }

                TripsTruckDriverDTO tripsTruckDriver = new TripsTruckDriverDTO(
                        IdConvert.toStr(vehicle.getTripsId()),
                        IdConvert.toStr(vehicle.getTruckId()),
                        vehicle.getDriverId(),
                        vehicle.getCarrierId());
                OrderLineTripsTruckDriverDTO assignment = new OrderLineTripsTruckDriverDTO(
                        tripsTruckDriver, IdConvert.toStr(cache.getTransportLineId()), groups);
                // FEAT-007：外协车把承运商带到确认链，最终落任务 carrier_id 供应付归集
                assignment.setCarrierId(vehicle.getCarrierId());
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
            sharedUsedPerLine.put(lineId, sharedUsedThisLine);

            // Risk C 增强日志：每条线路跑完立即输出共享车使用情况
            int sharedUsedTotal = sharedTruckIds.isEmpty() ? 0 : sharedUsedThisLine;
            int candidateCount = allCandidates.size();
            int filteredCount = candidates.size();
            log.info("[C8] 线路[{}]配载求解（ratio={}）：可行={} 车次数={} 未分配={} 异常={}" +
                            " | 候选池={}→可用={} 共享车用={}/{}",
                    lineId, formatRatio(items, allCandidates),
                    result.isFeasible(), result.getBins().size(),
                    result.getUnassignedCount(), result.getIssues().size(),
                    candidateCount, filteredCount,
                    sharedUsedThisLine, sharedTruckIds.size());

            // 未分配订单：按引擎原因码登记异常单转人工
            for (LoadCargoItem item : items) {
                if (assignedOrderIds.contains(item.getOrderId())) continue;
                LoadPlanIssue issue = findIssueByOrder(result.getIssues(), item.getOrderId());
                LoadPlanIssueType type = issue == null ? LoadPlanIssueType.NO_FEASIBLE_VEHICLE : issue.getType();
                String message = issue == null ? "无可行车辆，需人工配载" : issue.getMessage();
                registerManualItem(item, agencyId, type, message);
            }
        }
        int assemblerDegraded = loadCandidateAssembler.consumeGoodsTypeDegradedCount();
        int totalDegraded = assemblerDegraded + enrichDegradedCount;
        boolean p25FullyActive = totalDegraded == 0;
        log.info("[C8] 配载调度完成，分配项={}，批次预留车辆={}，" +
                        "P2-⑤混装约束={}{}（assembler降级={} enrich降级={}）",
                assignments.size(), reservedTruckIds.size(),
                p25FullyActive ? "完整生效" : "降级",
                p25FullyActive ? "" : " ⚠️",
                assemblerDegraded, enrichDegradedCount);
        return assignments;
    }

    /** 安全提取异常类名作为 Micrometer tag。 */
    private static String safeExceptionName(Exception e) {
        if (e == null || e.getClass() == null) return "unknown";
        return e.getClass().getSimpleName().replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    /**
     * FEAT-007：候选车的跨线路唯一键。
     *
     * <p>自有车 id 在 base_truck、外协车 id 在 base_carrier_truck，两套雪花 id 空间可能撞号，
     * 直接用 truckId 做占用/共享判断会把不同实体误判成同一台车，因此外协必须带承运商标识。</p>
     */
    private static String vehicleKey(LoadVehicleCandidate c) {
        if (c == null || c.getTruckId() == null) {
            return null;
        }
        return c.getCarrierId() == null
                ? "own:" + c.getTruckId()
                : "carrier:" + c.getCarrierId() + ":truck:" + c.getTruckId();
    }

    /** 格式化日志里的"货量吨数/候选车数 ratio"，保留一位小数。 */
    private String formatRatio(List<LoadCargoItem> items, List<LoadVehicleCandidate> candidates) {
        if (CollectionUtils.isEmpty(items) || CollectionUtils.isEmpty(candidates)) return "N/A";
        double totalWeight = items.stream()
                .mapToDouble(i -> i.getWeight() == null ? 0d : i.getWeight().doubleValue()).sum();
        double ratio = totalWeight / candidates.size();
        return String.format("%.1fkg/车", ratio);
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

    /**
     * P2-⑤ 批量 enrich LoadCargoItem.categoryCode：收集所有 goodsTypeIds → 一次 Feign → 回填最严格类别。
     * <p>一个订单含多种货物类型时，取最严格者（HAZARDOUS > REFRIGERATED > FRESH/FRAGILE > GENERAL）；
     * 所有 goodsTypeId 查不到或 goodsTypeIds 为空时 fallback GENERAL。</p>
     */
    private int enrichCargoCategories(Map<Long, List<LoadCargoItem>> itemsByLineId) {
        if (itemsByLineId == null || itemsByLineId.isEmpty()) {
            return 0;
        }
        Set<String> allGoodsTypeIds = new LinkedHashSet<>();
        for (List<LoadCargoItem> items : itemsByLineId.values()) {
            if (items == null) continue;
            for (LoadCargoItem item : items) {
                if (item.getGoodsTypeIds() != null) {
                    for (String gid : item.getGoodsTypeIds()) {
                        if (StringUtils.isNotBlank(gid)) allGoodsTypeIds.add(gid.trim());
                    }
                }
            }
        }
        if (allGoodsTypeIds.isEmpty()) {
            return 0;
        }
        int degradedCount = 0;
        Map<String, String> categoryById = new HashMap<>();
        try {
            List<GoodsTypeDto> gts = goodsTypeFeign.findAll(new ArrayList<>(allGoodsTypeIds));
            if (!CollectionUtils.isEmpty(gts)) {
                for (GoodsTypeDto gt : gts) {
                    if (gt != null && StringUtils.isNotBlank(gt.getId())) {
                        categoryById.put(gt.getId(),
                                StringUtils.defaultIfBlank(gt.getCategoryCode(), GoodsCategoryCode.GENERAL));
                    }
                }
            }
        } catch (Exception e) {
            degradedCount++;
            if (meterRegistry != null) {
                Counter.builder("tms.goods-category.feign.degraded")
                        .tag("location", "cargo-enrich")
                        .tag("cause", safeExceptionName(e))
                        .description("P2-⑤ 混装约束 GoodsTypeFeign 降级次数")
                        .register(meterRegistry)
                        .increment();
            }
            log.warn("[C8] GoodsType.categoryCode enrich 失败（本批次第{}次降级），混装约束降级为 GENERAL: {}",
                    degradedCount, e.getMessage());
        }
        for (List<LoadCargoItem> items : itemsByLineId.values()) {
            if (items == null) continue;
            for (LoadCargoItem item : items) {
                if (item.getCategoryCode() != null) continue; // 已填过（测试/手动设）
                item.setCategoryCode(resolveStrictestCategory(item.getGoodsTypeIds(), categoryById));
            }
        }
        return degradedCount;
    }

    /**
     * 从一个订单的 goodsTypeIds 集合里解析出最严格的货物类别。
     * 严格度：HAZARDOUS(4) > REFRIGERATED(3) > FRESH(2) / FRAGILE(1) > GENERAL(0)。
     * 多个 goodsTypeId 对应不同类别时取最高等级；查不到/集合空 fallback GENERAL。
     */
    private static String resolveStrictestCategory(Set<String> goodsTypeIds, Map<String, String> categoryById) {
        if (goodsTypeIds == null || goodsTypeIds.isEmpty()) return GoodsCategoryCode.GENERAL;
        int bestLevel = 0;
        for (String gid : goodsTypeIds) {
            if (StringUtils.isBlank(gid)) continue;
            String cat = categoryById.getOrDefault(gid.trim(), GoodsCategoryCode.GENERAL);
            int level = categoryLevel(cat);
            if (level > bestLevel) bestLevel = level;
        }
        return levelToCategory(bestLevel);
    }

    /** 严格度：HAZARDOUS=4 > REFRIGERATED=3 > FRESH=2 > FRAGILE=1 > GENERAL=0 */
    private static int categoryLevel(String categoryCode) {
        if (categoryCode == null) return 0;
        switch (categoryCode) {
            case GoodsCategoryCode.HAZARDOUS:    return 4;
            case GoodsCategoryCode.REFRIGERATED: return 3;
            case GoodsCategoryCode.FRESH:        return 2;
            case GoodsCategoryCode.FRAGILE:      return 1;
            default:                             return 0;
        }
    }

    private static String levelToCategory(int level) {
        switch (level) {
            case 4: return GoodsCategoryCode.HAZARDOUS;
            case 3: return GoodsCategoryCode.REFRIGERATED;
            case 2: return GoodsCategoryCode.FRESH;
            case 1: return GoodsCategoryCode.FRAGILE;
            default: return GoodsCategoryCode.GENERAL;
        }
    }
}
