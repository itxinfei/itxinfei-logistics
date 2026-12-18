package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.BatchReplayQuery;
import com.itxinfei.logistics.client.WorkTaskTransportClient;
import com.itxinfei.logistics.common.security.DataScopeGuard;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.enums.BusinessType;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.security.TraceOwnershipQuery;
import com.itxinfei.logistics.service.ILocationRecordService;
import com.itxinfei.logistics.utils.CoordTransform;
import com.itxinfei.logistics.common.utils.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GPS轨迹查询接口
 *
 * <p>基于落库的 {@link LocationRecord}（iot_truck_location 表）提供：
 * 轨迹回放、最近位置、批量最新位置、按运输任务批量查询、分页能力，供管理端车辆轨迹监控、
 * 客户小程序订单轨迹使用。查询出口统一归一坐标口径（2026-10-17 拍板）：
 * {@code lng/lat} 恒为 WGS84（移动三端自行 wgs84→gcj02 渲染），
 * {@code bd09Lng/bd09Lat} 恒为 BD09（管理端百度地图直渲染，前端不做转换，BDS-01）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/trace")
@Tag(name = "车辆轨迹查询")
public class GpsTraceController {

    /** 单次按运输任务批量查询的上限 */
    private static final int MAX_TASK_QUERY_SIZE = 50;

    /** 多车批量回放：一次最多车辆数（再多浏览器画不动，直接拒绝让调用方缩范围） */
    private static final int MAX_BATCH_REPLAY_VEHICLES = 20;

    /** 多车批量回放：每车缺省点数 */
    private static final int DEFAULT_BATCH_REPLAY_POINTS = 500;

    /** 多车批量回放：每车点数硬上限 */
    private static final int MAX_BATCH_REPLAY_POINTS = 2000;

    @Autowired
    private ILocationRecordService locationRecordService;

    /** 司机本人车辆集合（C4 Step 2.1 轨迹归属；work 不可用时返回空集合，按拒绝处理） */
    @Autowired
    private WorkTaskTransportClient workTaskTransportClient;

    /** 任务归属链只读查询（任务→运单→订单.member_id，同库跨模块只读） */
    @Autowired
    private TraceOwnershipQuery traceOwnershipQuery;

    /**
     * 轨迹回放：按业务ID（车辆/快递员）+ 类型查询完整轨迹（按上报时间升序）
     *
     * @param businessId 业务ID（车辆ID或快递员ID）
     * @param type       类型别名 truck/courier（可选）
     * @return 轨迹点列表
     */
    @Operation(summary = "轨迹回放")
    @GetMapping("/replay")
    public Result replay(@RequestParam("businessId") String businessId,
                         @RequestParam(value = "type", required = false) String type) {
        Long businessIdValue = IdConverter.toLong(businessId);
        if (businessIdValue == null) {
            return Result.error(400, "businessId不能为空且必须为数字");
        }
        Integer businessType = BusinessType.codeOfAlias(type);
        Result denied = checkBusinessOwnership(businessType, businessIdValue);
        if (denied != null) {
            return denied;
        }
        LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(LocationRecord::getBusinessId, businessIdValue);
        if (businessType != null) {
            wrapper.eq(LocationRecord::getBusinessType, businessType);
        }
        // 按上报时间升序，还原行驶轨迹
        wrapper.orderByAsc(LocationRecord::getReportTime);
        List<LocationRecord> records = locationRecordService.list(wrapper);
        fillDisplayCoords(records);
        return Result.ok().put("data", records);
    }

