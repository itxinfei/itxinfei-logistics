package com.itxinfei.logistics.service;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanBin;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssue;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.ManagerNettyTraceFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.dispatch.LoadPlanListVO;
import com.itxinfei.logistics.vo.dispatch.LoadPlanPreviewForm;
import com.itxinfei.logistics.vo.dispatch.LoadPlanPreviewVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 配载预览服务（C8《77》§8.9 / §9.1）
 *
 * <p>管理端人工确认入口：聚合选中订单的货量 → 枚举线路下可用车辆资源 → 调 common 规则引擎试算，
 * 输出多车拆分方案与原因码文案，<b>不落库、不改状态</b>；用户确认后由控制器调 WORK confirm。</p>
 *
 * <p>与 {@code itxinfei-logistics-dispatch} 的自动调度装配同口径（硬约束、原因码、GPS 离线判定全部复用
 * common 引擎与动态配置），差异只在本服务额外富化车牌/车型/司机名称供前端展示。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
public class LoadPlanPreviewService {

    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private TransportLineFeign transportLineFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TruckTypeFeign truckTypeFeign;
    @Autowired
    private TruckLicenseFeign truckLicenseFeign;
    @Autowired
    private DriverFeign driverFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private LoadPlanFeign loadPlanFeign;
    @Autowired
    private ManagerNettyTraceFeign nettyTraceFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("jackson2ObjectMapper")
    private ObjectMapper objectMapper;
    @Autowired
    private DynamicConfigService dynamicConfigService;

    /** 线路一次性拉取上限，防超大结果集 */
    private static final int LINE_QUERY_LIMIT = 2000;

    /**
     * 试算配载方案
     */
    public LoadPlanPreviewVO preview(LoadPlanPreviewForm form) {
        LoadPlanPreviewVO vo = new LoadPlanPreviewVO();
        if (form == null || CollectionUtils.isEmpty(form.getOrderIds())) {
            vo.setMeasureComplete(false);
            vo.setFeasible(false);
            vo.setBins(Collections.emptyList());
            vo.setIssues(Collections.singletonList(
                    issue("MISSING_CARGO_MEASURE", null, "请先选择待配载订单", null, null)));
            return vo;
        }

        List<OrderDTO> orders = ManagerRx.list(orderFeign.findByIds(form.getOrderIds()));
        if (CollectionUtils.isEmpty(orders)) {
            vo.setMeasureComplete(false);
            vo.setFeasible(false);
            vo.setBins(Collections.emptyList());
            vo.setIssues(Collections.singletonList(
                    issue("MISSING_CARGO_MEASURE", null, "订单不存在或已变更状态", null, null)));
            return vo;
        }
        Map<String, OrderDTO> orderMap = orders.stream()
                .filter(o -> o != null && StringUtils.isNotBlank(o.getId()))
                .collect(Collectors.toMap(OrderDTO::getId, o -> o, (a, b) -> a));
        vo.setOrderCount(orders.size());

        // 1) 线路定位：优先入参，其次按订单当前机构匹配首条启用线路
        Long lineId = toLong(form.getTransportLineId());
        TransportLineDto line = null;
        if (lineId != null) {
            line = transportLineFeign.fineById(String.valueOf(lineId));
        } else {
            String currentOrgId = orders.get(0).getCurrentAgencyId();
            line = matchLine(currentOrgId);
            if (line != null) {
                lineId = toLong(line.getId());
            }
        }
        if (lineId == null) {
            vo.setPlannedQuantity(0);
            vo.setPlannedWeight(BigDecimal.ZERO);
            vo.setPlannedVolume(BigDecimal.ZERO);
            vo.setMeasureComplete(true);
            vo.setFeasible(false);
            vo.setBins(Collections.emptyList());
            vo.setIssues(Collections.singletonList(issue("NO_TRIP_BINDING", null,
                    "起始网点没有可用线路，请先在「运输线路」维护", null, null)));
            return vo;
        }
        vo.setTransportLineId(lineId);
        vo.setTransportLineName(line.getName());

        // 2) 构建引擎输入（货量缺失项保留，由引擎记 MISSING_CARGO_MEASURE）
        List<LoadCargoItem> items = new ArrayList<>();
        boolean measureComplete = true;
        int plannedQty = 0;
        BigDecimal plannedWeight = BigDecimal.ZERO;
        BigDecimal plannedVolume = BigDecimal.ZERO;
        for (OrderDTO order : orders) {
            OrderCargoDto cargo = order.getOrderCargoDto();
            Integer qty = cargo == null ? 0 : nvl(cargo.getQuantity());
            BigDecimal weight = cargo == null ? BigDecimal.ZERO : nvl(firstPositive(cargo.getTotalWeight(), cargo.getWeight()));
            BigDecimal volume = cargo == null ? BigDecimal.ZERO : nvl(firstPositive(cargo.getTotalVolume(), cargo.getVolume()));
            if (qty <= 0 || weight.signum() <= 0 || volume.signum() <= 0) {
                measureComplete = false;
            }
            plannedQty += qty;
            plannedWeight = plannedWeight.add(weight);
            plannedVolume = plannedVolume.add(volume);
            items.add(LoadCargoItem.builder()
                    .orderId(order.getId())
                    .currentOrgId(toLong(order.getCurrentAgencyId()))
                    .startOrgId(toLong(line.getStartAgencyId()))
                    .endOrgId(toLong(line.getEndAgencyId()))
                    .transportLineId(lineId)
                    .quantity(qty)
                    .weight(weight)
                    .volume(volume)
                    .build());
        }
        vo.setPlannedQuantity(plannedQty);
        vo.setPlannedWeight(plannedWeight);
        vo.setPlannedVolume(plannedVolume);
        vo.setMeasureComplete(measureComplete);

        // 3) 候选车辆装配（含富化名称）
        List<CandidateView> candidates = assembleCandidates(lineId);
        if (candidates.isEmpty()) {
            vo.setFeasible(false);
            vo.setBins(Collections.emptyList());
            vo.setIssues(Collections.singletonList(issue("NO_TRIP_BINDING", null,
                    "线路无可用车次/车辆/司机绑定，需先维护资源", null, null)));
            return vo;
        }

        // 4) 规则引擎试算
        LoadPlanResult result = new LoadPlanEngine().solve(items, candidates.stream()
                .map(CandidateView::getCandidate).collect(Collectors.toList()), resolveRuleConfig(), LocalDateTime.now());
        log.info("[C8] 配载预览: line={}, 订单={}, 候选车={}, 可行={}, 拆分数={}, 异常={}",
                lineId, orders.size(), candidates.size(), result.isFeasible(),
                result.getBins().size(), result.getIssues().size());

        // 5) 组装视图
        vo.setFeasible(result.isFeasible());
        vo.setBins(result.getBins().stream()
                .map(bin -> toBin(bin, candidates, orderMap))
                .collect(Collectors.toList()));
        vo.setIssues(result.getIssues().stream().map(this::toIssue).collect(Collectors.toList()));
        return vo;
    }

