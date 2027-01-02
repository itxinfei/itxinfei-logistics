package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.common.config.BusinessClockAutoConfiguration;
import com.itxinfei.logistics.common.gps.GpsOnlineFilter;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.engine.LoadCapacityCalculator;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.feign.license.LicenseReminderFeign;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDueDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.truck.TruckMaintenanceFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.utils.IdConvert;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 配载车辆候选装配器（C8《77》§8.8-2）
 *
 * <p>枚举线路下全部车次与绑定车辆/司机，批量查询车辆、车型、司机，复用 GPS 在线过滤，
 * 并调用 WORK 查询车辆在途占用，输出引擎可用的 {@link LoadVehicleCandidate}。</p>
 *
 * <p>所有远程读取失败按"不可自动配载"处理：占用查询失败时全部标记占用，避免带病自动派车。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class LoadCandidateAssembler {

    /** Q-X40：可参与「换证在途」豁免的证照类型（与 base_license_reminder.license_type 同一真源） */
    private static final Set<String> KNOWN_LICENSE_TYPES = Set.of(
            LicenseTypes.VEHICLE_LICENSE,
            LicenseTypes.INSPECTION_VALIDITY,
            LicenseTypes.MANDATORY_SCRAP,
            LicenseTypes.TRANSPORT_CERTIFICATE,
            LicenseTypes.DRIVER_LICENSE,
            LicenseTypes.QUALIFICATION_CERTIFICATE);

    @Autowired
    private TransportTripsFeign transportTripsFeign;

    @Autowired
    private TruckFeign truckFeign;

    @Autowired
    private TruckTypeFeign truckTypeFeign;

    @Autowired
    private UserFeign userFeign;

    @Autowired
    private GpsOnlineFilter gpsOnlineFilter;

    @Autowired
    private LoadPlanFeign loadPlanFeign;

    @Autowired
    private TruckLicenseFeign truckLicenseFeign;

    /** CMP-03③：每车最近一条维保/保险登记的下次到期日（配载禁派输入） */
    @Autowired
    private TruckMaintenanceFeign truckMaintenanceFeign;

    @Autowired
    private DriverFeign driverFeign;

    @Autowired
    private GoodsTypeFeign goodsTypeFeign;

    /** Q-X40：证照「换证在途」批量取数，供引擎按证照类型豁免过期禁派 */
    @Autowired
    private LicenseReminderFeign licenseReminderFeign;

    @Autowired
    private TransportLineFeign transportLineFeign;

    /** FEAT-007：外协运力池（base:carrier:capacity，已按「合作中+许可证未过期」过滤） */
    @Autowired
    private CarrierFeign carrierFeign;

    /**
     * 业务统一时钟（Q-X39）：发车日基准与证件扫描同一口径，原写死 Asia/Shanghai 改为可注入。
     */
    @Autowired
    @Qualifier(BusinessClockAutoConfiguration.BEAN_NAME)
    private Clock bizClock;

    /**
     * P2-⑤ GoodsTypeFeign 降级熔断计数：车型→类别资格反查失败时 +1。
     * Prometheus/Grafana 可按 tag location=vehicle-categories 配置告警规则。
     */
    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    /** 本批次 GoodsTypeFeign 降级次数（execute() 单次调度内累计，job 结束时汇总）。 */
    private final ThreadLocal<int[]> goodsTypeFeignDegraded = ThreadLocal.withInitial(() -> new int[1]);

    /**
     * 装配某线路在当前时间的全部可用车辆候选（单线路版本）。
     *
     * @param transportLineId 线路ID
     * @param now             当前时间（发车准备时间判定基准）
     * @return 候选车辆列表，无车次/无绑定/远程失败时返回空列表
     */
    public List<LoadVehicleCandidate> assemble(Long transportLineId, LocalDateTime now) {
        if (transportLineId == null) {
            return Collections.emptyList();
        }
        Map<Long, List<LoadVehicleCandidate>> map = assembleBatch(List.of(transportLineId), now);
        return map.getOrDefault(transportLineId, Collections.emptyList());
    }

    /**
     * 批量装配多条线路的候选车辆（跨线路共享的车辆/司机/证照只查一次 Feign）。
     *
     * <p>适用场景：调度器在一个 job 内同时处理多个并行线路时，
     * 原先每条线路各自独立调 assemble() 会对同一批车辆重复查询 trucks/drivers/licenses，
     * 批量装配把这些远程调用合并成一次，且返回按 transportLineId 分组的候选池，
     * 调度器可以在此基础上做"货量/运力比例"排序 + 全局 availableTruckIds 过滤，
     * 防止某条线路先把好车占了导致其他线路运力不足。</p>
     *
     * @param transportLineIds 线路ID集合（空或全 null 返回空 Map）
     * @param now              当前时间
     * @return key = transportLineId，value = 该线路候选车辆列表；装配失败的线路不进 Map
     */
    public Map<Long, List<LoadVehicleCandidate>> assembleBatch(List<Long> transportLineIds, LocalDateTime now) {
        return assembleBatch(transportLineIds, now, new LoadPlanRuleConfig());
    }

    /**
     * 批量装配（含 FEAT-007 外协兜底）。
     *
     * <p>ruleConfig 用于判定「自有候选是否合格」：某线路没有任何合格自有候选时，
     * 才把外协运力池（base:carrier:capacity）补进该线路候选，落实「自有车优先、不够时外协补」。</p>
     *
     * @param ruleConfig 配载规则（最短发车提前量等），为空时用默认值
     */
    public Map<Long, List<LoadVehicleCandidate>> assembleBatch(List<Long> transportLineIds, LocalDateTime now,
                                                              LoadPlanRuleConfig ruleConfig) {
        LoadPlanRuleConfig config = ruleConfig == null ? new LoadPlanRuleConfig() : ruleConfig;
        // 每批次从零计数（R-dispatch-0016）：调度跑在 XXL-Job 复用线程上，若上一批异常未走到
        // consumeGoodsTypeDegradedCount，ThreadLocal 里的旧值会让本批次降级数被串台。
        goodsTypeFeignDegraded.get()[0] = 0;
        Map<Long, List<LoadVehicleCandidate>> result = new HashMap<>();
        if (transportLineIds == null || transportLineIds.isEmpty()) {
            return result;
        }
        // 去 null 去重，保持顺序（Set 用 LinkedHashSet）
        Set<Long> lineIds = new LinkedHashSet<>();
        for (Long id : transportLineIds) {
            if (id != null) lineIds.add(id);
        }
        if (lineIds.isEmpty()) {
            return result;
        }

        // P2-⑦ 批量拉取线路 estimatedTime（单程耗时，分钟），后续按 transportLineId 回填到候选车
        Map<Long, Integer> lineEstimatedMinutes = new HashMap<>();
        try {
            List<String> lineIdStrs = lineIds.stream().map(IdConvert::toStr).collect(Collectors.toList());
            List<TransportLineDto> lines = transportLineFeign.findAll(lineIdStrs, null, null);
            if (!CollectionUtils.isEmpty(lines)) {
                for (TransportLineDto line : lines) {
                    if (line == null || StringUtils.isBlank(line.getId())) continue;
                    Long lineId = IdConvert.toLong(line.getId());
                    if (lineId == null || line.getEstimatedTime() == null) continue;
                    lineEstimatedMinutes.put(lineId, line.getEstimatedTime().intValue());
                }
            }
        } catch (Exception e) {
            log.warn("[C8] TransportLine.estimatedTime 查询失败，P2-⑦ 时间窗透传降级为 null: {}", e.getMessage());
        }

        // 1) 所有线路的车次拉取（逐线路调用，Feign 接口仅支持单 transportLineId；
        //    跨线路共享的车辆/司机/证照将在后续步骤合并后批量查询）
        Map<String, TransportTripsDto> tripsById = new HashMap<>();
        Map<Long, List<String>> tripsByLineId = new HashMap<>();
        Map<String, LocalDateTime> departureTimeByTrips = new HashMap<>();
        for (Long lineId : lineIds) {
            List<TransportTripsDto> tripsList = transportTripsFeign.findAll(IdConvert.toStr(lineId), null);
            if (CollectionUtils.isEmpty(tripsList)) {
                log.warn("[C8-batch] 线路[{}]无车次，跳过", lineId);
                continue;
            }
            List<String> validTripsIds = new ArrayList<>();
            for (TransportTripsDto trips : tripsList) {
                if (trips == null || StringUtils.isBlank(trips.getId()) || !Integer.valueOf(1).equals(trips.getStatus())) {
                    continue;
                }
                LocalDateTime departureTime = parseDepartureTime(trips.getDepartureTime());
                if (departureTime == null) continue;
                tripsById.put(trips.getId(), trips);
                departureTimeByTrips.put(trips.getId(), departureTime);
                validTripsIds.add(trips.getId());
            }
            if (!validTripsIds.isEmpty()) {
                tripsByLineId.put(lineId, validTripsIds);
            }
        }
        if (tripsById.isEmpty()) {
            return result;
        }

        // 2) 所有车次的绑定关系拉取（车次→车辆+司机；Feign 接口仅支持单 transportTripsId）
        Map<String, List<TransportTripsTruckDriverDto>> bindingsByTrips = new HashMap<>();
        for (String tripsId : tripsById.keySet()) {
            List<TransportTripsTruckDriverDto> bindings = transportTripsFeign.findAllTruckDriverTransportTrips(
                    tripsId, null, null, null);
            if (!CollectionUtils.isEmpty(bindings)) {
                bindingsByTrips.put(tripsId, bindings);
            }
        }
        if (bindingsByTrips.isEmpty()) {
            return result;
        }

        // 3) 跨线路共享：一次收集全部 truckIds + driverIds，后续批量查 Feign
        Set<String> truckIdSet = new LinkedHashSet<>();
        Set<Long> driverIdSet = new LinkedHashSet<>();
        for (List<TransportTripsTruckDriverDto> bindings : bindingsByTrips.values()) {
            for (TransportTripsTruckDriverDto binding : bindings) {
                if (StringUtils.isNotBlank(binding.getTruckId())) {
                    truckIdSet.add(binding.getTruckId().trim());
                }
                Long driverId = IdConvert.toLong(binding.getUserId());
                if (driverId != null) driverIdSet.add(driverId);
            }
        }
        if (truckIdSet.isEmpty() || driverIdSet.isEmpty()) {
            return result;
        }

        // 4-6) 批量查 trucks / types / drivers / licenses / 占用 / 在线（全量合并后一次 Feign）
        List<TruckDto> trucks = truckFeign.findAll(new ArrayList<>(truckIdSet), null);
        Map<String, TruckDto> truckMap = CollectionUtils.isEmpty(trucks) ? Collections.emptyMap() : trucks.stream()
                .filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                .collect(Collectors.toMap(TruckDto::getId, t -> t, (a, b) -> a));

        Set<String> typeIdSet = truckMap.values().stream()
                .map(TruckDto::getTruckTypeId).filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TruckTypeDto> typeMap = new HashMap<>();
        if (!typeIdSet.isEmpty()) {
            List<TruckTypeDto> types = truckTypeFeign.findAll(new ArrayList<>(typeIdSet));
            if (!CollectionUtils.isEmpty(types)) {
                typeMap = types.stream()
                        .filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                        .collect(Collectors.toMap(TruckTypeDto::getId, t -> t, (a, b) -> a));
            }
        }

        // P2-⑤：车型 goodsTypeIds → GoodsType.categoryCode 反查，构建 typeId → allowedCategories
        Map<String, Set<String>> typeAllowedCategories = new HashMap<>();
        Map<String, List<String>> typeGoodsTypeIds = new HashMap<>();
        if (!typeMap.isEmpty()) {
            Set<String> allGoodsTypeIds = new LinkedHashSet<>();
            for (TruckTypeDto type : typeMap.values()) {
                List<String> gids = type.getGoodsTypeIds();
                if (!CollectionUtils.isEmpty(gids)) {
                    typeGoodsTypeIds.put(type.getId(), gids);
                    for (String gid : gids) {
                        if (StringUtils.isNotBlank(gid)) allGoodsTypeIds.add(gid);
                    }
                }
            }
            if (!allGoodsTypeIds.isEmpty()) {
                Map<String, String> goodsTypeCategoryById = new HashMap<>();
                try {
                    List<GoodsTypeDto> gts = goodsTypeFeign.findAll(new ArrayList<>(allGoodsTypeIds));
                    if (!CollectionUtils.isEmpty(gts)) {
                        for (GoodsTypeDto gt : gts) {
                            if (gt != null && StringUtils.isNotBlank(gt.getId())) {
                                goodsTypeCategoryById.put(gt.getId(),
                                        StringUtils.defaultIfBlank(gt.getCategoryCode(), GoodsCategoryCode.GENERAL));
                            }
                        }
                    }
                } catch (Exception e) {
                    int degraded = goodsTypeFeignDegraded.get()[0]++;
                    if (meterRegistry != null) {
                        Counter.builder("tms.goods-category.feign.degraded")
                                .tag("location", "vehicle-categories")
                                .tag("cause", safeExceptionName(e))
                                .description("P2-⑤ 混装约束 GoodsTypeFeign 降级次数")
                                .register(meterRegistry)
                                .increment();
                    }
                    log.warn("[C8] GoodsType.categoryCode 查询失败（第{}次降级），车型类别资格降级为 GENERAL-all: {}",
                            degraded, e.getMessage());
                }
                for (Map.Entry<String, List<String>> entry : typeGoodsTypeIds.entrySet()) {
                    Set<String> cats = new HashSet<>();
                    for (String gid : entry.getValue()) {
                        String cat = goodsTypeCategoryById.get(gid);
                        if (cat != null) cats.add(cat);
                    }
                    if (!cats.isEmpty()) typeAllowedCategories.put(entry.getKey(), cats);
                }
            }
        }

        List<UserDTO> users = userFeign.list(new ArrayList<>(driverIdSet), null, null, null);
        Map<Long, Boolean> driverStatusMap = CollectionUtils.isEmpty(users) ? Collections.emptyMap() : users.stream()
                .filter(u -> u != null && u.getId() != null)
                .collect(Collectors.toMap(UserDTO::getId, u -> Boolean.TRUE.equals(u.getStatus()), (a, b) -> a));

        // CAP-02 / C14b：司机「在岗状态」走 base_truck_driver.duty_status（档案维度），
        // 不再拿 sys_user.status 冒充——那是「账号能不能登录」，人不当班时账号照样正常。
        // 查询失败按「未登记」降级（null 不拦截），与证照缺失同一口径；故障车门禁不受影响。
        Map<Long, Integer> driverDutyMap = queryDriverDutyStatus(driverIdSet);

        Set<Long> occupiedTruckIds = queryOccupiedTruckIds(new ArrayList<>(truckIdSet));
        Set<String> onlineTruckIds = gpsOnlineFilter.onlineTruckIds(truckIdSet);
        Map<String, TruckLicenseDto> truckLicenseMap = queryTruckLicenses(truckIdSet);
        Map<String, TruckDriverLicenseDto> driverLicenseMap = queryDriverLicenses(driverIdSet);
        // CMP-03③：每车最近一条维保/保险登记的下次到期日（保险/维保过期禁派）。
        // 查询失败按「未登记」降级（null 不拦截），与证照缺失同一口径
        Map<String, Map<Integer, LocalDate>> maintenanceDueMap = queryMaintenanceDues(truckIdSet);
        // Q-X40：换证在途的证照类型（按车主/司机归属分组）。查询失败按「无在途」降级，维持禁派口径
        Map<Long, Set<String>> renewingTypesByOwner = loadRenewingLicenseTypes();

        // 7) 组装候选：按线路分组回填
        for (Map.Entry<Long, List<String>> lineEntry : tripsByLineId.entrySet()) {
            Long lineId = lineEntry.getKey();
            List<LoadVehicleCandidate> lineCandidates = new ArrayList<>();
            for (String tripsId : lineEntry.getValue()) {
                List<TransportTripsTruckDriverDto> bindings = bindingsByTrips.get(tripsId);
                if (CollectionUtils.isEmpty(bindings)) continue;
                for (TransportTripsTruckDriverDto binding : bindings) {
                    Long truckId = IdConvert.toLong(binding.getTruckId());
                    Long driverId = IdConvert.toLong(binding.getUserId());
                    if (truckId == null || driverId == null) continue;
                    TruckDto truck = truckMap.get(binding.getTruckId().trim());
                    if (truck == null) continue;
                    TruckTypeDto type = typeMap.get(truck.getTruckTypeId());
                    BigDecimal allowableLoad = truck.getAllowableLoad() != null && truck.getAllowableLoad().signum() > 0
                            ? truck.getAllowableLoad() : (type == null ? null : type.getAllowableLoad());
                    BigDecimal allowableVolume = truck.getAllowableVolume() != null && truck.getAllowableVolume().signum() > 0
                            ? truck.getAllowableVolume() : (type == null ? null : type.getAllowableVolume());
                    TruckLicenseDto vehicleLicense = truckLicenseMap.get(binding.getTruckId().trim());
                    TruckDriverLicenseDto driverLicense = driverLicenseMap.get(IdConvert.toStr(driverId));
                    // CMP-03③：该车最新登记的维保(type=1)/保险(type=2)到期日（无登记为 null 不拦截）
                    Map<Integer, LocalDate> dueByType = maintenanceDueMap.get(binding.getTruckId().trim());
                    LocalDate maintenanceDue = dueByType == null ? null : dueByType.get(1);
                    LocalDate insuranceExpire = dueByType == null ? null : dueByType.get(2);
                    lineCandidates.add(LoadVehicleCandidate.builder()
                            .tripsId(IdConvert.toLong(tripsId))
                            .truckId(truckId)
                            .truckTypeId(IdConvert.toLong(truck.getTruckTypeId()))
                            .driverId(driverId)
                            .transportLineId(lineId)
                            .departureTime(departureTimeByTrips.get(tripsId))
                            // P2-⑦ 线路单程耗时透传（来自 base_transport_line.estimatedTime；null 表示未知）
                            .estimatedTravelMinutes(lineEstimatedMinutes.get(lineId))
                            .allowableLoad(allowableLoad)
                            .allowableVolume(allowableVolume)
                            .measureLong(type == null ? null : type.getMeasureLong())
                            .measureWidth(type == null ? null : type.getMeasureWidth())
                            .measureHigh(type == null ? null : type.getMeasureHigh())
                            .truckStatus(truck.getStatus())
                            // CAP-02 / C14b：故障态透传（null=未登记，引擎不拦截）
                            .fault(truck.getFault())
                            .onlineStatus(onlineTruckIds.contains(binding.getTruckId().trim()) ? 1 : 0)
                            .driverStatus(Boolean.TRUE.equals(driverStatusMap.get(driverId)) ? 1 : 0)
                            // CAP-02 / C14b：在岗状态透传（duty_status=0 → 引擎剔除该司机名下车辆）
                            .dutyStatus(driverDutyMap.get(driverId))
                            .occupied(occupiedTruckIds.contains(truckId))
                            .validityPeriod(vehicleLicense == null ? null : vehicleLicense.getValidityPeriod())
                            .expirationDate(vehicleLicense == null ? null : vehicleLicense.getExpirationDate())
                            .mandatoryScrap(vehicleLicense == null ? null : vehicleLicense.getMandatoryScrap())
                            .transportCertificateValidUntil(vehicleLicense == null
                                    ? null : vehicleLicense.getTransportCertificateValidUntil())
                            .licenseValidUntil(driverLicense == null ? null : driverLicense.getLicenseValidUntil())
                            .qualificationValidUntil(driverLicense == null
                                    ? null : driverLicense.getQualificationValidUntil())
                            // CMP-03③：维保/保险过期禁派输入（无登记 null 不拦截）
                            .maintenanceDue(maintenanceDue)
                            .insuranceExpire(insuranceExpire)
                            // Q-X40：该车的车辆证照 + 该司机的驾驶证照，命中在途的类型合并透传
                            .renewingLicenseTypes(mergeRenewingTypes(renewingTypesByOwner, truckId, driverId))
                            // P2-⑤ 货物混装约束透传
                            .allowedGoodsTypeIds(typeGoodsTypeIds.get(truck.getTruckTypeId()))
                            .allowedCategories(typeAllowedCategories.get(truck.getTruckTypeId()))
                            .build());
                }
            }
            result.put(lineId, lineCandidates);
            log.info("[C8-batch] 线路[{}]候选车辆装配完成：{} 台", lineId, lineCandidates.size());
        }
        // FEAT-007：没有任何合格自有候选的线路才补外协运力池（「自有车优先、不够时外协补」）
        appendCarrierFallback(result, lineIds, typeMap, typeGoodsTypeIds, typeAllowedCategories,
                renewingTypesByOwner, now, config);
        return result;
    }

    /**
     * FEAT-007 外协兜底装配。
     *
     * <p>逐线路判断是否已有「合格自有候选」（复用引擎同一套 {@link LoadCapacityCalculator#checkVehicleEligibility}），
     * 只在完全没有合格自有车时才把 base 运力池的外协车转成候选，避免外协抢走本可给自有车的货。</p>
     *
     * <p>外协车默认口径（已与业务确认）：无 GPS 设备视为在线；司机取该承运商在职司机并跨线路去重；
     * 无车次绑定，发车时间按「即时可派＋规则最短提前量」；任务侧落 carrier_id 用于应付归集。</p>
     */
    private void appendCarrierFallback(Map<Long, List<LoadVehicleCandidate>> result,
                                       Set<Long> allLineIds,
                                       Map<String, TruckTypeDto> typeMap,
                                       Map<String, List<String>> typeGoodsTypeIds,
                                       Map<String, Set<String>> typeAllowedCategories,
                                       Map<Long, Set<String>> renewingTypesByOwner,
                                       LocalDateTime now,
                                       LoadPlanRuleConfig config) {
        // 无车次但自有候选为空的线路同样需要外协兜底（外协不依赖班次）
        List<Long> needFallbackLines = new ArrayList<>();
        for (Long lineId : allLineIds) {
            List<LoadVehicleCandidate> own = result.get(lineId);
            boolean hasOwnCandidate = own != null && own.stream()
                    .anyMatch(c -> c.getCarrierId() == null
                            && LoadCapacityCalculator.checkVehicleEligibility(c, now, config).isEmpty());
            if (!hasOwnCandidate) {
                needFallbackLines.add(lineId);
            }
        }
        if (needFallbackLines.isEmpty()) {
            return;
        }
        List<Map<String, Object>> pool = queryCarrierCapacity();
        if (pool.isEmpty()) {
            log.info("[FEAT-007] 外协兜底：{}条线路无合格自有车，但运力池为空", needFallbackLines.size());
            return;
        }
        // 司机跨线路去重：一个外协司机同批次只能上一辆车
        Set<Long> usedDriverIds = new HashSet<>();
        int appended = 0;
        for (Long lineId : needFallbackLines) {
            int before = result.getOrDefault(lineId, Collections.emptyList()).size();
            for (Map<String, Object> row : pool) {
                Long truckId = IdConvert.toLong(String.valueOf(row.get("id")));
                Long carrierId = IdConvert.toLong(String.valueOf(row.get("carrierId")));
                Long driverId = pickCarrierDriver(row.get("drivers"), usedDriverIds);
                if (truckId == null || carrierId == null || driverId == null) {
                    continue;
                }
                String truckTypeIdStr = row.get("truckTypeId") == null ? null : String.valueOf(row.get("truckTypeId"));
                TruckTypeDto type = truckTypeIdStr == null ? null : typeMap.get(truckTypeIdStr);
                BigDecimal allowableLoad = toBigDecimal(row.get("allowableLoad"));
                BigDecimal allowableVolume = toBigDecimal(row.get("allowableVolume"));
                LocalDate licenseExpiry = toLocalDate(row.get("licenseExpiry"));
                result.computeIfAbsent(lineId, k -> new ArrayList<>()).add(LoadVehicleCandidate.builder()
                        .tripsId(null)
                        .truckId(truckId)
                        .truckTypeId(IdConvert.toLong(truckTypeIdStr))
                        .driverId(driverId)
                        .transportLineId(lineId)
                        // 即时可派：按规则最短提前量预留，避免被 DEPARTURE_TOO_SOON 直接淘汰
                        .departureTime(now.plusMinutes(leadMinutes(config)))
                        .estimatedTravelMinutes(null)
                        .maxArrivalMinutes(null)
                        .allowableLoad(allowableLoad != null ? allowableLoad
                                : (type == null ? null : type.getAllowableLoad()))
                        .allowableVolume(allowableVolume != null ? allowableVolume
                                : (type == null ? null : type.getAllowableVolume()))
                        .measureLong(type == null ? null : type.getMeasureLong())
                        .measureWidth(type == null ? null : type.getMeasureWidth())
                        .measureHigh(type == null ? null : type.getMeasureHigh())
                        // 外协车无 GPS 终端，不存在离线概念，视为在线
                        .truckStatus(1)
                        // CAP-02 / C14b：外协车无故障档案、司机由承运商派，默认「无故障 + 在岗」
                        .fault(0)
                        .onlineStatus(1)
                        .driverStatus(1)
                        .dutyStatus(1)
                        .occupied(false)
                        .carrierId(carrierId)
                        .carrierName(row.get("carrierName") == null ? null : String.valueOf(row.get("carrierName")))
                        .carrierLicenseExpiry(licenseExpiry)
                        // Q-X40：外协车同样按「换证在途」豁免（外协许可证无提醒来源，不参与）
                        .renewingLicenseTypes(mergeRenewingTypes(renewingTypesByOwner, truckId, driverId))
                        .allowedGoodsTypeIds(typeGoodsTypeIds.get(truckTypeIdStr))
                        .allowedCategories(typeAllowedCategories.get(truckTypeIdStr))
                        .build());
                appended++;
            }
            int added = result.getOrDefault(lineId, Collections.emptyList()).size() - before;
            log.info("[FEAT-007] 线路[{}]无合格自有候选，补外协兜底车 {} 台", lineId, added);
        }
        log.info("[FEAT-007] 外协兜底完成：{}条线路共补{}台外协车", needFallbackLines.size(), appended);
    }

    /**
     * 拉取 base 运力池（已按「合作中 + 许可证未过期」过滤）；异常/空结果降级为空列表。
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> queryCarrierCapacity() {
        try {
            Result r = carrierFeign.capacity(null, null, null);
            Object data = r == null ? null : r.get("data");
            if (data instanceof List) {
                List<Map<String, Object>> rows = new ArrayList<>();
                for (Object o : (List<Object>) data) {
                    if (o instanceof Map) {
                        rows.add((Map<String, Object>) o);
                    }
                }
                return rows;
            }
            log.warn("[FEAT-007] 运力池查询无结果，外协兜底跳过");
            return Collections.emptyList();
        } catch (Exception e) {
            log.warn("[FEAT-007] 运力池查询失败，外协兜底跳过: {}", safeExceptionName(e));
            return Collections.emptyList();
        }
    }

    /**
     * 从运力池行的 drivers 里挑一个未被占用的在职司机；都被占用则返回 null（这辆车本轮不参与）。
     */
    private Long pickCarrierDriver(Object drivers, Set<Long> usedDriverIds) {
        if (!(drivers instanceof List)) {
            return null;
        }
        for (Object o : (List<?>) drivers) {
            if (!(o instanceof Map)) {
                continue;
            }
            Long id = IdConvert.toLong(String.valueOf(((Map<String, Object>) o).get("id")));
            if (id != null && usedDriverIds.add(id)) {
                return id;
            }
        }
        return null;
    }

    /** 规则最短发车提前量（分钟），配置为空时按默认 30，避免外协即时派单被直接淘汰。 */
    private static long leadMinutes(LoadPlanRuleConfig config) {
        return config.getMinDepartureLeadMinutes() == null ? 30L : config.getMinDepartureLeadMinutes();
    }

    private static BigDecimal toBigDecimal(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal) {
            return (BigDecimal) v;
        }
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate toLocalDate(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof LocalDate) {
            return (LocalDate) v;
        }
        try {
            return LocalDate.parse(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 批量查车辆行驶证权威到期日（CMP-02）；异常/空结果降级为空 Map，本轮不做过期禁派。
     */
    private Map<String, TruckLicenseDto> queryTruckLicenses(Set<String> truckIdSet) {
        try {
            List<TruckLicenseDto> list = truckLicenseFeign.listByTruckIds(new ArrayList<>(truckIdSet));
            if (CollectionUtils.isEmpty(list)) {
                return Collections.emptyMap();
            }
            return list.stream()
                    .filter(d -> d != null && StringUtils.isNotBlank(d.getTruckId()))
                    .collect(Collectors.toMap(TruckLicenseDto::getTruckId, d -> d, (a, b) -> a));
        } catch (Exception e) {
            log.warn("[C8] 行驶证查询失败，本次不做过期禁派: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 批量查每车最近一条维保/保险登记的下次到期日（CMP-03③）；异常/空结果降级为空 Map，
     * 本轮不按维保/保险禁派。
     *
     * <p>返回 truckId → (type=1 维保到期日, type=2 保险到期日)；每车每类型只留最新登记的一条。</p>
     */
    private Map<String, Map<Integer, LocalDate>> queryMaintenanceDues(Set<String> truckIdSet) {
        try {
            List<TruckMaintenanceDueDto> list = truckMaintenanceFeign.latestDue(new ArrayList<>(truckIdSet));
            if (CollectionUtils.isEmpty(list)) {
                return Collections.emptyMap();
            }
            Map<String, Map<Integer, LocalDate>> result = new java.util.LinkedHashMap<>();
            for (TruckMaintenanceDueDto dto : list) {
                if (dto == null || StringUtils.isBlank(dto.getTruckId())
                        || dto.getType() == null || dto.getNextDate() == null) {
                    continue;
                }
                result.computeIfAbsent(dto.getTruckId(), k -> new java.util.HashMap<>())
                        .put(dto.getType(), dto.getNextDate());
            }
            return result;
        } catch (Exception e) {
            log.warn("[C8] 维保/保险到期查询失败，本次不按维保/保险禁派: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 批量查司机<b>在岗状态</b>（CAP-02 / C14b，base_truck_driver.duty_status）。
     *
     * <p>返回 key = 司机档案主键 id（与绑定表 user_id 同口径）→ duty_status；
     * 未登记或查询失败的条目不进 Map，引擎按「未登记不拦截」处理。</p>
     */
    private Map<Long, Integer> queryDriverDutyStatus(Set<Long> driverIdSet) {
        try {
            List<String> ids = driverIdSet.stream().map(IdConvert::toStr).collect(Collectors.toList());
            List<TruckDriverDto> list = driverFeign.findAll(ids);
            if (CollectionUtils.isEmpty(list)) {
                return Collections.emptyMap();
            }
            Map<Long, Integer> result = new HashMap<>();
            for (TruckDriverDto d : list) {
                if (d == null || StringUtils.isBlank(d.getId()) || d.getDutyStatus() == null) {
                    continue;
                }
                Long driverId = IdConvert.toLong(d.getId());
                if (driverId != null) {
                    result.put(driverId, d.getDutyStatus());
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("[C8] 司机在岗状态查询失败，本次不按离岗禁派: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 批量查司机驾驶证权威到期日（CMP-02）；异常/空结果降级为空 Map，本轮不做过期禁派。
     */
    private Map<String, TruckDriverLicenseDto> queryDriverLicenses(Set<Long> driverIdSet) {
        try {
            List<String> ids = driverIdSet.stream().map(IdConvert::toStr).collect(Collectors.toList());
            List<TruckDriverLicenseDto> list = driverFeign.listDriverLicense(ids);
            if (CollectionUtils.isEmpty(list)) {
                return Collections.emptyMap();
            }
            return list.stream()
                    .filter(d -> d != null && StringUtils.isNotBlank(d.getUserId()))
                    .collect(Collectors.toMap(TruckDriverLicenseDto::getUserId, d -> d, (a, b) -> a));
        } catch (Exception e) {
            log.warn("[C8] 驾驶证查询失败，本次不做过期禁派: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * Q-X40：批量拉取「换证在途」记录，按归属人（车辆 id / 司机 id）分组证照类型。
     *
     * <p>口径：只认 {@link LicenseTypes} 已登记类型；原到期日边界由引擎判定
     * （超过原到期日未补录 → 回退 EXPIRED）。查询失败降级为空 Map，即维持禁派，不影响装配主流程。</p>
     */
    private Map<Long, Set<String>> loadRenewingLicenseTypes() {
        try {
            List<LicenseReminderDto> renewing = licenseReminderFeign.renewing();
            if (CollectionUtils.isEmpty(renewing)) {
                return Collections.emptyMap();
            }
            Map<Long, Set<String>> result = new HashMap<>();
            for (LicenseReminderDto dto : renewing) {
                if (dto == null || StringUtils.isBlank(dto.getOwnerId())
                        || StringUtils.isBlank(dto.getLicenseType())) {
                    continue;
                }
                String type = dto.getLicenseType().trim();
                if (!KNOWN_LICENSE_TYPES.contains(type)) {
                    continue;
                }
                Long ownerId = IdConvert.toLong(dto.getOwnerId());
                if (ownerId == null) {
                    continue;
                }
                result.computeIfAbsent(ownerId, k -> new HashSet<>()).add(type);
            }
            return result;
        } catch (Exception e) {
            log.warn("[Q-X40] 换证在途查询失败，本次装配按无在途处理（维持禁派）: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /** 合并车辆与司机两个归属人的在途证照类型（任一命中即豁免对应证照）；无则返回 null */
    private Set<String> mergeRenewingTypes(Map<Long, Set<String>> byOwner, Long truckId, Long driverId) {
        Set<String> merged = new HashSet<>();
        if (truckId != null && byOwner.get(truckId) != null) {
            merged.addAll(byOwner.get(truckId));
        }
        if (driverId != null && byOwner.get(driverId) != null) {
            merged.addAll(byOwner.get(driverId));
        }
        return merged.isEmpty() ? null : merged;
    }

    /**
     * 查询 WORK 侧在途占用车辆集合。
     *
     * <p>读不到结果（fallback/异常）时按"全部占用"处理，宁可转人工也不带病自动派车。</p>
     */
    private Set<Long> queryOccupiedTruckIds(List<String> truckIds) {
        List<Long> ids = truckIds.stream().map(IdConvert::toLong).filter(Objects::nonNull).collect(Collectors.toList());
        if (ids.isEmpty()) {
            return Collections.emptySet();
        }
        try {
            Result r = loadPlanFeign.occupiedTrucks(ids);
            Object data = r == null ? null : r.get("data");
            if (!(data instanceof List)) {
                log.warn("[C8] 车辆占用查询无结果，降级为全部占用转人工: truckIds={}", ids);
                return new HashSet<>(ids);
            }
            Set<Long> occupied = new HashSet<>();
            for (Object o : (List<?>) data) {
                if (o instanceof Number) {
                    occupied.add(((Number) o).longValue());
                }
            }
            return occupied;
        } catch (Exception e) {
            log.warn("[C8] 车辆占用查询异常，降级为全部占用转人工: {}", e.getMessage());
            return new HashSet<>(ids);
        }
    }

    /**
     * P2-⑤ 获取并重置本批次 GoodsTypeFeign 降级计数。
     * 由 TaskTripsSchedulingServiceImpl.execute() 结束时调用，汇总到 job 日志。
     */
    public int consumeGoodsTypeDegradedCount() {
        int count = goodsTypeFeignDegraded.get()[0];
        goodsTypeFeignDegraded.get()[0] = 0;
        return count;
    }

    /** 安全提取异常类名作为 Micrometer tag（防止包含特殊字符破坏 tag 值）。 */
    static String safeExceptionName(Exception e) {
        if (e == null || e.getClass() == null) return "unknown";
        String name = e.getClass().getSimpleName();
        return name.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    /**
     * 解析车次发车时间 "HH:mm" → 当日绝对时间；非法返回 null。
     *
     * <p>基准日取注入的业务时钟（默认 Asia/Shanghai，Q-X39；沿革 R-dispatch-0018）：
     * 容器/机器时区不一定是东八区，裸用 {@code LocalDate.now()} 会跟着宿主机走，
     * 跨零点或时区不一致时发车日会算错。</p>
     */
    private LocalDateTime parseDepartureTime(String departureTime) {
        if (StringUtils.isBlank(departureTime)) {
            return null;
        }
        try {
            String[] parts = departureTime.trim().split(":");
            LocalTime time = LocalTime.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
            return LocalDateTime.of(LocalDate.now(bizClock), time);
        } catch (Exception e) {
            return null;
        }
    }
}