    /**
     * 多车批量轨迹回放（《79》卡 H-7 / MON-01）
     *
     * <p>按"时间段 + 车辆集合"一次取多辆车的轨迹，返回 {@code businessId → 轨迹点列表}
     * （点按上报时间升序，坐标已归一：lng/lat=WGS84、bd09Lng/bd09Lat=BD09）。</p>
     *
     * <p><b>为什么要夹紧上限</b>：一次拉 50 台车 8 小时轨迹是几十万点，浏览器画不动、
     * 服务端内存也会被撑爆。所以车辆数、每车点数都由服务端强制封顶，
     * 超出直接拒绝（而不是悄悄截断）——让调用方知道"你查得太宽了，请缩小时间范围"。</p>
     *
     * @param query 车辆集合 + 时间段 + 每车点数
     * @return businessId → 轨迹点列表
     */
    @Operation(summary = "多车批量轨迹回放")
    @PostMapping("/batchReplay")
    public Result batchReplay(@RequestBody BatchReplayQuery query) {
        if (query == null || query.getBusinessIds() == null || query.getBusinessIds().isEmpty()) {
            return Result.error(400, "车辆ID集合不能为空");
        }
        if (query.getBusinessIds().size() > MAX_BATCH_REPLAY_VEHICLES) {
            return Result.error(400, "一次最多回放 " + MAX_BATCH_REPLAY_VEHICLES + " 辆车，请缩小车辆范围");
        }
        if (query.getStartTime() != null && query.getEndTime() != null
                && query.getStartTime().isAfter(query.getEndTime())) {
            return Result.error(400, "时间段起点不能晚于终点");
        }
        int pointsPerVehicle = query.getPointsPerVehicle() == null ? DEFAULT_BATCH_REPLAY_POINTS
                : Math.max(1, Math.min(query.getPointsPerVehicle(), MAX_BATCH_REPLAY_POINTS));
        Integer businessType = BusinessType.codeOfAlias(query.getType());
        if (businessType == null) {
            // 缺省按车辆：管理端批量回放的主场景是车辆
            businessType = BusinessType.TRUCK.getCode();
        }
        Result denied = checkBatchOwnership(businessType, query.getBusinessIds());
        if (denied != null) {
            return denied;
        }

        Map<String, List<LocationRecord>> data = new LinkedHashMap<>();
        for (Long businessId : query.getBusinessIds()) {
            if (businessId == null) {
                continue;
            }
            LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(LocationRecord::getBusinessId, businessId)
                    .eq(LocationRecord::getBusinessType, businessType);
            if (query.getStartTime() != null) {
                wrapper.ge(LocationRecord::getReportTime, query.getStartTime());
            }
            if (query.getEndTime() != null) {
                wrapper.le(LocationRecord::getReportTime, query.getEndTime());
            }
            wrapper.orderByAsc(LocationRecord::getReportTime);
            // 逐车 limit：SQL 侧截断，避免把单车全天轨迹全量搬进内存
            wrapper.last("limit " + pointsPerVehicle);
            List<LocationRecord> records = locationRecordService.list(wrapper);
            fillDisplayCoords(records);
            // 每辆车都给一个 key（空轨迹也给空数组），前端图例不会因缺 key 而漏车
            data.put(String.valueOf(businessId), records);
        }
        return Result.ok().put("data", data);
    }

    /**
     * 最近位置：按业务ID + 类型查询最新一条位置
     *
     * @param businessId 业务ID
     * @param type       类型别名（可选）
     * @return 最新位置记录
     */
    @Operation(summary = "最近位置")
    @GetMapping("/latest")
    public Result latest(@RequestParam("businessId") String businessId,
                         @RequestParam(value = "type", required = false) String type) {
        Long businessIdValue = IdConverter.toLong(businessId);
        if (businessIdValue == null) {
            return Result.error(400, "businessId不能为空且必须为数字");
        }
        Integer businessType = BusinessType.codeOfAlias(type);
        Result denied = checkBusinessOwnership(businessType, businessIdValue);
        if (denied != null) {
            return denied;
        }
        LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(LocationRecord::getBusinessId, businessIdValue);
        if (businessType != null) {
            wrapper.eq(LocationRecord::getBusinessType, businessType);
        }
        wrapper.orderByDesc(LocationRecord::getReportTime);
        wrapper.last("limit 1");
        LocationRecord record = locationRecordService.getOne(wrapper);
        if (record != null) {
            fillDisplayCoords(Collections.singletonList(record));
        }
        return Result.ok().put("data", record);
    }

    /**
     * 批量最新位置：每个业务对象（车辆/快递员）只取最新一条（供管理端在途监控轮询）
     *
     * @param type         类型别名 truck/courier（可选，缺省查全部）
     * @param licensePlate 车牌号模糊过滤（可选）
     * @return 最新位置记录列表
     */
    @Operation(summary = "批量最新位置")
    @GetMapping("/latestAll")
    public Result latestAll(@RequestParam(value = "type", required = false) String type,
                            @RequestParam(value = "licensePlate", required = false) String licensePlate) {
        // 无 businessId 可判归属（一次拉全量最新位置），移动端从严拒绝，仅管理端可用
        if (!DataScopeGuard.isAdmin()) {
            return DataScopeGuard.deny("只能按业务ID查询本人轨迹");
        }
        Integer businessType = BusinessType.codeOfAlias(type);
        String plate = StringUtils.isBlank(licensePlate) ? null : licensePlate.trim();
        List<LocationRecord> records = locationRecordService.selectLatestPerBusiness(businessType, plate);
        // 同车同秒重复上报会命中多行，按 businessId#businessType 去重各保一条
        Map<String, LocationRecord> unique = new LinkedHashMap<>();
        for (LocationRecord record : records) {
            unique.putIfAbsent(record.getBusinessId() + "#" + record.getBusinessType(), record);
        }
        List<LocationRecord> data = new ArrayList<>(unique.values());
        fillDisplayCoords(data);
        return Result.ok().put("data", data);
    }

