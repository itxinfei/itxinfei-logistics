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
import com.itxinfei.logistics.security.TraceOwnershipQuery;
import com.itxinfei.logistics.service.ILocationRecordService;
import com.itxinfei.logistics.service.ITrackService;
import com.itxinfei.logistics.utils.CoordDisplayFiller;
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

import java.util.ArrayList;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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

    /** 轨迹纠偏与停留点查询（《93》§SPEC-3.5/4.2） */
    @Autowired
    private ITrackService trackService;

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

    /** 轨迹查询入参时间格式（与全端 jackson date-format 一致） */
    private static final DateTimeFormatter PARAM_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 轨迹纠偏回放（《93》§SPEC-4.2，路径口径 = netty {@code /trace/route}）：
     * 原始点抽稀后逐段取沿道路折线（L2 缓存 + web-manager 内部批量端点，失败降级直线），
     * 同时返回该时间范围的停留点与归一后的原始点。
     *
     * <p>出参坐标系：{@code routePolyline.points} 与 {@code rawPoints.bd09Lng/bd09Lat} 为 BD09
     * （管理端百度底图直渲染）；{@code rawPoints.longitude/latitude} 为 WGS84；
     * 停留点 {@code centerLng/centerLat} 为 WGS84。</p>
     *
     * @param truckId       车辆ID
     * @param startTime     起始时间（yyyy-MM-dd HH:mm:ss，可空=不限）
     * @param endTime       结束时间（同上，可空=不限）
     * @param simplifyLevel 抽稀档位 HIGH/MEDIUM/LOW（可空=按 smartSimplify 缺省档）
     */
    @Operation(summary = "轨迹纠偏回放（沿道路折线 + 停留点 + 原始点）")
    @GetMapping("/route")
    public Result trackRoute(@RequestParam("truckId") String truckId,
                             @RequestParam(value = "startTime", required = false) String startTime,
                             @RequestParam(value = "endTime", required = false) String endTime,
                             @RequestParam(value = "simplifyLevel", required = false) String simplifyLevel) {
        Long truckIdValue = IdConverter.toLong(truckId);
        if (truckIdValue == null) {
            return Result.error(400, "truckId不能为空且必须为数字");
        }
        Result denied = checkBusinessOwnership(BusinessType.TRUCK.getCode(), truckIdValue);
        if (denied != null) {
            return denied;
        }
        TimeWindow window = parseWindow(startTime, endTime);
        if (window.error != null) {
            return Result.error(400, window.error);
        }
        try {
            return Result.ok().put("data",
                    trackService.getTrackRoute(truckIdValue, window.start, window.end, simplifyLevel));
        } catch (Exception e) {
            log.warn("[轨迹纠偏] 生成失败: truckId={}, err={}", truckIdValue, e.getMessage(), e);
            return Result.error(5000, "轨迹纠偏失败，请稍后重试");
        }
    }

    /**
     * 停留点列表（《93》§SPEC-4.2）：按车辆 + 时间范围查 iot_track_stay_point（升序）。
     *
     * @param truckId   车辆ID
     * @param startTime 起始时间（停留开始时间 ≥ 该值，可空=不限）
     * @param endTime   结束时间（停留开始时间 ≤ 该值，可空=不限）
     */
    @Operation(summary = "停留点列表")
    @GetMapping("/stays")
    public Result stays(@RequestParam("truckId") String truckId,
                        @RequestParam(value = "startTime", required = false) String startTime,
                        @RequestParam(value = "endTime", required = false) String endTime) {
        Long truckIdValue = IdConverter.toLong(truckId);
        if (truckIdValue == null) {
            return Result.error(400, "truckId不能为空且必须为数字");
        }
        Result denied = checkBusinessOwnership(BusinessType.TRUCK.getCode(), truckIdValue);
        if (denied != null) {
            return denied;
        }
        TimeWindow window = parseWindow(startTime, endTime);
        if (window.error != null) {
            return Result.error(400, window.error);
        }
        return Result.ok().put("data", trackService.listStays(String.valueOf(truckIdValue), window.start, window.end));
    }

    /**
     * 按订单查停留点（《93》§SPEC-3.7 / M7 收尾，供 112 轨迹聚合直接接）：
     * 返回该订单关联的装/卸停留点（升序），订单号来自 work 任务→运单→oms_order.order_no 解析。
     *
     * <p><b>归属门控</b>：管理端放行；客户仅限本人会员下的订单
     * （订单.member_id == 当前登录用户 member_id，与 checkTaskOwnership 同口径）；
     * 司机/快递员及其他角色拒绝——他们没有订单维度身份。</p>
     *
     * @param orderNo   订单号（oms_order.order_no）
     * @param startTime 起始时间（停留开始时间 ≥ 该值，可空=不限）
     * @param endTime   结束时间（停留开始时间 ≤ 该值，可空=不限）
     */
    @Operation(summary = "按订单查停留点")
    @GetMapping("/staysByOrder")
    public Result staysByOrder(@RequestParam("orderNo") String orderNo,
                               @RequestParam(value = "startTime", required = false) String startTime,
                               @RequestParam(value = "endTime", required = false) String endTime) {
        if (StringUtils.isBlank(orderNo)) {
            return Result.error(400, "orderNo不能为空");
        }
        String normalized = orderNo.trim();
        Result denied = checkOrderOwnership(normalized);
        if (denied != null) {
            return denied;
        }
        TimeWindow window = parseWindow(startTime, endTime);
        if (window.error != null) {
            return Result.error(400, window.error);
        }
        return Result.ok().put("data",
                trackService.listStaysByOrderNo(normalized, window.start, window.end));
    }

    /**
     * 判定订单是否归属当前登录用户（C4 Step 2.1 的订单维度延伸）。
     *
     * <p><b>为什么不要求 CUSTOMER 角色</b>：{@code sys_role} 现网只有 1~10 号角色
     * （ADMIN/OPS_DISPATCHER/ROLE_DRIVER/ROLE_COURIER/WAREHOUSE/CUSTOMER_SERVICE/FINANCE/
     * FLEET_MANAGER/OPERATIONS_MANAGER/OUTLET_STAFF），<b>没有 CUSTOMER</b>
     * （DataScopeGuard 里该码注释「dev 库暂未分配，预留」）。客户小程序登录的是 sys_user，
     * token-session 角色列表为空——若硬性要求 CUSTOMER 角色，真实客户会被全部拒绝
     * （2027-01-02 开工 112 时实测发现并修正，批次4 旧实现有此缺陷）。</p>
     *
     * <p>现行口径：管理端放行；司机/快递员端直接拒绝（他们没有订单维度的会员身份）；
     * 其余调用方（客户为主）按 {@code sys_user.mobile → member_info.id} 与
     * {@code oms_order.member_id} 比对判定，与 web-customer {@code OrderAccess.requireOwned}
     * 同口径；解析不出会员归属即从严拒绝。</p>
     */
    private Result checkOrderOwnership(String orderNo) {
        if (DataScopeGuard.isAdmin()) {
            return null;
        }
        if (DataScopeGuard.hasRole(DataScopeGuard.DRIVER) || DataScopeGuard.hasRole(DataScopeGuard.COURIER)) {
            return DataScopeGuard.deny("司机/快递员端不支持按订单查询停留点");
        }
        Long tenantId = com.itxinfei.logistics.common.context.TenantResolver.getTenantId();
        Long userId = currentUserIdValue();
        Long memberId = traceOwnershipQuery.resolveMemberId(tenantId, userId);
        Long ownerMemberId = traceOwnershipQuery.resolveOrderOwner(tenantId, orderNo);
        boolean mine = memberId != null && ownerMemberId != null && memberId.equals(ownerMemberId);
        return DataScopeGuard.allowOr(mine, "只能查询本人订单的停留点");
    }

    /**
     * 停留点详情（《93》§SPEC-4.2）：返回单条停留点（含 stay_type/inference_rule/manual_override）。
     * 非管理端按「该停留归属车辆是否本人」判权，防止越权看别车停留。
     *
     * @param id 停留点主键（iot_track_stay_point.id）
     */
    @Operation(summary = "停留点详情")
    @GetMapping("/stay/{id}")
    public Result stayDetail(@org.springframework.web.bind.annotation.PathVariable("id") String id) {
        Long stayId = IdConverter.toLong(id);
        if (stayId == null) {
            return Result.error(400, "id不能为空且必须为数字");
        }
        com.itxinfei.logistics.entity.StayPoint stay = trackService.getStayDetail(stayId);
        if (stay == null) {
            return Result.error(404, "停留点不存在");
        }
        if (!DataScopeGuard.isAdmin()) {
            Long truckIdValue = IdConverter.toLong(stay.getTruckId());
            Result denied = truckIdValue == null
                    ? DataScopeGuard.deny("停留点缺少车辆信息，无法确认归属")
                    : checkBusinessOwnership(BusinessType.TRUCK.getCode(), truckIdValue);
            if (denied != null) {
                return denied;
            }
        }
        return Result.ok().put("data", stay);
    }

    /** 时间窗入参解析结果（error 非空表示参数非法，交由调用方返回 400） */
    private record TimeWindow(LocalDateTime start, LocalDateTime end, String error) {
    }

    /**
     * 解析时间窗：空白=null（不限）；容忍 yyyy-MM-dd（补 00:00:00）；
     * 非法格式或起点晚于终点时置 error。
     */
    private TimeWindow parseWindow(String startTime, String endTime) {
        try {
            LocalDateTime start = parseParamTime(startTime);
            LocalDateTime end = parseParamTime(endTime);
            if (start != null && end != null && start.isAfter(end)) {
                return new TimeWindow(null, null, "时间段起点不能晚于终点");
            }
            return new TimeWindow(start, end, null);
        } catch (Exception e) {
            return new TimeWindow(null, null, "时间格式须为 yyyy-MM-dd HH:mm:ss");
        }
    }

    /** 解析入参时间：空白=null；yyyy-MM-dd 补当天 00:00:00 */
    private LocalDateTime parseParamTime(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        String text = value.trim();
        if (text.length() == 10) {
            text = text + " 00:00:00";
        }
        return LocalDateTime.parse(text, PARAM_TIME_FORMAT);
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
     * 查询出参坐标归一化（实现下沉 {@link CoordDisplayFiller}，与 M7 TrackService 同口径）。
     */
    private void fillDisplayCoords(List<LocationRecord> records) {
        CoordDisplayFiller.fill(records);
    }
}