    /**
     * 方案分页列表：WORK 只回 id，这里批量补齐线路/车次/车牌/车型/司机/起止机构名称。
     *
     * <p>WORK 出口是 {@code Result{code,msg,data}}，Feign 声明为 Result；data 用 Jackson 转回强类型分页对象。</p>
     */
    public PageResponse<LoadPlanListVO> list(LoadPlanQueryDTO query, Integer page, Integer pageSize) {
        int p = page == null || page < 1 ? 1 : page;
        int ps = pageSize == null || pageSize < 1 ? 10 : pageSize;
        Result result = loadPlanFeign.page(query, p, ps);
        PageResponse<LoadPlanDTO> remote = parsePage(result);
        List<LoadPlanDTO> items = remote == null ? null : remote.getItems();
        if (CollectionUtils.isEmpty(items)) {
            return emptyPage(p, ps, remote);
        }

        // 批量收集 id，逐类一次远程查完，避免逐行 N+1
        Set<Long> lineIds = new LinkedHashSet<>();
        Set<Long> tripsIds = new LinkedHashSet<>();
        Set<Long> truckIds = new LinkedHashSet<>();
        Set<Long> driverIds = new LinkedHashSet<>();
        Set<Long> orgIds = new LinkedHashSet<>();
        for (LoadPlanDTO plan : items) {
            addIfNotNull(lineIds, plan.getTransportLineId());
            addIfNotNull(tripsIds, plan.getTripsId());
            addIfNotNull(truckIds, plan.getTruckId());
            addIfNotNull(driverIds, plan.getDriverId());
            addIfNotNull(orgIds, plan.getStartOrgId());
            addIfNotNull(orgIds, plan.getEndOrgId());
        }

        Map<Long, String> lineNameMap = loadLineNames(lineIds);
        Map<Long, String> tripsNameMap = loadTripsNames(tripsIds);
        Map<String, TruckDto> truckMap = loadTrucks(truckIds);
        Set<String> typeIdSet = truckMap.values().stream().map(TruckDto::getTruckTypeId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TruckTypeDto> typeMap = loadTypes(typeIdSet);
        Map<Long, String> driverNameMap = loadDriverNames(driverIds);
        Map<Long, String> orgNameMap = loadOrgNames(orgIds);

        List<LoadPlanListVO> voList = new ArrayList<>();
        for (LoadPlanDTO plan : items) {
            LoadPlanListVO vo = new LoadPlanListVO();
            vo.setId(plan.getId());
            vo.setPlanNo(plan.getPlanNo());
            vo.setTaskId(plan.getTaskId());
            vo.setClassifyId(plan.getClassifyId());
            vo.setTransportLineName(lineNameMap.get(plan.getTransportLineId()));
            vo.setTripsName(tripsNameMap.get(plan.getTripsId()));
            TruckDto truck = plan.getTruckId() == null ? null : truckMap.get(String.valueOf(plan.getTruckId()));
            if (truck != null) {
                vo.setLicensePlate(truck.getLicensePlate());
                TruckTypeDto type = typeMap.get(truck.getTruckTypeId());
                vo.setTruckTypeName(type == null ? null : type.getName());
            }
            vo.setDriverName(driverNameMap.get(plan.getDriverId()));
            vo.setStartOrgName(orgNameMap.get(plan.getStartOrgId()));
            vo.setEndOrgName(orgNameMap.get(plan.getEndOrgId()));
            vo.setStatus(plan.getStatus());
            vo.setSource(plan.getSource());
            vo.setLoadingStatus(plan.getLoadingStatus());
            vo.setPlannedQuantity(plan.getPlannedQuantity());
            vo.setPlannedWeight(plan.getPlannedWeight());
            vo.setPlannedVolume(plan.getPlannedVolume());
            vo.setLoadedQuantity(plan.getLoadedQuantity());
            vo.setLoadedWeight(plan.getLoadedWeight());
            vo.setLoadedVolume(plan.getLoadedVolume());
            vo.setWeightUtilization(plan.getWeightUtilization());
            vo.setVolumeUtilization(plan.getVolumeUtilization());
            vo.setSealNo(plan.getSealNo());
            vo.setPlanDepartureTime(plan.getPlanDepartureTime() == null ? null : plan.getPlanDepartureTime().toString());
            vo.setFailReason(plan.getFailReason());
            vo.setRemark(plan.getRemark());
            vo.setCreateTime(plan.getCreateTime() == null ? null : plan.getCreateTime().toString());
            voList.add(vo);
        }

        PageResponse<LoadPlanListVO> pageResult = new PageResponse<>();
        pageResult.setPage(p);
        pageResult.setPagesize(ps);
        pageResult.setCounts(remote == null || remote.getCounts() == null ? (long) items.size() : remote.getCounts());
        pageResult.setPages(remote == null || remote.getPages() == null ? 1L : remote.getPages());
        pageResult.setItems(voList);
        return pageResult;
    }

    /**
     * 按运输任务查配载方案（含装车清单），供运输任务详情展示装载率/封签号/扫码进度。
     *
     * <p>WORK 的 {@code GET /load-plan/task/{taskId}} 只回主表实体（无清单），
     * 这里先取方案 id，再调 {@code detail(id)} 补清单；任一步缺失都退回主表字段，
     * 方案不存在（任务尚未配载）返回 null，属正常态，不算错误。</p>
     */
    public LoadPlanDTO getByTask(Long taskId) {
        if (taskId == null) {
            return null;
        }
        Result taskResult = loadPlanFeign.task(taskId);
        Object data = taskResult == null ? null : taskResult.get("data");
        if (!(data instanceof Map)) {
            log.info("[C8] 运输任务[{}]暂无配载方案: {}", taskId,
                    taskResult == null ? "itxinfei-logistics-work 无响应" : taskResult.get("msg"));
            return null;
        }

        Object planIdValue = ((Map<?, ?>) data).get("id");
        if (planIdValue instanceof Number) {
            Long planId = ((Number) planIdValue).longValue();
            Result detailResult = loadPlanFeign.detail(planId);
            Object detailData = detailResult == null ? null : detailResult.get("data");
            if (detailData instanceof Map) {
                try {
                    return objectMapper.convertValue(detailData, LoadPlanDTO.class);
                } catch (Exception e) {
                    log.error("[C8] 配载方案详情解析失败: planId={}", planId, e);
                }
            } else {
                log.warn("[C8] 配载方案详情缺失: planId={}, msg={}", planId,
                        detailResult == null ? "itxinfei-logistics-work 无响应" : detailResult.get("msg"));
            }
        }

        // 兜底：task 返回的主表字段足以展示方案号/装载率/封签号
        try {
            return objectMapper.convertValue(data, LoadPlanDTO.class);
        } catch (Exception e) {
            log.error("[C8] 按任务查配载方案解析失败: taskId={}", taskId, e);
            return null;
        }
    }

    /** 解析 WORK 分页返回；Feign 把 data 反序列化成 LinkedHashMap，这里转回强类型 */
    private PageResponse<LoadPlanDTO> parsePage(Result result) {
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            log.warn("[C8] 配载方案分页无数据: {}", result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
            return null;
        }
        Map<?, ?> map = (Map<?, ?>) data;
        try {
            // WORK 分页返回的是 MyBatis-Plus Page（current/records/size/total/pages），
            // 管理端对外统一 PageResponse（page/pagesize/counts/pages/items），字段名不同，
            // 直接 convertValue 会因未知字段 records/total 解析失败，这里显式搬运。
            Object records = map.containsKey("records") ? map.get("records") : map.get("items");
            List<LoadPlanDTO> items = new ArrayList<>();
            if (records instanceof List<?> rows) {
                for (Object row : rows) {
                    if (row != null) {
                        items.add(objectMapper.convertValue(row, LoadPlanDTO.class));
                    }
                }
            }
            PageResponse<LoadPlanDTO> page = new PageResponse<>();
            page.setItems(items);
            page.setCounts(asLong(map.containsKey("total") ? map.get("total") : map.get("counts")));
            page.setPages(asLong(map.get("pages")));
            page.setPage(asInt(map.containsKey("current") ? map.get("current") : map.get("page")));
            page.setPagesize(asInt(map.containsKey("size") ? map.get("size") : map.get("pagesize")));
            return page;
        } catch (Exception e) {
            log.error("[C8] 配载方案分页数据解析失败", e);
            return null;
        }
    }

    /** 外部值统一走 IdUtils：Number 直取、字符串安全解析，非法返回 null */
    private Long asLong(Object value) {
        return IdUtils.parseOrNull(value);
    }

    private Integer asInt(Object value) {
        Long longValue = asLong(value);
        return longValue == null ? null : longValue.intValue();
    }

    private PageResponse<LoadPlanListVO> emptyPage(int page, int pageSize, PageResponse<?> remote) {
        PageResponse<LoadPlanListVO> pageResult = new PageResponse<>();
        pageResult.setPage(page);
        pageResult.setPagesize(pageSize);
        pageResult.setCounts(remote == null || remote.getCounts() == null ? 0L : remote.getCounts());
        pageResult.setPages(remote == null || remote.getPages() == null ? 0L : remote.getPages());
        pageResult.setItems(Collections.emptyList());
        return pageResult;
    }

    private void addIfNotNull(Set<Long> target, Long value) {
        if (value != null) {
            target.add(value);
        }
    }

    private Map<Long, String> loadLineNames(Set<Long> lineIds) {
        Map<Long, String> map = new HashMap<>();
        if (lineIds.isEmpty()) {
            return map;
        }
        List<TransportLineDto> lines = ManagerRx.list(transportLineFeign.findAll(null, null, null));
        if (!CollectionUtils.isEmpty(lines)) {
            for (TransportLineDto line : lines) {
                if (line != null && line.getId() != null && lineIds.contains(toLong(line.getId()))) {
                    map.put(toLong(line.getId()), line.getName());
                }
            }
        }
        return map;
    }

    private Map<Long, String> loadTripsNames(Set<Long> tripsIds) {
        Map<Long, String> map = new HashMap<>();
        if (tripsIds.isEmpty()) {
            return map;
        }
        List<TransportTripsDto> tripsList = transportTripsFeign.findAll(null, new ArrayList<>(tripsIds).stream()
                .map(String::valueOf).collect(Collectors.toList()));
        if (!CollectionUtils.isEmpty(tripsList)) {
            for (TransportTripsDto trips : tripsList) {
                if (trips != null && StringUtils.isNotBlank(trips.getId())) {
                    map.put(toLong(trips.getId()), trips.getName());
                }
            }
        }
        return map;
    }

    private Map<String, TruckDto> loadTrucks(Set<Long> truckIds) {
        if (truckIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<String> ids = truckIds.stream().map(String::valueOf).collect(Collectors.toList());
        List<TruckDto> trucks = truckFeign.findAll(ids, null);
        if (CollectionUtils.isEmpty(trucks)) {
            return Collections.emptyMap();
        }
        return trucks.stream().filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                .collect(Collectors.toMap(TruckDto::getId, t -> t, (a, b) -> a));
    }

    private Map<String, TruckTypeDto> loadTypes(Set<String> typeIds) {
        if (typeIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<TruckTypeDto> types = truckTypeFeign.findAll(new ArrayList<>(typeIds));
        if (CollectionUtils.isEmpty(types)) {
            return Collections.emptyMap();
        }
        return types.stream().filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                .collect(Collectors.toMap(TruckTypeDto::getId, t -> t, (a, b) -> a));
    }

    private Map<Long, String> loadDriverNames(Set<Long> driverIds) {
        Map<Long, String> map = new HashMap<>();
        if (driverIds.isEmpty()) {
            return map;
        }
        List<UserDTO> users = userFeign.list(new ArrayList<>(driverIds), null, null, null);
        if (!CollectionUtils.isEmpty(users)) {
            for (UserDTO user : users) {
                if (user != null && user.getId() != null) {
                    map.put(user.getId(), user.getName());
                }
            }
        }
        return map;
    }

    private Map<Long, String> loadOrgNames(Set<Long> orgIds) {
        Map<Long, String> map = new HashMap<>();
        if (orgIds.isEmpty()) {
            return map;
        }
        List<OrgDTO> orgs = ManagerRx.list(orgFeign.list(null, new ArrayList<>(orgIds), null, null, null));
        if (!CollectionUtils.isEmpty(orgs)) {
            for (OrgDTO org : orgs) {
                if (org != null && org.getId() != null) {
                    map.put(org.getId(), org.getName());
                }
            }
        }
        return map;
    }

    /**
     * 装配候选车辆并富化展示字段
     */
    private List<CandidateView> assembleCandidates(Long lineId) {
        List<TransportTripsDto> tripsList = transportTripsFeign.findAll(String.valueOf(lineId), null);
        if (CollectionUtils.isEmpty(tripsList)) {
            return Collections.emptyList();
        }
        Map<String, LocalDateTime> departureByTrips = new HashMap<>();
        Map<String, List<TransportTripsTruckDriverDto>> bindingsByTrips = new LinkedHashMap<>();
        for (TransportTripsDto trips : tripsList) {
            if (trips == null || !Integer.valueOf(1).equals(trips.getStatus())) {
                continue;
            }
            LocalDateTime departure = parseDepartureTime(trips.getDepartureTime());
            if (departure == null) {
                log.warn("[C8] 预览跳过发车时间非法的车次[{}]: {}", trips.getId(), trips.getDepartureTime());
                continue;
            }
            List<TransportTripsTruckDriverDto> bindings = transportTripsFeign.findAllTruckDriverTransportTrips(
                    trips.getId(), null, null, null);
            if (CollectionUtils.isEmpty(bindings)) {
                continue;
            }
            bindingsByTrips.put(trips.getId(), bindings);
            departureByTrips.put(trips.getId(), departure);
        }
        if (bindingsByTrips.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> truckIdSet = new LinkedHashSet<>();
        Set<Long> driverIdSet = new LinkedHashSet<>();
        for (List<TransportTripsTruckDriverDto> bindings : bindingsByTrips.values()) {
            for (TransportTripsTruckDriverDto binding : bindings) {
                if (binding == null) {
                    continue;
                }
                if (StringUtils.isNotBlank(binding.getTruckId())) {
                    truckIdSet.add(binding.getTruckId().trim());
                }
                Long driverId = toLong(binding.getUserId());
                if (driverId != null) {
                    driverIdSet.add(driverId);
                }
            }
        }
        if (truckIdSet.isEmpty() || driverIdSet.isEmpty()) {
            return Collections.emptyList();
        }

        List<TruckDto> trucks = truckFeign.findAll(new ArrayList<>(truckIdSet), null);
        if (CollectionUtils.isEmpty(trucks)) {
            return Collections.emptyList();
        }
        Map<String, TruckDto> truckMap = trucks.stream()
                .filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                .collect(Collectors.toMap(TruckDto::getId, t -> t, (a, b) -> a));

        Set<String> typeIdSet = trucks.stream().map(TruckDto::getTruckTypeId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TruckTypeDto> typeMap = new HashMap<>();
        if (!typeIdSet.isEmpty()) {
            List<TruckTypeDto> types = truckTypeFeign.findAll(new ArrayList<>(typeIdSet));
            if (!CollectionUtils.isEmpty(types)) {
                typeMap = types.stream().filter(t -> t != null && StringUtils.isNotBlank(t.getId()))
                        .collect(Collectors.toMap(TruckTypeDto::getId, t -> t, (a, b) -> a));
            }
        }

        List<UserDTO> users = userFeign.list(new ArrayList<>(driverIdSet), null, null, null);
        Map<Long, String> driverNameMap = new HashMap<>();
        Map<Long, Boolean> driverStatusMap = new HashMap<>();
        if (!CollectionUtils.isEmpty(users)) {
            for (UserDTO user : users) {
                if (user == null || user.getId() == null) {
                    continue;
                }
                driverNameMap.put(user.getId(), user.getName());
                driverStatusMap.put(user.getId(), Boolean.TRUE.equals(user.getStatus()));
            }
        }

        Set<Long> occupiedTruckIds = queryOccupiedTruckIds(new ArrayList<>(truckIdSet));
        Set<String> onlineTruckIds = onlineTruckIds(truckIdSet);

        // CAP-02 / C14b：司机「在岗状态」走 base_truck_driver.duty_status（档案维度），
        // 预览与正式配载必须同一口径，否则会出现「预览能派、实际被剔除」的两套标准。
        Map<Long, Integer> driverDutyMap = queryDriverDutyStatus(driverIdSet);

        // CMP-02 过期禁派：批量取车辆/司机证照权威到期日（读失败降级为空，不拦截本轮预览）
        Map<String, TruckLicenseDto> truckLicenseMap = queryTruckLicenses(truckIdSet);
        Map<String, TruckDriverLicenseDto> driverLicenseMap = queryDriverLicenses(driverIdSet);

        List<CandidateView> views = new ArrayList<>();
        for (Map.Entry<String, List<TransportTripsTruckDriverDto>> entry : bindingsByTrips.entrySet()) {
            String tripsId = entry.getKey();
            for (TransportTripsTruckDriverDto binding : entry.getValue()) {
                Long truckId = toLong(binding.getTruckId());
                Long driverId = toLong(binding.getUserId());
                TruckDto truck = truckId == null ? null : truckMap.get(binding.getTruckId().trim());
                if (truckId == null || driverId == null || truck == null) {
                    continue;
                }
                TruckTypeDto type = typeMap.get(truck.getTruckTypeId());
                BigDecimal allowableLoad = firstPositive(truck.getAllowableLoad(),
                        type == null ? null : type.getAllowableLoad());
                BigDecimal allowableVolume = firstPositive(truck.getAllowableVolume(),
                        type == null ? null : type.getAllowableVolume());
                TruckLicenseDto vehicleLicense = truckLicenseMap.get(binding.getTruckId().trim());
                TruckDriverLicenseDto driverLicense =
                        driverLicenseMap.get(String.valueOf(driverId));

                LoadVehicleCandidate candidate = LoadVehicleCandidate.builder()
                        .tripsId(toLong(tripsId))
                        .truckId(truckId)
                        .truckTypeId(toLong(truck.getTruckTypeId()))
                        .driverId(driverId)
                        .transportLineId(lineId)
                        .departureTime(departureByTrips.get(tripsId))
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
                        // CAP-02 / C14b：在岗状态透传（duty_status=0 → 预览同样判禁派）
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
                        .build();
                views.add(new CandidateView(candidate, truck.getLicensePlate(),
                        type == null ? null : type.getName(), driverNameMap.get(driverId)));
            }
        }
        return views;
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
     * 批量查司机驾驶证权威到期日（CMP-02）；异常/空结果降级为空 Map，本轮不做过期禁派。
     */
    private Map<String, TruckDriverLicenseDto> queryDriverLicenses(Set<Long> driverIdSet) {
        try {
            List<String> ids = driverIdSet.stream().map(String::valueOf).collect(Collectors.toList());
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
     * 批量查司机<b>在岗状态</b>（CAP-02 / C14b，base_truck_driver.duty_status）。
     *
     * <p>返回 key = 司机档案主键 id（与绑定表 user_id 同口径）→ duty_status；
     * 未登记或查询失败的条目不进 Map，引擎按「未登记不拦截」处理。</p>
     */
    private Map<Long, Integer> queryDriverDutyStatus(Set<Long> driverIdSet) {
        try {
            List<String> ids = driverIdSet.stream().map(String::valueOf).collect(Collectors.toList());
            List<TruckDriverDto> list = driverFeign.findAll(ids);
            if (CollectionUtils.isEmpty(list)) {
                return Collections.emptyMap();
            }
            Map<Long, Integer> result = new HashMap<>();
            for (TruckDriverDto d : list) {
                if (d == null || StringUtils.isBlank(d.getId()) || d.getDutyStatus() == null) {
                    continue;
                }
                Long driverId = toLong(d.getId());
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

    private LoadPlanPreviewVO.Bin toBin(LoadPlanBin bin, List<CandidateView> candidates, Map<String, OrderDTO> orderMap) {
        LoadVehicleCandidate vehicle = bin.getVehicle();
        CandidateView view = candidates.stream()
                .filter(c -> Objects.equals(c.getCandidate().getTruckId(), vehicle.getTruckId()))
                .findFirst().orElse(null);

        LoadPlanPreviewVO.Bin voBin = new LoadPlanPreviewVO.Bin();
        voBin.setTripsId(vehicle.getTripsId());
        voBin.setTruckId(vehicle.getTruckId());
        voBin.setTruckTypeId(vehicle.getTruckTypeId());
        voBin.setDriverId(vehicle.getDriverId());
        voBin.setDepartureTime(vehicle.getDepartureTime());
        voBin.setAllowableLoad(vehicle.getAllowableLoad());
        voBin.setAllowableVolume(vehicle.getAllowableVolume());
        voBin.setMeasureLong(vehicle.getMeasureLong());
        voBin.setMeasureWidth(vehicle.getMeasureWidth());
        voBin.setMeasureHigh(vehicle.getMeasureHigh());
        voBin.setOnlineStatus(vehicle.getOnlineStatus());
        voBin.setOccupied(vehicle.getOccupied());
        if (view != null) {
            voBin.setLicensePlate(view.getLicensePlate());
            voBin.setTruckTypeName(view.getTruckTypeName());
            voBin.setDriverName(view.getDriverName());
        }
        voBin.setQuantity(bin.getPlannedQuantity());
        voBin.setWeight(bin.getPlannedWeight());
        voBin.setVolume(bin.getPlannedVolume());
        voBin.setWeightUtilization(bin.getWeightUtilization());
        voBin.setVolumeUtilization(bin.getVolumeUtilization());

        List<LoadPlanPreviewVO.Item> items = new ArrayList<>();
        if (bin.getOrders() != null) {
            for (LoadCargoItem item : bin.getOrders()) {
                LoadPlanPreviewVO.Item voItem = new LoadPlanPreviewVO.Item();
                voItem.setOrderId(item.getOrderId());
                voItem.setQuantity(item.getQuantity());
                voItem.setWeight(item.getWeight());
                voItem.setVolume(item.getVolume());
                OrderDTO order = item.getOrderId() == null ? null : orderMap.get(item.getOrderId());
                if (order != null) {
                    voItem.setSenderName(order.getSenderName());
                    voItem.setReceiverName(order.getReceiverName());
                }
                items.add(voItem);
            }
        }
        voBin.setOrders(items);
        return voBin;
    }

    private LoadPlanPreviewVO.Issue toIssue(LoadPlanIssue source) {
        return issue(source.getType().name(), source.getType().getGuidance(), source.getMessage(),
                source.getOrderId(), source.getTruckId());
    }

    private LoadPlanPreviewVO.Issue issue(String typeName, String guidance, String message,
                                          String orderId, Long truckId) {
        LoadPlanPreviewVO.Issue voIssue = new LoadPlanPreviewVO.Issue();
        voIssue.setTypeName(typeName);
        voIssue.setGuidance(guidance);
        voIssue.setMessage(message);
        voIssue.setOrderId(orderId);
        voIssue.setTruckId(truckId);
        return voIssue;
    }

    /**
     * 查询 WORK 侧在途占用车辆；读不到结果时按"全部占用"处理，宁可转人工也不推荐在途车
     */
    private Set<Long> queryOccupiedTruckIds(List<String> truckIds) {
        List<Long> ids = truckIds.stream().map(this::toLong).filter(Objects::nonNull).collect(Collectors.toList());
        if (ids.isEmpty()) {
            return Collections.emptySet();
        }
        try {
            Result r = loadPlanFeign.occupiedTrucks(ids);
            Object data = r == null ? null : r.get("data");
            if (!(data instanceof List)) {
                log.warn("[C8] 预览占用查询无结果，降级为全部占用: truckIds={}", ids);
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
            log.warn("[C8] 预览占用查询异常，降级为全部占用: {}", e.getMessage());
            return new HashSet<>(ids);
        }
    }

    /**
     * GPS 在线判定：无心跳记录保守放行，查询异常降级不过滤（不阻断预览）
     */
    private Set<String> onlineTruckIds(Set<String> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Collections.emptySet();
        }
        try {
            Result r = nettyTraceFeign.latestAll("1");
            if (r == null || !(r.get("data") instanceof List)) {
                return truckIds;
            }
            int offlineMinutes = dynamicConfigService.getInt("gps.offline.timeout.minutes", 30);
            LocalDateTime deadline = LocalDateTime.now().minusMinutes(offlineMinutes);
            Set<String> online = new HashSet<>();
            for (Object rowObj : (List<?>) r.get("data")) {
                if (!(rowObj instanceof Map)) {
                    continue;
                }
                Map<?, ?> row = (Map<?, ?>) rowObj;
                String businessId = String.valueOf(row.get("businessId"));
                if (!truckIds.contains(businessId)) {
                    continue;
                }
                Object reportTime = row.get("reportTime");
                if (reportTime == null) {
                    online.add(businessId);
                    continue;
                }
                try {
                    String text = String.valueOf(reportTime).replace(" ", "T");
                    if (text.length() > 29) {
                        text = text.substring(0, 29);
                    }
                    if (LocalDateTime.parse(text).isAfter(deadline)) {
                        online.add(businessId);
                    }
                } catch (Exception e) {
                    online.add(businessId);
                }
            }
            return online;
        } catch (Exception e) {
            log.warn("[C8] 预览在线状态查询异常，降级为不过滤: {}", e.getMessage());
            return truckIds;
        }
    }

    /**
     * 按起始机构匹配首条启用线路
     */
    private TransportLineDto matchLine(String startOrgId) {
        if (StringUtils.isBlank(startOrgId)) {
            return null;
        }
        List<TransportLineDto> lines = ManagerRx.list(transportLineFeign.findAll(null, null, null));
        if (CollectionUtils.isEmpty(lines)) {
            return null;
        }
        return lines.stream()
                .filter(line -> line != null && line.getStatus() != null && line.getStatus() == 1)
                .filter(line -> Objects.equals(line.getStartAgencyId(), startOrgId.trim()))
                .findFirst().orElse(null);
    }

    /**
     * 读取《77》§5.2 动态配置（与 dispatch 同 key、同默认值）
     */
    private LoadPlanRuleConfig resolveRuleConfig() {
        return LoadPlanRuleConfig.builder()
                .weightSafetyFactor(parseDecimal(dynamicConfigService.get("dispatch.load.weight-safety-factor", "0.98")))
                .volumeFillFactor(parseDecimal(dynamicConfigService.get("dispatch.load.volume-fill-factor", "0.85")))
                .fullThresholdPercent(dynamicConfigService.getInt("dispatch.load.full-threshold-percent", 90))
                .minDepartureLeadMinutes(dynamicConfigService.getInt("dispatch.load.min-departure-lead-minutes", 30))
                .autoConfirm(dynamicConfigService.getBoolean("dispatch.load.auto-confirm", true))
                .build();
    }

    private BigDecimal parseDecimal(String value) {
        try {
            return new BigDecimal(value.trim());
        } catch (Exception e) {
            return new BigDecimal("0.98");
        }
    }

    private LocalDateTime parseDepartureTime(String departureTime) {
        if (StringUtils.isBlank(departureTime)) {
            return null;
        }
        try {
            String[] parts = departureTime.trim().split(":");
            return LocalDateTime.of(LocalDate.now(),
                    LocalTime.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
        } catch (Exception e) {
            return null;
        }
    }

    private BigDecimal firstPositive(BigDecimal... values) {
        if (values == null) {
            return null;
        }
        for (BigDecimal value : values) {
            if (value != null && value.signum() > 0) {
                return value;
            }
        }
        return null;
    }

    private BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private Integer nvl(Integer value) {
        return value == null ? 0 : value;
    }

    /** 外部串统一走 IdUtils：非法返回 null，避免 NFE 落 500 */
    private Long toLong(String value) {
        return IdUtils.parseOrNull(value);
    }

    /**
     * 候选车辆 + 展示富化字段
     */
    private static final class CandidateView {

        private final LoadVehicleCandidate candidate;
        private final String licensePlate;
        private final String truckTypeName;
        private final String driverName;

        CandidateView(LoadVehicleCandidate candidate, String licensePlate, String truckTypeName, String driverName) {
            this.candidate = candidate;
            this.licensePlate = licensePlate;
            this.truckTypeName = truckTypeName;
            this.driverName = driverName;
        }

        LoadVehicleCandidate getCandidate() {
            return candidate;
        }

        String getLicensePlate() {
            return licensePlate;
        }

        String getTruckTypeName() {
            return truckTypeName;
        }

        String getDriverName() {
            return driverName;
        }
    }
}