    /**
     * 按运输任务ID批量查询轨迹（供客户小程序“我的订单→轨迹”使用）。
     *
     * <p>一个订单可能跨多个运输任务区段，用 transport_task_id IN(...) 一次取回，
     * 按任务、上报时间升序。</p>
     *
     * @param taskIds 运输任务ID列表，去空去重后最多 50 个
     * @return 轨迹点列表（可能为空，但不会报错）
     */
    @Operation(summary = "按运输任务批量查轨迹")
    @GetMapping("/byTasks")
    public Result byTasks(@RequestParam("taskIds") List<String> taskIds) {
        List<Long> ids = IdConverter.toLongList(taskIds);
        if (ids == null) {
            return Result.error(400, "taskIds不能为空");
        }
        // 去重（toLongList 已剔除非法值）
        List<Long> distinctIds = ids.stream().distinct().collect(java.util.stream.Collectors.toList());
        if (distinctIds.isEmpty()) {
            return Result.error(400, "taskIds不能为空");
        }
        if (distinctIds.size() > MAX_TASK_QUERY_SIZE) {
            return Result.error(400, "单次最多查询50个运输任务");
        }
        Result denied = checkTaskOwnership(distinctIds);
        if (denied != null) {
            return denied;
        }
        LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(LocationRecord::getTransportTaskId, distinctIds);
        wrapper.orderByAsc(LocationRecord::getTransportTaskId);
        wrapper.orderByAsc(LocationRecord::getReportTime);
        List<LocationRecord> records = locationRecordService.list(wrapper);
        // 出口归一（与 page/latest/replay 同口径）：lng/lat 恒 WGS84、bd09Lng/bd09Lat 恒 BD09，
        // 历史 BD09 落库行（coord_system=3）不归一会在移动端地图偏移
        fillDisplayCoords(records);
        return Result.ok().put("data", records);
    }

    /**
     * 分页查询：按业务ID/类型/运输任务/车牌号筛选
     *
     * @param params page、pageSize、businessId、type、transportTaskId、licensePlate
     * @return 分页结果
     */
    @Operation(summary = "轨迹分页查询")
    @PostMapping("/page")
    public Result page(@RequestBody Map<String, Object> params) {
        // 分页参数防御性解析：非法或越界时返回 400，避免 500
        int pageNum;
        int pageSize;
        try {
            pageNum = params.get("page") == null ? 1 : Integer.parseInt(params.get("page").toString());
            pageSize = params.get("pageSize") == null ? 10 : Integer.parseInt(params.get("pageSize").toString());
        } catch (NumberFormatException e) {
            log.warn("[轨迹查询] 分页参数非法: {}", params);
            return Result.error(400, "分页参数必须为数字");
        }
        if (pageNum < 1 || pageSize < 1 || pageSize > 200) {
            log.warn("[轨迹查询] 分页参数越界: page={}, pageSize={}", pageNum, pageSize);
            return Result.error(400, "分页参数越界：page>=1，1<=pageSize<=200");
        }

        LambdaQueryWrapper<LocationRecord> wrapper = new LambdaQueryWrapper<>();
        Long businessId = IdConverter.toLong(asString(params.get("businessId")));
        if (businessId != null) {
            wrapper.eq(LocationRecord::getBusinessId, businessId);
        }
        Integer businessType = BusinessType.codeOfAlias(asString(params.get("type")));
        if (businessType != null) {
            wrapper.eq(LocationRecord::getBusinessType, businessType);
        }
        Long transportTaskId = IdConverter.toLong(asString(params.get("transportTaskId")));
        if (transportTaskId != null) {
            wrapper.eq(LocationRecord::getTransportTaskId, transportTaskId);
        }
        // 归属门控：给了 businessId 按业务对象判；只给任务ID按任务归属判；两者都不给（全量分页）仅管理端
        Result denied;
        if (businessId != null) {
            denied = checkBusinessOwnership(businessType, businessId);
        } else if (transportTaskId != null) {
            denied = checkTaskOwnership(Collections.singletonList(transportTaskId));
        } else {
            denied = DataScopeGuard.isAdmin() ? null : DataScopeGuard.deny("请指定业务ID或运输任务ID后再查询");
        }
        if (denied != null) {
            return denied;
        }
        String licensePlate = asString(params.get("licensePlate"));
        if (StringUtils.isNotBlank(licensePlate)) {
            wrapper.like(LocationRecord::getLicensePlate, licensePlate);
        }
        wrapper.orderByDesc(LocationRecord::getCreateTime);

        IPage<LocationRecord> page = locationRecordService.page(new Page<>(PageQuery.normalizePage(pageNum, pageSize), PageQuery.normalizeSize(pageNum, pageSize)), wrapper);
        // 出口归一与 replay/latest/latestAll/byTasks 同口径：lng/lat 恒 WGS84、bd09Lng/bd09Lat 恒 BD09
        fillDisplayCoords(page.getRecords());
        Map<String, Object> data = new HashMap<>();
        data.put("items", page.getRecords());
        data.put("total", page.getTotal());
        data.put("pages", page.getPages());
        data.put("page", pageNum);
        data.put("pageSize", pageSize);
        return Result.ok().put("data", data);
    }

    /**
     * 判定单个业务对象（车辆/快递员）的轨迹是不是当前登录用户本人的（C4 Step 2.1）。
     *
     * <p>管理端放行；司机只能查自己名下作业单对应车辆；快递员只能查本人（businessId==userid）；
     * 客户及其他角色一律拒绝——客户要看轨迹走「按订单任务」口径（见 {@link #checkTaskOwnership}），
     * 直接按 businessId 拉全量轨迹等于绕开订单归属。</p>
     *
     * @param businessType 数字码（1车 2快递员），可为 null（调用方未指定类型）
     * @param businessId   业务ID
     * @return 放行返回 null；拒绝返回 code=403
     */
    private Result checkBusinessOwnership(Integer businessType, Long businessId) {
        if (DataScopeGuard.isAdmin()) {
            return null;
        }
        if (DataScopeGuard.hasRole(DataScopeGuard.DRIVER)) {
            if (businessType != null && businessType != BusinessType.TRUCK.getCode()) {
                return DataScopeGuard.deny("司机只能查询车辆轨迹");
            }
            Set<Long> ownTrucks = new HashSet<>(workTaskTransportClient.fetchDriverTruckIds(currentUserIdValue()));
            return DataScopeGuard.allowOr(ownTrucks.contains(businessId), "只能查询本人车辆的轨迹");
        }
        if (DataScopeGuard.hasRole(DataScopeGuard.COURIER)) {
            if (businessType != null && businessType != BusinessType.COURIER.getCode()) {
                return DataScopeGuard.deny("快递员只能查询本人位置轨迹");
            }
            String userId = DataScopeGuard.currentUserId();
            return DataScopeGuard.allowOr(String.valueOf(businessId).equals(userId), "只能查询本人位置轨迹");
        }
        return DataScopeGuard.deny("当前角色不能按业务ID查询轨迹，请改按订单查看");
    }

    /**
     * 批量回放逐车判归属：任何一辆不属于自己的车都整单拒绝。
     */
    private Result checkBatchOwnership(Integer businessType, List<Long> businessIds) {
        for (Long businessId : businessIds) {
            if (businessId == null) {
                continue;
            }
            Result denied = checkBusinessOwnership(businessType, businessId);
            if (denied != null) {
                return denied;
            }
        }
        return null;
    }

    /**
     * 判定运输任务集合是否全部归属当前登录用户（C4 Step 2.1）。
     *
     * <p>管理端放行；司机按「任务上的 truck_id ∈ 本人车辆集合」；客户按「任务→运单→订单.member_id
     * == 当前登录用户的 member_id」（与 web-customer 的 MemberIdentityResolver 同口径）；
     * 任务在归属链里查不到（未挂运单、解析失败等）从严拒绝。快递员不提供按任务查轨迹。</p>
     *
     * @param taskIds 运输任务ID集合（非空）
     * @return 放行返回 null；拒绝返回 code=403
     */
    private Result checkTaskOwnership(List<Long> taskIds) {
        if (DataScopeGuard.isAdmin()) {
            return null;
        }
        // C4 Step 3：HTTP 请求线程网关注入了租户头，ThreadLocal 只服务 MQ/定时任务；
        // 归属链查询必须带租户，否则跨租户会查到别人的任务或恒查空。
        Long tenantId = com.itxinfei.logistics.common.context.TenantResolver.getTenantId();
        Long userId = currentUserIdValue();
        List<TraceOwnershipQuery.TaskOwner> owners =
                traceOwnershipQuery.listTaskOwners(tenantId, taskIds);
        if (owners.size() < taskIds.size()) {
            // 有任务查不到归属链（不存在/未挂运单/查询失败）：判不了就不放行
            return DataScopeGuard.deny("存在无法确认归属的运输任务");
        }
        if (DataScopeGuard.hasRole(DataScopeGuard.DRIVER)) {
            Set<Long> ownTrucks = new HashSet<>(workTaskTransportClient.fetchDriverTruckIds(userId));
            boolean allMine = owners.stream().allMatch(o -> ownTrucks.contains(o.truckId()));
            return DataScopeGuard.allowOr(allMine, "只能查询本人车辆的轨迹");
        }
        if (DataScopeGuard.hasRole(DataScopeGuard.CUSTOMER)) {
            Long memberId = traceOwnershipQuery.resolveMemberId(tenantId, userId);
            boolean allMine = memberId != null && owners.stream()
                    .allMatch(o -> memberId.equals(o.memberId()));
            return DataScopeGuard.allowOr(allMine, "只能查询本人订单的轨迹");
        }
        return DataScopeGuard.deny("当前角色不能按运输任务查询轨迹");
    }

    /** 当前登录用户ID（数字）；取不到返回 null（后续判定自然从严拒绝） */
    private Long currentUserIdValue() {
        String userId = DataScopeGuard.currentUserId();
        if (userId == null || userId.trim().isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            log.warn("[轨迹归属] userid 头非法: {}", userId);
            return null;
        }
    }

    /**
     * 把分页参数对象安全转成去空白字符串，null 或空白返回 null
     */
    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString();
        return StringUtils.isBlank(text) ? null : text.trim();
    }

    /**
     * 查询出参坐标归一化（不落库，按行标 coordSystem 分支）：
     * <ul>
     *   <li>{@code lng/lat} 恒为 <b>WGS84</b>：历史 BD09/GCJ02 行反解归一，移动三端
     *       拿到后做 wgs84→gcj02 渲染才正确（2026-10-17 存库口径统一 WGS84 配套）；</li>
     *   <li>{@code bd09Lng/bd09Lat} 恒为 <b>BD09</b>：管理端百度底图渲染直用，口径不变。</li>
     * </ul>
     *
     * <p>先基于库内原值算 BD09 出参，再反解改写 lng/lat，避免串扰。
     * 行标 4(CGCS2000) 按 WGS84 处理（民用与 WGS84 无实际差异）。</p>
     */
    private void fillDisplayCoords(List<LocationRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (LocationRecord record : records) {
            if (record.getLongitude() == null || record.getLatitude() == null) {
                continue;
            }
            double srcLng = record.getLongitude().doubleValue();
            double srcLat = record.getLatitude().doubleValue();
            int coordCode = record.getCoordSystem() != null
                    ? record.getCoordSystem() : CoordSystem.BD09.getNumericCode();

            double[] bd09;
            if (coordCode == CoordSystem.GCJ02.getNumericCode()) {
                bd09 = CoordTransform.gcj02ToBd09(srcLng, srcLat);
            } else if (coordCode == CoordSystem.WGS84.getNumericCode()
                    || coordCode == CoordSystem.CGCS2000.getNumericCode()) {
                bd09 = CoordTransform.wgs84ToBd09(srcLng, srcLat);
            } else {
                bd09 = new double[]{srcLng, srcLat};
            }
            record.setBd09Lng(BigDecimal.valueOf(bd09[0]).setScale(6, RoundingMode.HALF_UP));
            record.setBd09Lat(BigDecimal.valueOf(bd09[1]).setScale(6, RoundingMode.HALF_UP));

            if (coordCode == CoordSystem.BD09.getNumericCode()) {
                double[] wgs = CoordTransform.bd09ToWgs84(srcLng, srcLat);
                record.setLongitude(BigDecimal.valueOf(wgs[0]).setScale(6, RoundingMode.HALF_UP));
                record.setLatitude(BigDecimal.valueOf(wgs[1]).setScale(6, RoundingMode.HALF_UP));
            } else if (coordCode == CoordSystem.GCJ02.getNumericCode()) {
                double[] wgs = CoordTransform.gcj02ToWgs84(srcLng, srcLat);
                record.setLongitude(BigDecimal.valueOf(wgs[0]).setScale(6, RoundingMode.HALF_UP));
                record.setLatitude(BigDecimal.valueOf(wgs[1]).setScale(6, RoundingMode.HALF_UP));
            }
        }
    }
}
