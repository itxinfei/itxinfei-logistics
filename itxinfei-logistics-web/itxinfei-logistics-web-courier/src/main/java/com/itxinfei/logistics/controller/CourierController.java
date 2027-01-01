package com.itxinfei.logistics.controller;


import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.*;
import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.pay.PayGate;
import com.itxinfei.logistics.common.utils.IdCardUtils;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.util.CourierTaskAccess;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.enums.MemberIdCardVerifyStatus;
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OrderType;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.event.OrderConfirmedEvent;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.event.PickupCompletedEvent;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.mq.EventPublishGateway;
import com.itxinfei.logistics.DTO.ExceptionReportFeignDTO;
import com.itxinfei.logistics.feign.ExceptionReportFeign;
import com.itxinfei.logistics.feign.*;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.courier.AppCourierFeign;
import com.itxinfei.logistics.future.CourierXfCompletableFuture;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-24
 */
@Slf4j
@Tag(name = "快递员业务")
@Controller
@RequestMapping("courier")
public class CourierController {

    private final PickupDispatchTaskFeign pickupDispatchTaskFeign;

    private final OrderFeign orderFeign;

    private final CargoFeign cargoFeign;

    private final AreaFeign areaFeign;

    private final GoodsTypeFeign goodsTypeFeign;

    private final TransportOrderFeign transportOrderFeign;

    private final TransportTaskFeign transportTaskFeign;

    private final OrgFeign orgFeign;

    private final MemberFeign memberFeign;

    private final AppCourierFeign appCourierFeign;

    private final CourierDispatchEventFeign dispatchEventFeign;
    private final EventPublishGateway eventPublishGateway;
    private final ExceptionReportFeign exceptionReportFeign;

    /** 异常上报内部令牌（R-netty-019）：与 netty 侧 itxinfei.logistics.alarm.internal-token 同键，未配置时为空串 */
    @Value("${itxinfei.logistics.alarm.internal-token:}")
    private String alarmInternalToken;

    /**
     * Jackson3（tools.jackson）全局 ObjectMapper，Bean 名 jacksonJsonMapper，
     * 与 MQ 事件发布（EventPublisher）使用同一实例；签收照片 List 序列化为 JSON 数组字符串落库
     */
    private final ObjectMapper jacksonJsonMapper;

    /**
     * 取派任务归属校验唯一入口（C4 Step 2.3）：统一「查看/操作他人任务」的拒绝口径与文案
     */
    private final CourierTaskAccess courierTaskAccess;

    /**
     * 妥投写编排 Feign（C2/SIG-006）：把运单/订单/派件任务三方写下沉到 work，失败由本地消息表补偿
     */
    private final SignFeign signFeign;

    /**
     * FEAT-028 回单齐备校验（fail-open）与缺失挂账登记：
     * 签收链在发布交付事件前调用，缺失则登记 oms 挂账、阻断应收结算。
     */
    private final ReceiptFeign receiptFeign;

    private final ReceiptSuspenseFeign receiptSuspenseFeign;

    /**
     * 妥投编排开关（C2/SIG-006）：默认 false 走原有 BFF 三连写，Nacos 打开后走 work 补偿编排。
     * 字段默认值保证单测直接 new 本控制器时仍为关闭态，不依赖 Spring 注入。
     */
    @org.springframework.beans.factory.annotation.Value("${sign.compensation.enabled:false}")
    private boolean signCompensationEnabled = false;

    /**
     * POD 签收凭证必填模式（FEAT-010 验收①「可配置」）：
     * SIGNATURE_REQUIRED＝签名必填、照片选填（默认，等于历史行为）；
     * ANY_OF_PHOTO_SIGNATURE＝签名或现场照片至少其一。
     * 字段默认值保证单测直接 new 本控制器时为历史行为；非法配置值按严格模式处理（安全侧）。
     */
    @org.springframework.beans.factory.annotation.Value("${pod.sign.required-mode:SIGNATURE_REQUIRED}")
    private String podSignRequiredMode = "SIGNATURE_REQUIRED";

    /**
     * 动态参数服务（PAY-005 支付闸门灰度开关读取）。允许缺省：无库/单测场景按关闭处理。
     */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    public CourierController(AppCourierFeign appCourierFeign, MemberFeign memberFeign, OrgFeign orgFeign, TransportTaskFeign transportTaskFeign, TransportOrderFeign transportOrderFeign, GoodsTypeFeign goodsTypeFeign, PickupDispatchTaskFeign pickupDispatchTaskFeign, OrderFeign orderFeign, CargoFeign cargoFeign, AreaFeign areaFeign, CourierDispatchEventFeign dispatchEventFeign, EventPublishGateway eventPublishGateway, ExceptionReportFeign exceptionReportFeign,
                             @Qualifier("jacksonJsonMapper") ObjectMapper jacksonJsonMapper, CourierTaskAccess courierTaskAccess,
                             SignFeign signFeign, ReceiptFeign receiptFeign,
                             ReceiptSuspenseFeign receiptSuspenseFeign) {
        this.appCourierFeign = appCourierFeign;
        this.memberFeign = memberFeign;
        this.pickupDispatchTaskFeign = pickupDispatchTaskFeign;
        this.goodsTypeFeign = goodsTypeFeign;
        this.orderFeign = orderFeign;
        this.cargoFeign = cargoFeign;
        this.areaFeign = areaFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.orgFeign = orgFeign;
        this.dispatchEventFeign = dispatchEventFeign;
        this.eventPublishGateway = eventPublishGateway;
        this.exceptionReportFeign = exceptionReportFeign;
        this.jacksonJsonMapper = jacksonJsonMapper;
        this.courierTaskAccess = courierTaskAccess;
        this.signFeign = signFeign;
        this.receiptFeign = receiptFeign;
        this.receiptSuspenseFeign = receiptSuspenseFeign;
    }

    @SneakyThrows
    @Operation(summary = "待取件/待妥投")
    @Parameters({
            @Parameter(name = "page", description = "当前页数", required = true, example = "1"),
            @Parameter(name = "pagesize", description = "每页条数", required = true, example = "10"),
            @Parameter(name = "taskType", description = "类型", required = true, example = ""),
            @Parameter(name = "status", description = "状态", required = true, example = ""),
            @Parameter(name = "keyword", description = "搜索条件", required = false, example = ""),
            @Parameter(name = "date", description = "时间", required = false, example = ""),
            @Parameter(name = "lng", description = "快递员当前定位经度（DIS-01，不传则不算距离）", required = false, example = ""),
            @Parameter(name = "lat", description = "快递员当前定位纬度（DIS-01，不传则不算距离）", required = false, example = ""),
            @Parameter(name = "sort", description = "排序：distance=由近到远（须同时传 lng/lat）", required = false, example = "distance")
            //@Parameter(name = "statusArray", description = "批量状态", required = false, example = "")
    })
    @ResponseBody
    @GetMapping("pickupDispatch")
    public Result pickupDispatch(Integer page, Integer pagesize, Integer taskType, Integer status, String keyword, String date,
                                 String lng, String lat, String sort) {

        // D-05 分页规范化（《12》§8.4）：page>=1、pageSize<=500，非法入参回退默认，不再原样透传
        int[] pp = PageQuery.normalize(page, pagesize);
        page = pp[0];
        pagesize = pp[1];

        //  快递员id  并放入参数
        String courierId = RequestContext.getUserId();

        AppCourierQueryDTO appCourierQueryDTO = new AppCourierQueryDTO();
        appCourierQueryDTO.setPage(page);
        appCourierQueryDTO.setPageSize(pagesize);
        appCourierQueryDTO.setCourierId(courierId);
        //状态在 PickupDispatchTaskStatus 中
        appCourierQueryDTO.setStatus(status);
        //类型在 PickupDispatchTaskType 中
        appCourierQueryDTO.setTaskType(taskType);
        if (StringUtils.isNotBlank(keyword)) {
            appCourierQueryDTO.setKeyword(keyword);
        }
        if (StringUtils.isNotEmpty(date)) {
            appCourierQueryDTO.setDate(date);
        }
        // DIS-01：定位与排序透传聚合层（聚合层校验坐标合法性，非法按无定位处理）
        appCourierQueryDTO.setLng(lng);
        appCourierQueryDTO.setLat(lat);
        appCourierQueryDTO.setSort(sort);
        log.info("查询任务信息：{}", appCourierQueryDTO);
        PageResponse<TaskPickupDispatchDTO> result = appCourierFeign.findByPage(appCourierQueryDTO);
        if (result.getItems() == null || result.getItems().size() == 0) {
            return Result.ok().put("data", PageResponse.<PickupDispatchDTO>builder().page(result.getPage()).pagesize(result.getPagesize()).pages(result.getPages()).counts(result.getCounts()).build());
        }
        return Result.ok().put("data", assembleDispatchPage(result));
    }

    /**
     * 可抢任务池（DIS-01 / D-56）：只返回当前快递员所属网点的「待人工分配」任务。
     *
     * <p>快递员身份与网点一律取登录态（RequestContext），前端不传 courierId/orgId；
     * 抢单池任务全部来自自动派兜底无候选人的场景，无池任务时前端不展示入口。</p>
     */
    @Operation(summary = "可抢任务池（同网点待人工分配）")
    @Parameters({
            @Parameter(name = "page", description = "当前页数", required = true, example = "1"),
            @Parameter(name = "pagesize", description = "每页条数", required = true, example = "10"),
            @Parameter(name = "taskType", description = "类型：1取件 2派件，不传为全部", required = false, example = ""),
            @Parameter(name = "lng", description = "快递员当前定位经度（传则算距离并排序）", required = false, example = ""),
            @Parameter(name = "lat", description = "快递员当前定位纬度（传则算距离并排序）", required = false, example = "")
    })
    @ResponseBody
    @GetMapping("grabPool")
    public Result grabPool(Integer page, Integer pagesize, Integer taskType, String lng, String lat) {
        int[] pp = PageQuery.normalize(page, pagesize);
        String courierId = RequestContext.getUserId();
        if (StringUtils.isBlank(courierId)) {
            return Result.error(401, "未登录");
        }
        Long orgId = RequestContext.getOrgId();
        if (orgId == null) {
            return Result.error(400, "无法确定快递员所属网点，暂不能查看可抢任务");
        }
        AppCourierQueryDTO query = new AppCourierQueryDTO();
        query.setPage(pp[0]);
        query.setPageSize(pp[1]);
        query.setTaskType(taskType);
        query.setOrgId(orgId);
        query.setLng(lng);
        query.setLat(lat);
        PageResponse<TaskPickupDispatchDTO> result = appCourierFeign.grabPool(query);
        if (result == null || result.getItems() == null || result.getItems().isEmpty()) {
            return Result.ok().put("data", PageResponse.<PickupDispatchDTO>builder()
                    .page(result == null ? pp[0] : result.getPage())
                    .pagesize(result == null ? pp[1] : result.getPagesize())
                    .pages(result == null ? 0L : result.getPages())
                    .counts(result == null ? 0L : result.getCounts())
                    .build());
        }
        return Result.ok().put("data", assembleDispatchPage(result));
    }

    /**
     * 抢单（DIS-01 / D-56）：同网点快递员抢领「待人工分配」任务。
     *
     * <p>快递员 id 与所属网点只从登录态取，防越权抢他人/他网点任务；并发冲突与业务拒绝
     * 由 work 侧条件更新判定，按 code=400 + 可读文案原样回传。</p>
     */
    @Operation(summary = "抢单")
    @ResponseBody
    @PostMapping("grab/{id}")
    public Result grab(@PathVariable("id") String id) {
        String courierId = RequestContext.getUserId();
        if (StringUtils.isBlank(courierId)) {
            return Result.error(401, "未登录");
        }
        Long orgId = RequestContext.getOrgId();
        if (orgId == null) {
            return Result.error(400, "无法确定快递员所属网点，暂不能抢单");
        }
        Long taskId = toLongOrNull(id);
        Long courier = toLongOrNull(courierId);
        if (taskId == null) {
            return Result.error(400, "任务ID不合法");
        }
        if (courier == null) {
            return Result.error(401, "快递员身份不合法");
        }
        Result result = pickupDispatchTaskFeign.grabTask(taskId, courier, orgId);
        return result != null ? result : Result.error("抢单失败，请稍后重试");
    }

    /**
     * 任务列表装配（DIS-01 抽取复用）：任务分页与抢单池共用同一套订单/运单/区划装配口径。
     */
    @SneakyThrows
    private PageResponse<PickupDispatchDTO> assembleDispatchPage(PageResponse<TaskPickupDispatchDTO> result) {
        log.info("查询到任务信息：{}", result.getItems());
        // 构建orderId集合
        Set<Long> orderSet = result.getItems().stream().map(TaskPickupDispatchDTO::getOrderId).collect(Collectors.toSet());
        //查询订单信息
        CompletableFuture<Map<String, OrderDTO>> orderMapFuture = CourierXfCompletableFuture.orderMapFuture(orderFeign, orderSet);
        // 查询运单信息
        CompletableFuture<Map<Long, TransportOrderDTO>> tranOrderMapFuture = CourierXfCompletableFuture.tranOrderMapFuture(transportOrderFeign, orderSet);

        Map<String, OrderDTO> orderMap = orderMapFuture.get();
        log.info("根据任务信息获取订单数据：{}，result:{}", orderSet, orderMap);
        Collection<OrderDTO> orderDTOs = orderMap.values();

        //查询地址信息（区划 ID 为 String，脏数据跳过；原 Long.valueOf 遇非数字会打断整个列表）
        Set<Long> addressSet = new HashSet<>();
        orderDTOs.stream()
                .filter(Objects::nonNull)
                .flatMap(item -> Stream.of(item.getReceiverProvinceId(), item.getReceiverCityId(), item.getReceiverCountyId(),
                        item.getSenderProvinceId(), item.getSenderCityId(), item.getSenderCountyId()))
                .map(CourierController::toLongOrNull)
                .filter(Objects::nonNull)
                .forEach(addressSet::add);
        CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CourierXfCompletableFuture.areaMapFuture(areaFeign, null, addressSet);

        Map<Long, TransportOrderDTO> tranOrderMap = tranOrderMapFuture.get();
        log.info("根据任务信息获取运单数据：{}，result:{}", orderSet, tranOrderMap);
        Map<Long, AreaDTO> areaMap = areaMapFuture.get();

        List<PickupDispatchDTO> pickupDispatchDtos = result.getItems().stream().map(item -> {
            PickupDispatchDTO dto = new PickupDispatchDTO(item, tranOrderMap, orderMap, areaMap);
            applyEstimatedMinutes(dto);
            return dto;
        }).collect(Collectors.toList());
        return PageResponse.<PickupDispatchDTO>builder()
                .page(result.getPage())
                .pagesize(result.getPagesize())
                .pages(result.getPages()).counts(result.getCounts())
                .items(pickupDispatchDtos)
                .build();
    }

    /**
     * DIS-01 预计时长：直线距离 × 道路系数 ÷ 平均速度（均走 sys_config，缺 key 用默认值）。
     * 估算口径，仅用于任务卡「约 N 分钟」提示，不参与时效考核。
     */
    private void applyEstimatedMinutes(PickupDispatchDTO dto) {
        Integer meters = dto.getDistanceMeters();
        if (meters == null || meters <= 0) {
            return;
        }
        double speed = cfgDouble("courier.eta.speed.kmh", 20.0);
        double factor = cfgDouble("courier.eta.road.factor", 1.3);
        if (speed <= 0 || factor <= 0) {
            return;
        }
        long minutes = Math.max(1L, Math.round(meters / 1000.0 * factor / speed * 60.0));
        dto.setEstimatedMinutes((int) minutes);
    }

    /** 读正数配置，失败/空/非正回落默认值（DIS-01 估算参数用） */
    private double cfgDouble(String key, double defaultValue) {
        if (dynamicConfigService == null) {
            return defaultValue;
        }
        try {
            String value = dynamicConfigService.get(key, String.valueOf(defaultValue));
            if (StringUtils.isBlank(value)) {
                return defaultValue;
            }
            double parsed = Double.parseDouble(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (Exception e) {
            log.warn("[DIS-01] 读取配置 {} 失败，回落默认值 {}: {}", key, defaultValue, e.getMessage());
            return defaultValue;
        }
    }

    @Operation(summary = "待取件/待妥投 数量")
    @Parameters({
            @Parameter(name = "taskType", description = "类型", required = true, example = ""),
            @Parameter(name = "status", description = "状态", required = true, example = ""),
            @Parameter(name = "keyword", description = "搜索条件", required = false, example = ""),
            @Parameter(name = "date", description = "时间", required = false, example = "")
//            @Parameter(name = "statusArray", description = "批量状态", required = false, example = "")
    })
    @ResponseBody
    @GetMapping("count")
    public Result count(Integer taskType, Integer status, String keyword, String date) {
        //  快递员id  并放入参数
        String courierId = RequestContext.getUserId();

        AppCourierQueryDTO appCourierQueryDTO = new AppCourierQueryDTO();
        appCourierQueryDTO.setPage(1);
        appCourierQueryDTO.setPageSize(1);
        appCourierQueryDTO.setCourierId(courierId);
        //状态在 PickupDispatchTaskStatus 中
        appCourierQueryDTO.setStatus(status);
        //类型在 PickupDispatchTaskType 中
        appCourierQueryDTO.setTaskType(taskType);
        if (StringUtils.isNotBlank(keyword)) {
            appCourierQueryDTO.setKeyword(keyword);
        }
        if (StringUtils.isNotEmpty(date)) {
            appCourierQueryDTO.setDate(date);
        }

        PageResponse<TaskPickupDispatchDTO> result = appCourierFeign.findByPage(appCourierQueryDTO);
        if (result.getItems() == null || result.getItems().size() == 0) {
            return Result.ok().put("data", 0);
        }
        log.info("查询数量 params:{} result：{}", appCourierQueryDTO, result.getCounts());
        return Result.ok().put("data", result.getCounts());
    }

    @SneakyThrows
    @Operation(summary = "详情页")
    @Parameter(name = "id", description = "主键", required = true, example = "")
    @ResponseBody
    @GetMapping("detail")
    public Result detail(String id) {
        log.info("任务详情:{}", id);
        if (StringUtils.isBlank(id)) {
            return Result.error("任务ID不能为空");
        }
        Long taskId = toLongOrNull(id);
        if (taskId == null) {
            return Result.error(400, "任务ID不合法");
        }
        TaskPickupDispatchDTO pickupDispatchTaskDTO = pickupDispatchTaskFeign.findById(taskId);
        if (pickupDispatchTaskDTO == null || pickupDispatchTaskDTO.getOrderId() == null) {
            return Result.error(400, "取派件任务不存在");
        }
        // 归属校验（唯一入口）：取派任务必须属于当前登录快递员，防止越权查看他人任务详情
        courierTaskAccess.checkOwner(pickupDispatchTaskDTO.getCourierId(), true);
        String orderId = String.valueOf(pickupDispatchTaskDTO.getOrderId());
        OrderDTO orderDTO = orderFeign.findById(orderId);
        if (orderDTO == null) {
            return Result.error("订单不存在");
        }
        List<OrderCargoDto> orderCargoDtos = cargoFeign.findAll(null, orderDTO.getId());
        if (orderCargoDtos == null || orderCargoDtos.isEmpty()) {
            return Result.error("货物信息不存在");
        }
        OrderCargoDto orderCargoDto = orderCargoDtos.get(0);

        TransportOrderDTO transportOrder = transportOrderFeign.findByOrderId(Long.valueOf(orderId));
        log.info("查询运单信息：{},RESULT:{}", orderId, transportOrder);

        Set<Long> addressSet = new HashSet<>();
        Stream.of(orderDTO.getReceiverProvinceId(), orderDTO.getReceiverCityId(), orderDTO.getReceiverCountyId(),
                        orderDTO.getSenderProvinceId(), orderDTO.getSenderCityId(), orderDTO.getSenderCountyId())
                .map(CourierController::toLongOrNull)
                .filter(Objects::nonNull)
                .forEach(addressSet::add);
        CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CourierXfCompletableFuture.areaMapFuture(areaFeign, null, addressSet);
        Map<Long, AreaDTO> areaMap = areaMapFuture.get();
        log.info("查询物品类型：{}", orderCargoDto.getGoodsTypeId());
        GoodsTypeDto goodsType = null;
        if (StringUtils.isNotBlank(orderCargoDto.getGoodsTypeId())) {
            goodsType = goodsTypeFeign.fineById(orderCargoDto.getGoodsTypeId());
        }
        log.info("查询物品类型：{},RESULT:{}", orderCargoDto.getGoodsTypeId(), goodsType);

        MemberDTO member = memberFeign.detail(orderDTO.getMemberId());
        log.info("查询发件人信息：{}", member);
        PickupDispatchDetailDTO detailDTO = PickupDispatchDetailDTO.of(pickupDispatchTaskDTO, orderDTO, orderCargoDto, goodsType, areaMap, transportOrder, member);
        fillNavCoords(detailDTO, orderId);
        return Result.ok().put("data", detailDTO);
    }

    /**
     * DIS-01：任务详情补寄/收件导航坐标（来源 oms_order_location，字符串 "经度,纬度" 拆两列）。
     * 坐标缺失或 oms 降级时保持 null，前端回落地址检索导航，不阻断详情。
     */
    private void fillNavCoords(PickupDispatchDetailDTO dto, String orderId) {
        try {
            OrderLocationDto loc = orderFeign.selectByOrderId(orderId);
            if (loc == null) {
                return;
            }
            String[] send = splitCoord(loc.getSendLocation());
            if (send != null) {
                dto.setSenderLng(send[0]);
                dto.setSenderLat(send[1]);
            }
            String[] receive = splitCoord(loc.getReceiveLocation());
            if (receive != null) {
                dto.setReceiverLng(receive[0]);
                dto.setReceiverLat(receive[1]);
            }
        } catch (Exception e) {
            log.warn("[DIS-01] 订单[{}]导航坐标查询失败（按无坐标处理）: {}", orderId, e.getMessage());
        }
    }

    /** 拆分 "经度,纬度"，非数值/分段不符返回 null */
    private static String[] splitCoord(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        String[] parts = text.split(",");
        if (parts.length != 2) {
            return null;
        }
        String lng = parts[0].trim();
        String lat = parts[1].trim();
        try {
            new BigDecimal(lng);
            new BigDecimal(lat);
            return new String[]{lng, lat};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 联系客户取号（PI-02）：详情返回的姓名/手机号已脱敏，拨号需按次取真号。
     * 必须走归属校验（只能取本人任务），且每次取号留审计日志（谁、何时、哪个订单、哪一方），
     * 截图或日志可反查到具体快递员，避免明文号码批量外流。
     */
    @Operation(summary = "联系客户取号")
    @ResponseBody
    @GetMapping("contact-phone")
    public Result contactPhone(String id, String type) {
        if (StringUtils.isBlank(id)) {
            return Result.error("任务ID不能为空");
        }
        TaskPickupDispatchDTO task;
        Long taskId = toLongOrNull(id);
        if (taskId == null) {
            return Result.error(400, "任务ID不合法");
        }
        task = pickupDispatchTaskFeign.findById(taskId);
        if (task == null || task.getOrderId() == null) {
            return Result.error(400, "取派件任务不存在");
        }
        courierTaskAccess.checkOwner(task.getCourierId(), true);
        if (!"sender".equals(type) && !"receiver".equals(type)) {
            return Result.error(400, "type 只能是 sender 或 receiver");
        }
        OrderDTO order = orderFeign.findById(String.valueOf(task.getOrderId()));
        if (order == null) {
            return Result.error("订单不存在");
        }
        String phone = "sender".equals(type) ? order.getSenderPhone() : order.getReceiverPhone();
        String name = "sender".equals(type) ? order.getSenderName() : order.getReceiverName();
        log.info("[联系客户取号] courierId={} orderId={} taskId={} type={} phone={}",
                RequestContext.getUserId(), order.getId(), id, type, SensitiveMasker.maskPhone(phone));
        Map<String, String> data = new HashMap<>(4);
        data.put("phone", phone == null ? "" : phone);
        data.put("name", name == null ? "" : name);
        return Result.ok().put("data", data);
    }

    @SneakyThrows
    @Operation(summary = "揽收")
    @Parameter(name = "id", description = "主键", required = true, example = "")
    @ResponseBody
    @PutMapping("detail/{id}")
    public Result detail(@PathVariable("id") String id, @RequestBody PickupDispatchDetailDTO pickupDispatchDetailDTO) {
        log.info("揽收：{},{}", id, pickupDispatchDetailDTO);
        Long ownedTaskId = toLongOrNull(id);
        if (ownedTaskId == null) {
            return Result.error(400, "任务ID不合法");
        }
        // 归属校验：取派任务必须属于当前登录快递员，防止水平越权操作他人任务
        TaskPickupDispatchDTO ownedTask = pickupDispatchTaskFeign.findById(ownedTaskId);
        if (ownedTask == null || ownedTask.getOrderId() == null) {
            return Result.error(400, "取派件任务不存在");
        }
        // 归属校验（唯一入口）：取派任务必须属于当前登录快递员，防止水平越权操作他人任务
        courierTaskAccess.checkOwner(ownedTask.getCourierId(), false);
        // 绑定校验：body.orderNumber 必须与 path id 对应的任务订单一致，
        // 否则「本人任务 + 他人 orderNumber」可跨单改订单/写货物/建运单（C4 Step 2.3）
        if (!Strings.CS.equals(StringUtils.trimToNull(pickupDispatchDetailDTO.getOrderNumber()),
                StringUtils.trimToNull(String.valueOf(ownedTask.getOrderId())))) {
            log.warn("[揽收] 订单与任务不匹配被拒绝: taskId={}, taskOrderId={}, bodyOrderId={}, userId={}",
                    id, ownedTask.getOrderId(), pickupDispatchDetailDTO.getOrderNumber(), RequestContext.getUserId());
            return Result.error(403, "订单与任务不匹配，无权操作");
        }
        // P0-4 收寄验视闸门（PI-05）：未开箱验视不得揽收；结论拒收不得继续揽收。
        // 排在最前——验视是物理动作，先于任何业务状态判定；拦截发生在任何写入之前。
        // 合规项不设灰度开关，一律强制。禁止事项对照：不许纯前端勾选（后端硬校验）、
        // 不许默认 inspected=1（老数据全为 0）、不许把证件号塞验视附件（DTO 无此字段）。
        if (!Integer.valueOf(1).equals(pickupDispatchDetailDTO.getInspected())) {
            log.warn("[揽收] 未开箱验视被拒绝: taskId={}, orderId={}, userId={}, inspected={}",
                    id, ownedTask.getOrderId(), RequestContext.getUserId(), pickupDispatchDetailDTO.getInspected());
            return Result.error(400, "未完成开箱验视，不得揽收");
        }
        if (pickupDispatchDetailDTO.getInspectResult() == null) {
            log.warn("[揽收] 验视结论缺失: taskId={}, orderId={}, userId={}",
                    id, ownedTask.getOrderId(), RequestContext.getUserId());
            return Result.error(400, "请选择验视结论");
        }
        if (Integer.valueOf(2).equals(pickupDispatchDetailDTO.getInspectResult())) {
            log.warn("[揽收] 验视结论为拒收，禁止继续揽收: taskId={}, orderId={}, userId={}",
                    id, ownedTask.getOrderId(), RequestContext.getUserId());
            return Result.error(400, "验视结论为拒收，不得揽收，请走拒收流程");
        }
        // PAY-005 支付闸门：预付未付订单禁止揽收（取件），拦截发生在任何写入之前（灰度开关默认 false）
        if (PayGate.isEnabled(dynamicConfigService)) {
            OrderDTO payOrder = orderFeign.findById(String.valueOf(ownedTask.getOrderId()));
            Result payDeny = payGateDeny(payOrder, "取件");
            if (payDeny != null) {
                return payDeny;
            }
        }
        pickupDispatchDetailDTO.getGoodsTypeId();
        // 揽收时无论是否填写支付方式，订单状态都应更新为"已取件"(23001)
        // 否则交件(warehousing)时订单仍停留在"待取件"(23000)，会因状态跳变被订单状态机拦截
        OrderDTO orderEditDTO = new OrderDTO();
        orderEditDTO.setId(pickupDispatchDetailDTO.getOrderNumber());
        orderEditDTO.setStatus(OrderStatus.PICKED_UP.getCode());
        // P0-4 验视留痕随同一笔订单更新落库（谁、何时、结论、内件、实重），不另起事务
        orderEditDTO.setInspected(1);
        orderEditDTO.setInspectBy(String.valueOf(RequestContext.getUserId()));
        orderEditDTO.setInspectTime(LocalDateTime.now());
        orderEditDTO.setInspectResult(pickupDispatchDetailDTO.getInspectResult());
        orderEditDTO.setInnerGoods(pickupDispatchDetailDTO.getInnerGoods());
        orderEditDTO.setActualWeight(pickupDispatchDetailDTO.getActualWeight());
        if (null != pickupDispatchDetailDTO.getPaymentMethod()) {
            orderEditDTO.setPaymentMethod(pickupDispatchDetailDTO.getPaymentMethod());
        }
        OrderDTO orderUpdateResult = orderFeign.updateById(orderEditDTO.getId(), orderEditDTO);
        if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
            log.error("揽收失败：订单状态更新未生效 orderId={}", orderEditDTO.getId());
            throw new XfException("订单状态更新失败", 500);
        }

        List<OrderCargoDto> orderCargoDtos = cargoFeign.findAll(null, pickupDispatchDetailDTO.getOrderNumber());
        log.info("揽收-订单附属信息：{},{}", pickupDispatchDetailDTO.getOrderNumber(), orderCargoDtos);
        OrderCargoDto orderCargoDto = orderCargoDtos.get(0);
        if (StringUtils.isNotEmpty(pickupDispatchDetailDTO.getGoodsTypeId())) {
            orderCargoDto.setGoodsTypeId(pickupDispatchDetailDTO.getGoodsTypeId());
        }
        if (StringUtils.isNotEmpty(pickupDispatchDetailDTO.getSustenance())) {
            orderCargoDto.setName(pickupDispatchDetailDTO.getSustenance());
        }
        if (pickupDispatchDetailDTO.getVolume() != null) {
            orderCargoDto.setVolume(pickupDispatchDetailDTO.getVolume());
            orderCargoDto.setTotalVolume(orderCargoDto.getVolume().multiply(new BigDecimal(orderCargoDto.getQuantity())));
        }
        if (pickupDispatchDetailDTO.getWeight() != null) {
            orderCargoDto.setWeight(pickupDispatchDetailDTO.getWeight());
            orderCargoDto.setTotalWeight(orderCargoDto.getWeight().multiply(new BigDecimal(orderCargoDto.getQuantity())));
        }

        log.info("揽收-修改物品附属信息:{},{}", orderCargoDto.getId(), orderCargoDto);
        OrderCargoDto cargoUpdateResult = cargoFeign.update(orderCargoDto.getId(), orderCargoDto);
        if (cargoUpdateResult == null) {
            log.error("揽收失败：货物附属信息更新未生效 cargoId={}", orderCargoDto.getId());
            throw new XfException("货物附属信息更新失败", 500);
        }
        TaskPickupDispatchDTO taskPickupDispatchDTO = new TaskPickupDispatchDTO();
        taskPickupDispatchDTO.setStatus(PickupDispatchTaskStatus.CONFIRM.getCode());
        taskPickupDispatchDTO.setActualStartTime(LocalDateTime.now());
        TaskPickupDispatchDTO taskUpdateResult = pickupDispatchTaskFeign.updateById(ownedTaskId, taskPickupDispatchDTO);
        if (taskUpdateResult == null || taskUpdateResult.getId() == null) {
            log.error("揽收失败：取派件任务更新未生效 taskId={}", id);
            throw new XfException("取派件任务更新失败", 500);
        }
        log.info("更新取派件任务 ID:{},PARAMS:{}", id, taskPickupDispatchDTO);

        // 【P0优化】揽收时更新运单状态
        // 由于下单时已预生成运单，这里应该一定能查询到
        // 如果运单已存在，更新状态为"已装车"；如果不存在（异常情况），则创建
        TransportOrderDTO transportOrderDTO = transportOrderFeign.findByOrderId(Long.valueOf(pickupDispatchDetailDTO.getOrderNumber()));
        log.info("查询运单:{}", transportOrderDTO);
        if (transportOrderDTO == null || transportOrderDTO.getId() == null) {
            // 异常情况：运单不存在（理论上不应该发生，因为下单时已预生成）
            log.warn("订单[{}]未找到运单，创建新运单", pickupDispatchDetailDTO.getOrderNumber());
            TransportOrderDTO transportDTO = new TransportOrderDTO();
            transportDTO.setOrderId(Long.valueOf(pickupDispatchDetailDTO.getOrderNumber()));
            transportDTO.setStatus(TransportOrderStatus.CREATED.getCode());
            transportDTO.setSchedulingStatus(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode());
            TransportOrderDTO savedTransportOrder = transportOrderFeign.save(transportDTO);
            if (savedTransportOrder == null) {
                log.error("揽收失败：运单创建未生效 orderId={}", pickupDispatchDetailDTO.getOrderNumber());
                throw new XfException("运单创建失败", 500);
            }
            log.info("创建新运单:{}", transportDTO);
        } else {
            // 正常情况：更新运单状态为"已装车"
            TransportOrderDTO transportOrderUpdate = new TransportOrderDTO();
            transportOrderUpdate.setId(transportOrderDTO.getId());
            transportOrderUpdate.setStatus(TransportOrderStatus.LOADED.getCode()); // 2-已装车
            TransportOrderDTO tranOrderUpdateResult = transportOrderFeign.updateById(transportOrderDTO.getId(), transportOrderUpdate);
            if (tranOrderUpdateResult == null || tranOrderUpdateResult.getId() == null) {
                log.error("揽收失败：运单状态更新未生效 transportOrderId={}", transportOrderDTO.getId());
                throw new XfException("运单状态更新失败", 500);
            }
            log.info("订单[{}]已揽收，运单[{}]状态更新为[已装车(2)]",
                pickupDispatchDetailDTO.getOrderNumber(), transportOrderDTO.getId());
        }

        // 【P1优化】发布揽收完成事件（异步处理）
        // 触发后续业务逻辑：智能调度、消息通知等
        try {
            PickupCompletedEvent event = new PickupCompletedEvent(
                pickupDispatchDetailDTO.getOrderNumber(),
                toIdString(transportOrderDTO != null ? transportOrderDTO.getId() : null),
                RequestContext.getUserId(),
                id,
                null
            );
            publishEvent(event);
            log.info("[事件发布] 揽收完成事件发布成功: orderId={}", pickupDispatchDetailDTO.getOrderNumber());
        } catch (Exception e) {
            log.error("[事件发布] 揽收完成事件发布失败: orderId={}", pickupDispatchDetailDTO.getOrderNumber(), e);
            // 事件发布失败不影响主流程
        }

        return Result.ok();
    }


    @SneakyThrows
    @Operation(summary = "交件")
    @Parameter(name = "tranOrderId", description = "运单号", required = true, example = "")
    @ResponseBody
    @PutMapping("warehousing/{tranOrderId}")
    public Result warehousing(@PathVariable("tranOrderId") String tranOrderId) {
        log.info(" 交件扫描运单号 ：{}", tranOrderId);

        Long tranOrderIdValue = toLongOrNull(tranOrderId);
        if (tranOrderIdValue == null) {
            return Result.error(400, "运单号不合法");
        }
        TransportOrderDTO transportOrderDto = transportOrderFeign.findById(tranOrderIdValue);
        if (ObjectUtils.isEmpty(transportOrderDto)) {
            return Result.error(400, "运单号未找到");
        }
        log.info(" 交件运单 ：{}", transportOrderDto);
        // 先定位取件任务并做归属校验，再动订单/任务状态，避免越权写入
        TaskPickupDispatchDTO pickupDispatchTaskDto = pickupDispatchTaskFeign.findByOrderId(transportOrderDto.getOrderId(), PickupDispatchTaskType.PICKUP.getCode());
        if (pickupDispatchTaskDto == null) {
            log.error("交件失败：取件任务不存在 orderId={}", transportOrderDto.getOrderId());
            return Result.error(400, "取件任务不存在");
        }
        // 归属校验（唯一入口）：仅任务所属快递员本人可交件，避免越权写入
        courierTaskAccess.checkOwner(pickupDispatchTaskDto.getCourierId(), false);
        OrderDTO orderEditDTO = new OrderDTO();
        orderEditDTO.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        OrderDTO orderUpdateResult = orderFeign.updateById(String.valueOf(transportOrderDto.getOrderId()), orderEditDTO);
        if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
            log.error("交件失败：订单状态更新未生效 orderId={}", transportOrderDto.getOrderId());
            return Result.error(500, "订单状态更新失败");
        }
        TaskPickupDispatchDTO pickupDispatchTaskDtoUpdate = new TaskPickupDispatchDTO();
        pickupDispatchTaskDtoUpdate.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
        pickupDispatchTaskDtoUpdate.setActualEndTime(LocalDateTime.now());
        pickupDispatchTaskDtoUpdate.setConfirmTime(LocalDateTime.now());
        TaskPickupDispatchDTO taskUpdateResult = pickupDispatchTaskFeign.updateById(pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);
        if (taskUpdateResult == null || taskUpdateResult.getId() == null) {
            log.error("交件失败：取件任务更新未生效 taskId={}", pickupDispatchTaskDto.getId());
            return Result.error(500, "取件任务更新失败");
        }
        log.info("更新取派件任务 ID:{},PARAMS:{}", pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);

        return Result.ok();
    }

    @SneakyThrows
    @Operation(summary = "接件")
    @Parameter(name = "tranOrderId", description = "运单号", required = true, example = "")
    @ResponseBody
    @PutMapping("handover/{tranOrderId}")
    public Result handover(@PathVariable("tranOrderId") String tranOrderId) {
        log.info("接件：{}", tranOrderId);
        // id 是运单号 扫描到的内容
        Long tranOrderIdValue = toLongOrNull(tranOrderId);
        if (tranOrderIdValue == null) {
            return Result.error(400, "运单号不合法");
        }
        TransportOrderDTO transportOrderDto = transportOrderFeign.findById(tranOrderIdValue);
        if (ObjectUtils.isEmpty(transportOrderDto)) {
            return Result.error(400, "运单号未找到");
        }
        String orderId = String.valueOf(transportOrderDto.getOrderId());
        log.info("接件 获取运单信息：{} ,{}", tranOrderId, transportOrderDto);
        OrderDTO orderDto = orderFeign.findById(orderId);
        if (orderDto == null) {
            return Result.error(400, "订单不存在");
        }
        // 先定位派件任务并做归属校验，再动订单/任务状态，避免越权写入
        TaskPickupDispatchDTO pickupDispatchTaskDto = pickupDispatchTaskFeign.findByOrderId(Long.valueOf(orderId), PickupDispatchTaskType.DISPATCH.getCode());
        if (pickupDispatchTaskDto == null) {
            log.error("接件失败：派件任务不存在 orderId={}", orderId);
            return Result.error(400, "派件任务不存在");
        }
        // 归属校验（唯一入口）：仅任务所属快递员本人可接件，避免越权写入
        courierTaskAccess.checkOwner(pickupDispatchTaskDto.getCourierId(), false);
        OrderDTO orderDTOUpdate = new OrderDTO();
        orderDTOUpdate.setStatus(OrderStatus.DISPATCHING.getCode());
        OrderDTO orderUpdateResult = orderFeign.updateById(orderDto.getId(), orderDTOUpdate);
        if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
            log.error("接件失败：订单状态更新未生效 orderId={}", orderId);
            return Result.error(500, "订单状态更新失败");
        }
        log.info("接件 修改订单状态：{} ,{}", orderDto.getId(), orderDTOUpdate);
        TaskPickupDispatchDTO pickupDispatchTaskDtoUpdate = new TaskPickupDispatchDTO();
        pickupDispatchTaskDtoUpdate.setStatus(PickupDispatchTaskStatus.CONFIRM.getCode());
        pickupDispatchTaskDtoUpdate.setActualStartTime(LocalDateTime.now());
        TaskPickupDispatchDTO taskUpdateResult = pickupDispatchTaskFeign.updateById(pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);
        if (taskUpdateResult == null || taskUpdateResult.getId() == null) {
            log.error("接件失败：派件任务更新未生效 taskId={}", pickupDispatchTaskDto.getId());
            return Result.error(500, "派件任务更新失败");
        }
        log.info("接件 修改派送任务状态：{} ,{}", pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);
        return Result.ok();
    }

    @SneakyThrows
    @Operation(summary = "妥投")
    @Parameters({
            @Parameter(name = "tranOrderId", description = "运单号", required = true, example = ""),
            @Parameter(name = "status", description = "状态 1签收 2部分签收（兼容旧规格，映射为签收+部分签收判定） 0拒收", required = true, example = "")
    })
    @ResponseBody
    @PutMapping("delivered/{tranOrderId}/{status}")
    public Result delivered(@PathVariable("tranOrderId") String tranOrderId, @PathVariable("status") String status,
                            @RequestBody(required = false) DeliveredSignDTO body) {
        log.info("妥投 运单号：{} ，{}", tranOrderId, status);
        // 状态白名单：支持 "1"签收、"2"部分签收（《87》§SPEC-4.2 D-2 拍板补码，映射 status=1+partial）、"0"拒收
        if (!"1".equals(status) && !"2".equals(status) && !"0".equals(status)) {
            return Result.error(400, "妥投状态只支持 1签收 2部分签收 0拒收");
        }
        boolean state = !"0".equals(status); // 1/2 签收，0 拒收
        // 条件必填（跨字段校验按模块既有风格在方法开头手写，不引入校验器；@Size 契约见 DeliveredSignDTO）：
        // 旧版 App 不带 body 时 body 为 null，同样按缺失凭证拒绝
        // 照片 URL 先剔空白元素再计数（防 null/空串落库后前端破图）；过滤后的列表供后续落库与必填判定共用
        List<String> pictureUrls = null;
        if (body != null && body.getSignPictures() != null) {
            pictureUrls = body.getSignPictures().stream()
                    .filter(StringUtils::isNotBlank)
                    .map(String::trim)
                    .toList();
            if (pictureUrls.size() > 3) {
                return Result.error(400, "签收照片最多3张");
            }
        }
        // 签收必填规则由 pod.sign.required-mode 控制：SIGNATURE_REQUIRED=签名必填、照片选填（默认，等于历史行为）；
        // ANY_OF_PHOTO_SIGNATURE=签名或现场照片至少其一。非法配置值回落严格模式（安全侧）
        boolean signatureMissing = body == null || StringUtils.isBlank(body.getSignSignature());
        boolean noPhoto = pictureUrls == null;
        boolean anyOfMode = "ANY_OF_PHOTO_SIGNATURE".equalsIgnoreCase(StringUtils.trimToEmpty(podSignRequiredMode));
        if (state) {
            if (anyOfMode) {
                if (signatureMissing && noPhoto) {
                    return Result.error(400, "签收需上传签名或现场照片");
                }
            } else if (signatureMissing) {
                return Result.error(400, "签收签名不能为空");
            }
        } else {
            if (body == null || StringUtils.isBlank(body.getSignRemark())) {
                return Result.error(400, "拒收原因不能为空");
            }
        }
        if (body != null && (StringUtils.length(body.getSignSignature()) > 500 || StringUtils.length(body.getSignRemark()) > 500)) {
            return Result.error(400, "签名或备注长度不能超过500");
        }
        // C20 部分签收判定见下方（orderId 可得后执行；plan_quantity 取后端 cargo 聚合，不信前端上报，87 红线）
        // ===== 以下为只读查询 + 归属/幂等校验，全部通过后才允许写，避免半成功状态 =====
        // id 是运单号 扫描到的内容
        Long tranOrderIdValue = toLongOrNull(tranOrderId);
        if (tranOrderIdValue == null) {
            return Result.error(400, "运单号不合法");
        }
        TransportOrderDTO transportOrderDto = transportOrderFeign.findById(tranOrderIdValue);
        if (ObjectUtils.isEmpty(transportOrderDto)) {
            return Result.error(400, "运单号未找到");
        }
        String orderId = String.valueOf(transportOrderDto.getOrderId());
        if (StringUtils.isBlank(orderId)) {
            return Result.error(400, "运单未关联订单");
        }
        OrderDTO orderDto = orderFeign.findById(orderId);
        if (ObjectUtils.isEmpty(orderDto)) {
            return Result.error(400, "订单不存在");
        }
        TaskPickupDispatchDTO pickupDispatchTaskDto = pickupDispatchTaskFeign.findByOrderId(Long.valueOf(orderId), PickupDispatchTaskType.DISPATCH.getCode());
        if (ObjectUtils.isEmpty(pickupDispatchTaskDto)) {
            return Result.error(400, "派送任务不存在");
        }
        // 归属校验（唯一入口）：仅任务所属快递员本人可妥投，与本类详情/路由同口径
        courierTaskAccess.checkOwner(pickupDispatchTaskDto.getCourierId(), false);
        // 幂等守卫：已妥投（已签收/已拒收）任务拒绝重复操作，避免重复状态流转与重复交付事件（重复短信/结算）
        if (PickupDispatchTaskStatus.COMPLETED.getCode().equals(pickupDispatchTaskDto.getStatus())) {
            return Result.error(400, "任务已妥投，请勿重复操作");
        }
        // D7：已取消任务不允许再妥投（终态不可激活），明确拒绝而非依赖下游校验静默失败
        if (PickupDispatchTaskStatus.CANCELLED.getCode().equals(pickupDispatchTaskDto.getStatus())) {
            return Result.error(400, "任务已取消，无法妥投");
        }
        // PAY-005 支付闸门：预付未付订单禁止签收（拒收不拦，允许拒收异常件退回）；校验全部前置，拦截时零写入
        if (state) {
            Result payDeny = payGateDeny(orderDto, "签收");
            if (payDeny != null) {
                return payDeny;
            }
        }
        // ===== C20 部分签收判定（orderId 可得后执行；plan_quantity 取后端 SUM(oms_order_cargo.quantity)，不信客户端上报，87 红线） =====
        boolean partialRequested = "2".equals(status);
        boolean partial = false;
        Integer planQty = null;
        Integer recvQty = null;
        String partialReason = null;
        if (state) {
            Integer reportedPlanQty = body == null ? null : body.getPlanQuantity();
            Integer reportedRecvQty = body == null ? null : body.getReceivedCount();
            if (reportedRecvQty != null && reportedRecvQty <= 0) {
                return Result.error(400, "实收件数必须大于0");
            }
            if (partialRequested && reportedRecvQty == null) {
                return Result.error(400, "部分签收必须填写实收件数");
            }
            if (reportedRecvQty != null) {
                recvQty = reportedRecvQty;
                partialReason = StringUtils.trimToNull(body.getPartialReason());
                planQty = backendCargoPlanQty(orderId);
                // D-1：App 申报的 planQuantity 不参与比例计算，只做差异告警留痕
                if (reportedPlanQty != null && !reportedPlanQty.equals(planQty)) {
                    log.warn("[C20部分签收] App 申报计划件数与后端基准不一致，以后端为准: orderId={}, appPlan={}, backendPlan={}",
                            orderId, reportedPlanQty, planQty);
                }
                if (recvQty > planQty) {
                    return Result.error(400, "实收件数不能大于计划件数");
                }
                if (recvQty < planQty) {
                    partial = true;
                    if (partialReason == null) {
                        return Result.error(400, "部分签收必须填写原因");
                    }
                } else if (partialRequested) {
                    return Result.error(400, "实收件数等于计划件数，请按全签提交");
                }
            }
        }
        // ===== 校验通过，写三方状态：开关开 → work 补偿编排；关 → BFF 本地三连写（灰度回退口径） =====
        if (signCompensationEnabled) {
            Result signResult = signFeign.apply(buildSignApplyDTO(transportOrderDto, orderId,
                    pickupDispatchTaskDto, state, body, pictureUrls));
            if (signResult == null || !isSuccess(signResult)) {
                String msg = signResult == null ? "签收编排服务无响应" : String.valueOf(signResult.get("msg"));
                log.error("妥投失败：work 签收编排未确认成功 tranOrderId={}, result={}", transportOrderDto.getId(), signResult);
                return Result.error(500, StringUtils.isBlank(msg) ? "签收提交失败" : msg);
            }
            log.info("妥投 work 签收编排完成：orderId={}, taskId={}, signed={}", orderId, pickupDispatchTaskDto.getId(), state);
        } else {
            // 以下为开关关闭时的原有实现（BFF 顺序发起三次跨服务写，无补偿；SIG-006 记录在案的缺陷口径）
            TransportOrderDTO transportOrderDtoUpdate = new TransportOrderDTO();
            transportOrderDtoUpdate.setStatus(state ? TransportOrderStatus.RECEIVED.getCode() : TransportOrderStatus.REJECTED.getCode());
            TransportOrderDTO tranOrderUpdateResult = transportOrderFeign.updateById(transportOrderDto.getId(), transportOrderDtoUpdate);
            if (tranOrderUpdateResult == null || tranOrderUpdateResult.getId() == null) {
                log.error("妥投失败：运单状态更新未生效 transportOrderId={}", transportOrderDto.getId());
                return Result.error(500, "运单状态更新失败");
            }
            log.info("妥投 获取运单信息：{} ,{}", transportOrderDto.getId(), transportOrderDtoUpdate);
            // 签收/拒收前置流转：订单可能停在 网点出库(7) 或 待派送(8)，状态机只允许 7→8→9→10，
            // 此处先补「派送中(9)」中间态，不做跨级写入（拒收同样先进入派送中再判拒收）
            Result preAdvance = advanceToDispatching(orderDto, orderId);
            if (preAdvance != null) {
                return preAdvance;
            }
            OrderDTO orderDTOUpdate = new OrderDTO();
            orderDTOUpdate.setStatus(state ? OrderStatus.RECEIVED.getCode() : OrderStatus.REJECTION.getCode());
            OrderDTO orderUpdateResult = orderFeign.updateById(orderDto.getId(), orderDTOUpdate);
            // Feign 会把 OMS 的业务错误体（{code:500,...}）反序列化成空 DTO 而不是抛异常，
            // 必须按 id 判空，否则状态机拦截会被当成成功（2026-12-09 签收实测：订单停在 7）
            if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
                log.error("妥投失败：订单状态更新未生效 orderId={}", orderId);
                return Result.error(500, "订单状态更新失败");
            }
            log.info("妥投 修改订单状态：{} ,{}", orderDto.getId(), orderDTOUpdate);
            TaskPickupDispatchDTO pickupDispatchTaskDtoUpdate = new TaskPickupDispatchDTO();
            pickupDispatchTaskDtoUpdate.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
            pickupDispatchTaskDtoUpdate.setSignStatus(!state
                    ? PickupDispatchTaskSignStatus.REJECTION.getCode()
                    : (partial ? PickupDispatchTaskSignStatus.PARTIAL_RECEIVED.getCode()
                               : PickupDispatchTaskSignStatus.RECEIVED.getCode()));
            pickupDispatchTaskDtoUpdate.setActualEndTime(LocalDateTime.now());
            pickupDispatchTaskDtoUpdate.setConfirmTime(LocalDateTime.now());
            if (partial) {
                pickupDispatchTaskDtoUpdate.setPlanQuantity(planQty);
                pickupDispatchTaskDtoUpdate.setReceivedCount(recvQty);
                pickupDispatchTaskDtoUpdate.setPartialReason(partialReason);
                pickupDispatchTaskDtoUpdate.setPartialSignTime(LocalDateTime.now());
            }
            // 签收凭证持久化（B2）：照片 List 序列化为 JSON 数组字符串（null/空 -> null，不写空串），
            // 签名图、备注空白归一为 null（防裸调传空串绕过 NOT_NULL 策略覆盖既有凭证），未传字段不覆盖原值
            pickupDispatchTaskDtoUpdate.setSignPictures(serializeSignPictures(pictureUrls));
            if (body != null) {
                pickupDispatchTaskDtoUpdate.setSignSignature(StringUtils.trimToNull(body.getSignSignature()));
                pickupDispatchTaskDtoUpdate.setSignRemark(StringUtils.trimToNull(body.getSignRemark()));
                // 签收坐标与采集时间（FEAT-010）：选填，空白归一为 null；格式非法只丢该字段，不阻断妥投
                pickupDispatchTaskDtoUpdate.setSignLng(StringUtils.trimToNull(body.getSignLng()));
                pickupDispatchTaskDtoUpdate.setSignLat(StringUtils.trimToNull(body.getSignLat()));
                pickupDispatchTaskDtoUpdate.setSignTime(parseSignTime(body.getSignTime()));
            }
            TaskPickupDispatchDTO taskUpdateResult = pickupDispatchTaskFeign.updateById(pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);
            if (taskUpdateResult == null || taskUpdateResult.getId() == null) {
                log.error("妥投失败：派件任务更新未生效 taskId={}", pickupDispatchTaskDto.getId());
                return Result.error(500, "派件任务更新失败");
            }
            log.info("妥投 修改派送任务状态：{} ,{}", pickupDispatchTaskDto.getId(), pickupDispatchTaskDtoUpdate);
        }

        // FEAT-028：POD 现场照片先登记为回单（source=1）；有照片即视为回单齐备，避免下面的缺失校验误挂账
        if (state && pictureUrls != null && !pictureUrls.isEmpty()) {
            registerPodReceipt(orderId, transportOrderDto.getId(), pictureUrls);
        }

        // FEAT-028：签收链回单齐备校验——缺失则登记挂账阻断应收结算（判定失败按齐备处理，不阻塞妥投）
        if (state) {
            registerReceiptSuspenseIfNeeded(orderId, transportOrderDto.getId());
        }

        // 【P1优化】发布订单交付事件（异步处理）
        // 触发后续业务逻辑：结算流程、消息通知等
        // C2/SIG-006 边界：事件只在编排被确认为成功后发布；走 work 补偿路径时若首次响应为
        // 「已登记补偿」，本次不补发事件（三方状态仍会由 work 补偿对齐），详见设计文档待办项。
        // C20：部分签收按后台策略 sign.partial.settle-mode 决定是否发交付事件
        //   SUSPEND(默认) → 不发事件（不自动结算，转人工核）；FULL/PRORATE → 照常发（PRORATE 折算已实现，见下方 C20 PRORATE 段）
        if (partial && isPartialSuspend()) {
            log.info("[C20部分签收] settle-mode=SUSPEND：不发交付事件、不自动结算，转人工核 orderId={}, 实收{}/计划{}",
                    orderId, recvQty, planQty);
        } else {
            try {
                OrderDeliveredEvent event = new OrderDeliveredEvent(
                    orderId,
                    toIdString(transportOrderDto.getId()),
                    state,
                    body == null ? null : StringUtils.trimToNull(body.getSignRemark()),
                    toIdString(pickupDispatchTaskDto.getId()),
                    RequestContext.getUserId()
                );
                publishEvent(event);
                log.info("[事件发布] 订单交付事件发布成功: orderId={}, signed={}, partial={}", orderId, state, partial);
            } catch (Exception e) {
                log.error("[事件发布] 订单交付事件发布失败: orderId={}", orderId, e);
                // 事件发布失败不影响主流程
            }
        }

        // C20 PRORATE：部分签收且策略=折算 → 落负向附加费核减（幂等；失败不阻断妥投，可事后人工补录）
        if (partial && isPartialProrate()) {
            try {
                Map<String, Object> rb = new HashMap<>();
                rb.put("planQuantity", planQty);
                rb.put("receivedCount", recvQty);
                rb.put("operatorId", RequestContext.getUserId());
                orderFeign.applyPartialReduction(orderId, rb);
                log.info("[C20部分签收] PRORATE 核减已触发 orderId={}, 实收{}/计划{}", orderId, recvQty, planQty);
            } catch (Exception e) {
                log.error("[C20部分签收] 核减调用失败（不影响妥投，可人工补录 PARTIAL_REDUCTION）orderId={}", orderId, e);
            }
        }

        return Result.ok();
    }

    /**
     * FEAT-028 回单缺失登记（fail-open）。
     *
     * <p>口径：按运单反查运输任务，逐任务经 work {@link ReceiptFeign} 判定回单是否齐备
     * （state&gt;=已传）；任一任务缺失即向 oms {@link ReceiptSuspenseFeign} 登记挂账，
     * 结算守卫据此跳过应收。任何异常（含 Feign 降级）一律视为齐备并告警，绝不阻塞妥投。</p>
     */
    private void registerReceiptSuspenseIfNeeded(String orderId, Long transportOrderId) {
        try {
            List<TaskTransportDTO> tasks = transportTaskFeign.findAllByOrderIdOrTaskId(transportOrderId, null);
            if (tasks == null || tasks.isEmpty()) {
                log.warn("[回单挂账] 运单[{}]未找到运输任务，按回单缺失登记", transportOrderId);
                receiptSuspenseFeign.register(buildSuspenseBody(orderId, null));
                return;
            }
            for (TaskTransportDTO task : tasks) {
                Result status = receiptFeign.status(task.getId());
                Object data = status == null ? null : status.get("data");
                boolean present = Boolean.TRUE.equals(data);
                if (!present) {
                    log.warn("[回单挂账] 运输任务[{}]回单缺失，登记挂账：orderId={}", task.getId(), orderId);
                    receiptSuspenseFeign.register(buildSuspenseBody(orderId, task.getId()));
                    return;
                }
            }
        } catch (Exception e) {
            // fail-open：查询/登记失败不阻断妥投，回单事后补传即可
            log.warn("[回单挂账] 判定或登记失败，按齐备处理：orderId={}, err={}", orderId, e.getMessage());
        }
    }

    /**
     * FEAT-028 POD 照片登记回单（fail-open）。
     *
     * <p>口径：签收时若快递员上传了现场照片，按运输任务逐条写入回单（source=1 POD照片），
     * 后续缺失校验即可查到 state&gt;=已传，不再重复登记挂账。任何异常仅告警，不阻塞妥投。</p>
     */
    private void registerPodReceipt(String orderId, Long transportOrderId, List<String> pictureUrls) {
        try {
            List<TaskTransportDTO> tasks = transportTaskFeign.findAllByOrderIdOrTaskId(transportOrderId, null);
            if (tasks == null || tasks.isEmpty()) {
                log.warn("[回单登记] 运单[{}]未找到运输任务，跳过 POD 回单登记", transportOrderId);
                return;
            }
            String fileUrl = pictureUrls.get(0);
            for (TaskTransportDTO task : tasks) {
                ReceiptUploadDTO dto = new ReceiptUploadDTO();
                dto.setTaskTransportId(task.getId());
                dto.setTransportOrderId(transportOrderId);
                dto.setOrderId(Long.valueOf(orderId));
                // 来源常量见 work 侧 WorkReceipt：1=POD照片
                dto.setSource(1);
                dto.setFileUrl(fileUrl);
                dto.setRemark("POD签收照片");
                Result result = receiptFeign.upload(dto);
                if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                    log.warn("[回单登记] POD 回单登记失败 taskId={}, msg={}",
                            task.getId(), result == null ? "work 无响应" : result.get("msg"));
                }
            }
        } catch (Exception e) {
            // fail-open：登记失败不阻断妥投，后续缺失校验会照常登记挂账
            log.warn("[回单登记] POD 回单登记异常：orderId={}, err={}", orderId, e.getMessage());
        }
    }

    private Map<String, Object> buildSuspenseBody(String orderId, Long transportTaskId) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", Long.valueOf(orderId));
        body.put("transportTaskId", transportTaskId);
        body.put("remark", "签收时回单缺失");
        return body;
    }

    /**
     * 构造妥投编排入参（C2/SIG-006）：幂等键固定为「运单ID:状态码」，用户重复点击/重试命中同一单据。
     */
    private SignApplyDTO buildSignApplyDTO(TransportOrderDTO transportOrderDto, String orderId,
                                           TaskPickupDispatchDTO task, boolean signed,
                                           DeliveredSignDTO body, List<String> pictureUrls) {
        SignApplyDTO dto = new SignApplyDTO();
        dto.setRequestNo(transportOrderDto.getId() + ":" + (signed ? "1" : "0"));
        dto.setOrderId(orderId);
        dto.setTransportOrderId(transportOrderDto.getId());
        dto.setTaskId(task.getId());
        dto.setSigned(signed);
        dto.setSignPictures(serializeSignPictures(pictureUrls));
        dto.setSignSignature(body == null ? null : StringUtils.trimToNull(body.getSignSignature()));
        dto.setSignRemark(body == null ? null : StringUtils.trimToNull(body.getSignRemark()));
        // 坐标/采集时间（FEAT-010）随编排下发，由 work 补偿侧统一落库与解析
        dto.setSignLng(body == null ? null : StringUtils.trimToNull(body.getSignLng()));
        dto.setSignLat(body == null ? null : StringUtils.trimToNull(body.getSignLat()));
        dto.setSignTime(body == null ? null : StringUtils.trimToNull(body.getSignTime()));
        dto.setCourierId(RequestContext.getUserId());
        // C20(b) 87红线：计划件数取后端 SUM(oms_order_cargo.quantity)（不信前端），实收件数由快递员录入（可信）；
        // 判定在 stepTask 依 receivedCount<planQuantity 复核。无有效 receivedCount 则整体不传（按全签，绝不误标部分）。
        Integer compRecv = body == null ? null : body.getReceivedCount();
        dto.setReceivedCount(compRecv != null && compRecv > 0 ? compRecv : null);
        dto.setPlanQuantity(compRecv != null && compRecv > 0 ? backendCargoPlanQty(orderId) : null);
        dto.setPartialReason(body == null ? null : StringUtils.trimToNull(body.getPartialReason()));
        return dto;
    }

    /**
     * 解析移动端上报的签收采集时间（yyyy-MM-dd HH:mm:ss）。
     * 空白 -> null；格式非法 -> null 并告警（不影响妥投主流程，仅丢失结构化时间，图片水印仍在）。
     */
    private LocalDateTime parseSignTime(String text) {
        String trimmed = StringUtils.trimToNull(text);
        if (trimmed == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (Exception e) {
            log.warn("签收采集时间格式非法，已忽略：{}", trimmed);
            return null;
        }
    }

    /**
     * C20 部分签收结算策略读取（sys_config {@code sign.partial.settle-mode}，「参数配置」页可改，约 30s 热生效）。
     *
     * <p>SUSPEND(默认)＝部分签收不发交付事件、不自动结算，转人工核；FULL/PRORATE＝照常发事件
     * （PRORATE 按比例折算结算已实现——批④落地，落点见本文件 C20 PRORATE 段）。读不到或异常一律按 SUSPEND（安全侧：宁可不自动结算，
     * 也不出现「少收货却全额找客户收钱」的资损）。</p>
     *
     * @return true＝SUSPEND（不发事件）
     */
    private boolean isPartialSuspend() {
        if (dynamicConfigService == null) {
            return true;
        }
        try {
            String mode = StringUtils.trimToEmpty(dynamicConfigService.get("sign.partial.settle-mode", "SUSPEND"));
            return !"FULL".equalsIgnoreCase(mode) && !"PRORATE".equalsIgnoreCase(mode);
        } catch (Exception e) {
            log.warn("[C20部分签收] 读取 sign.partial.settle-mode 失败，按 SUSPEND 处理: {}", e.getMessage());
            return true;
        }
    }

    /**
     * C20：当前是否为 PRORATE 折算策略（部分签收落负 fee）。读取失败/缺省一律 false（不自动核减，安全侧）。
     */
    private boolean isPartialProrate() {
        if (dynamicConfigService == null) {
            return false;
        }
        try {
            return "PRORATE".equalsIgnoreCase(StringUtils.trimToEmpty(dynamicConfigService.get("sign.partial.settle-mode", "SUSPEND")));
        } catch (Exception e) {
            log.warn("[C20部分签收] 读取 settle-mode 失败，按非折算处理: {}", e.getMessage());
            return false;
        }
    }

    /**
     * C20（b）：取订单货物总件数作**后端权威计划件数**（87 红线，不信客户端上报）。
     * 经 orderFeign.getCargoQuantity → oms SUM(oms_order_cargo.quantity)；
     * 无货物明细或 Feign 降级时按《87》§7.1 兜底基准 1 并告警（实收 1 判全签，绝不误标部分签收）。
     */
    private Integer backendCargoPlanQty(String orderId) {
        try {
            Result r = orderFeign.getCargoQuantity(orderId);
            Object data = r == null ? null : r.get("data");
            Integer qty = data instanceof Number ? ((Number) data).intValue() : null;
            if (qty == null || qty <= 0) {
                log.warn("[C20部分签收] 订单无有效货物件数，按基准1兜底: orderId={}, raw={}", orderId, data);
                return 1;
            }
            return qty;
        } catch (Exception e) {
            log.warn("[C20部分签收] 取后端货物件数失败，按基准1兜底: orderId={}", orderId, e);
            return 1;
        }
    }

    /**
     * 判断 Feign 返回体是否为成功（Result 的 code 键，0=成功）。
     */
    private boolean isSuccess(Result result) {
        Object code = result.get("code");
        return code instanceof Number number && number.intValue() == 0;
    }

    /**
     * 入自提点（VLG-03 批2）：快递员把自提件存入指定自提点。
     *
     * <p>与「妥投」分开：不复用 deliver 三连写（那会把订单直接推到已签收），
     * 而自提件入库后订单仍停 9（派送中），仅打「已入自提点」标记，待客户自取核销才 9→10。
     * 编排＝oms 内部标记（orderFeign.markPickupArrive）＋派件任务置 COMPLETED + sign_status=3。</p>
     *
     * <p>守卫：运单/订单存在；delivery_mode=2；订单 pickup_org_id 与传入一致（防篡改）；
     * 任务属于当前快递员且未 COMPLETED/CANCELLED（幂等与终态守卫）。</p>
     */
    @SneakyThrows
    @Operation(summary = "入自提点（VLG-03 批2）")
    @Parameters({
            @Parameter(name = "tranOrderId", description = "运单号", required = true, example = ""),
            @Parameter(name = "pickupOrgId", description = "自提点组织ID（sys_org.id，org_type=5）", required = true, example = "")
    })
    @ResponseBody
    @PutMapping("pickup-arrive/{tranOrderId}")
    public Result pickupArrive(@PathVariable("tranOrderId") String tranOrderId,
                               @RequestParam("pickupOrgId") String pickupOrgId) {
        log.info("入自提点 运单号：{}，自提点：{}", tranOrderId, pickupOrgId);
        if (StringUtils.isBlank(pickupOrgId)) {
            return Result.error(400, "自提点不能为空");
        }
        Long tranOrderIdValue = toLongOrNull(tranOrderId);
        if (tranOrderIdValue == null) {
            return Result.error(400, "运单号不合法");
        }
        TransportOrderDTO transportOrderDto = transportOrderFeign.findById(tranOrderIdValue);
        if (ObjectUtils.isEmpty(transportOrderDto)) {
            return Result.error(400, "运单号未找到");
        }
        String orderId = String.valueOf(transportOrderDto.getOrderId());
        OrderDTO orderDto = orderFeign.findById(orderId);
        if (ObjectUtils.isEmpty(orderDto)) {
            return Result.error(400, "订单不存在");
        }
        // 仅自提点自取件可入库；且入库自提点必须与下单所选一致（防把件存到别的点）
        if (!OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(orderDto.getDeliveryMode())) {
            return Result.error(400, "该订单不是自提点自取，不能入自提点");
        }
        if (!Strings.CS.equals(StringUtils.trimToNull(orderDto.getPickupOrgId()), StringUtils.trimToNull(pickupOrgId))) {
            return Result.error(400, "入库自提点与下单所选不一致");
        }
        TaskPickupDispatchDTO taskDto = pickupDispatchTaskFeign.findByOrderId(Long.valueOf(orderId), PickupDispatchTaskType.DISPATCH.getCode());
        if (ObjectUtils.isEmpty(taskDto)) {
            return Result.error(400, "派送任务不存在");
        }
        // 归属校验（唯一入口）：仅任务所属快递员本人可入自提点
        courierTaskAccess.checkOwner(taskDto.getCourierId(), false);
        if (PickupDispatchTaskStatus.COMPLETED.getCode().equals(taskDto.getStatus())) {
            return Result.error(400, "任务已完成，请勿重复入库");
        }
        if (PickupDispatchTaskStatus.CANCELLED.getCode().equals(taskDto.getStatus())) {
            return Result.error(400, "任务已取消，无法入自提点");
        }
        // PAY-005 支付闸门：入自提点即交付完成（任务置 COMPLETED），预付未付同样拦截，拦截时零写入
        Result payDeny = payGateDeny(orderDto, "入自提点");
        if (payDeny != null) {
            return payDeny;
        }
        // ① oms：写入库标记（状态不推进）
        Result arriveResult = orderFeign.markPickupArrive(orderId, Collections.singletonMap("operatorId", RequestContext.getUserId()));
        if (arriveResult == null || !"0".equals(String.valueOf(arriveResult.get("code")))) {
            log.error("入自提点失败：oms 标记未生效 orderId={}, result={}", orderId, arriveResult);
            return Result.error(500, "入自提点失败");
        }
        // ② work：派件任务置完成 + 「已入自提点」签收状态（不发交付事件，待客户自取）
        TaskPickupDispatchDTO taskUpdate = new TaskPickupDispatchDTO();
        taskUpdate.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
        taskUpdate.setSignStatus(PickupDispatchTaskSignStatus.PICKUP_ARRIVED.getCode());
        taskUpdate.setActualEndTime(LocalDateTime.now());
        taskUpdate.setConfirmTime(LocalDateTime.now());
        TaskPickupDispatchDTO taskUpdateResult = pickupDispatchTaskFeign.updateById(taskDto.getId(), taskUpdate);
        if (taskUpdateResult == null || taskUpdateResult.getId() == null) {
            log.error("入自提点失败：派件任务更新未生效 taskId={}", taskDto.getId());
            return Result.error(500, "派件任务更新失败");
        }
        log.info("入自提点成功 orderId={}, taskId={}, pickupOrgId={}", orderId, taskDto.getId(), pickupOrgId);
        return Result.ok();
    }

    /**
     * 签收照片 URL 列表序列化为 JSON 数组字符串落库；null/空列表返回 null（不写空串）。
     * 使用 Jackson3 全局 mapper（bean 名 jacksonJsonMapper），与 MQ 事件序列化同一实例。
     */
    /**
     * 发布领域事件（D13）：序列化为 payload 后交 itxinfei-logistics-dispatch 待发箱投递。
     *
     * <p>原实现由本端 {@code EventPublisher} 直连 RabbitMQ，重试耗尽即静默丢失；
     * 现改为 Feign 调 dispatch 内部端点「先落箱再投递」，broker 长时间不可达也不丢，
     * 失败件可查可补发。dispatch 连续不可达时由 {@link EventPublishGateway} 降级直发 MQ
     * （日志打 [降级直发]），仍失败才可能丢。发布失败不影响主流程（与改造前一致）。</p>
     */
    private void publishEvent(DomainEvent event) {
        try {
            // 租户先落到事件体：消费方按 payload 里的 tenantId 建租户上下文，
            // 缺失时会按租户 0 处理导致回查订单落空
            Long tenantId = null;
            ServletRequestAttributes attributes =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attributes != null) {
                String headerTenantId = attributes.getRequest().getHeader("tenantId");
                if (StringUtils.isNotBlank(headerTenantId)) {
                    try {
                        tenantId = Long.parseLong(headerTenantId.trim());
                    } catch (NumberFormatException ignored) {
                        // 非法头值：交由服务端回落租户上下文
                    }
                }
            }
            if (tenantId != null) {
                event.setTenantId(tenantId);
            }
            EventPublishCmd cmd = new EventPublishCmd();
            cmd.setEventId(event.getEventId());
            cmd.setEventType(event.getEventType());
            cmd.setPayload(jacksonJsonMapper.writeValueAsString(event));
            if (tenantId != null) {
                cmd.setTenantId(tenantId);
            }
            boolean accepted = eventPublishGateway.publishViaDispatch(cmd, dispatchEventFeign::publish);
            if (!accepted) {
                log.error("[事件发布] 未确认接收（含降级结果）: eventType={}, eventId={}",
                        event.getEventType(), event.getEventId());
            }
        } catch (Exception e) {
            log.error("[事件发布] 发布请求异常: eventType={}, eventId={}",
                    event.getEventType(), event.getEventId(), e);
        }
    }
    /**
     * PAY-005 支付闸门：开关开启且订单为「预付且未付」时返回业务拒绝码 402（非 500、非系统异常）。
     *
     * <p>口径统一由 {@link PayGate} 定义（D1=C：散客预付、签约月结+授信、无 COD）；开关关闭、订单为空
     * 或非预付未付时返回 null 放行，由调用方继续原有校验与流程。</p>
     *
     * @param order  已加载的订单（调用方完成存在性/归属校验后传入）
     * @param action 被拦截的动作，用于提示与日志（取件 / 签收 / 入自提点）
     */
    private Result payGateDeny(OrderDTO order, String action) {
        if (!PayGate.isEnabled(dynamicConfigService) || order == null) {
            return null;
        }
        if (!PayGate.isUnpaidPrepaid(order.getPaymentMethod(), order.getPaymentStatus())) {
            return null;
        }
        log.warn("[PAY-005] 支付闸门拦截{}：orderId={}, paymentMethod={}, paymentStatus={}",
                action, order.getId(), order.getPaymentMethod(), order.getPaymentStatus());
        return Result.error(402, "订单尚未支付，无法" + action);
    }

    private String serializeSignPictures(List<String> signPictures) {
        if (signPictures == null || signPictures.isEmpty()) {
            return null;
        }
        return jacksonJsonMapper.writeValueAsString(signPictures);
    }

    /**
     * 签收/拒收前补齐「派送中(9)」中间态。
     *
     * <p>订单状态机只允许 网点出库(7)/待派送(8) → 派送中(9) → 已签收(10)/拒收(11)。
     * 快递员在网点直接签收或拒收时订单可能仍停在 7 或 8，此处先推进到 9，再写终态，
     * 避免 7/8 跨级写入被状态机拦截；已在 9 及之后的状态原样放过（幂等）。</p>
     *
     * @return null 表示推进完成或无需推进；非 null 为需要直接返回前端的错误
     */
    private Result advanceToDispatching(OrderDTO orderDto, String orderId) {
        Integer current = orderDto.getStatus();
        if (current == null) {
            return null;
        }
        // 状态机对 7→9 与 8→9 都放行（OUTLETS_EX_WAREHOUSE 允许跳过 TO_BE_DISPATCHED），一次写入即可
        if (OrderStatus.OUTLETS_EX_WAREHOUSE.getCode().equals(current)
                || OrderStatus.TO_BE_DISPATCHED.getCode().equals(current)) {
            return updateOrderStatus(orderId, OrderStatus.DISPATCHING.getCode(), "派送中");
        }
        return null;
    }

    /**
     * 单步推进订单状态，失败时返回可直出的错误（Feign 错误体反序列化为空 DTO 也算失败）。
     */
    private Result updateOrderStatus(String orderId, Integer status, String stage) {
        OrderDTO update = new OrderDTO();
        update.setStatus(status);
        OrderDTO result = orderFeign.updateById(orderId, update);
        if (result == null || result.getId() == null) {
            log.error("妥投前置流转失败：订单状态推进到「{}」未生效 orderId={}", stage, orderId);
            return Result.error(500, "订单状态推进到「" + stage + "」失败");
        }
        log.info("妥投前置流转 订单状态推进：{} -> {} ({})", orderId, status, stage);
        return null;
    }

    /**
     * @deprecated 旧版 GET 接口会在 GET 请求上执行写操作，可被直接构造链接触发，仅保留兼容；新前端请走 POST
     */
    @Deprecated
    @SneakyThrows
    @Operation(summary = "验证身份证号是否合法(旧GET接口，已废弃，请改用POST)")
    @Parameters({
            @Parameter(name = "orderNumber", description = "订单号", required = true, example = ""),
            @Parameter(name = "code", description = "身份证号", required = true, example = "")
    })
    @ResponseBody
    @GetMapping("verifyIdCard")
    public Result verifyIdCardByGet(@RequestParam String orderNumber, @RequestParam String code) {
        return doVerifyIdCard(orderNumber, code);
    }

    @SneakyThrows
    @Operation(summary = "验证身份证号是否合法")
    @Parameters({
            @Parameter(name = "orderNumber", description = "订单号", required = true, example = ""),
            @Parameter(name = "code", description = "身份证号", required = true, example = "")
    })
    @ResponseBody
    @PostMapping("verifyIdCard")
    public Result verifyIdCard(@RequestParam String orderNumber, @RequestParam String code) {
        return doVerifyIdCard(orderNumber, code);
    }

    /**
     * 身份证号写入与合法性校验的实际实现。
     * 归属校验：订单必须存在当前快递员负责的非取消取派任务。
     * 身份证号仅允许首次写入，已有值则拒绝覆盖。
     */
    private Result doVerifyIdCard(String orderNumber, String code) {
        log.info("身份证号验证 OrderId：{} 号码位数：{}", orderNumber, code == null ? 0 : code.length());
        if (code == null || code.length() > 18 || code.length() < 15) {
            return Result.error(400, "身份证号不符合要求");
        }
        String regex = "\\d{15}(\\d{2}[0-9xX])?";

        if (!code.matches(regex)) {
            return Result.error(400, "身份证号不符合要求");
        }

        // 归属校验（唯一入口）：按订单号查全部取派任务，当前快递员必须负责其中一个非取消任务
        Long orderNumberOfTask = toLongOrNull(orderNumber);
        if (orderNumberOfTask == null) {
            return Result.error(400, "订单号不合法");
        }
        TaskPickupDispatchDTO taskQuery = new TaskPickupDispatchDTO();
        taskQuery.setOrderId(orderNumberOfTask);
        List<TaskPickupDispatchDTO> orderTasks = pickupDispatchTaskFeign.findAll(taskQuery);
        String currentUserId = RequestContext.getUserId();
        boolean ownedByCurrentUser = false;
        if (orderTasks != null) {
            for (TaskPickupDispatchDTO task : orderTasks) {
                if (PickupDispatchTaskStatus.CANCELLED.getCode().equals(task.getStatus())) {
                    continue;
                }
                if (currentUserId != null && currentUserId.equals(toIdString(task.getCourierId()))) {
                    ownedByCurrentUser = true;
                    break;
                }
            }
        }
        if (!ownedByCurrentUser) {
            log.warn("[实名认证] 越权操作被拒绝: orderNumber={}, userId={}", orderNumber, currentUserId);
            return Result.error(403, CourierTaskAccess.OP_DENY);
        }

        OrderDTO order = orderFeign.findById(orderNumber);
        if (order == null || StringUtils.isBlank(order.getMemberId())) {
            return Result.error(400, "订单不存在");
        }
        String memberId = order.getMemberId();
        // 身份证号仅允许首次写入：已有非空值则拒绝覆盖，防止冒用他人工号篡改
        MemberDTO existingMember = memberFeign.detail(memberId);
        if (existingMember != null && StringUtils.isNotBlank(existingMember.getIdCardNo())) {
            log.warn("身份证号已存在，拒绝重复写入 memberId={}", memberId);
            return Result.error(400, "身份证号已存在，不允许重复写入");
        }
        log.info("身份证号验证MemberId：{} ", memberId);
        MemberDTO member = new MemberDTO();
        member.setId(memberId);
        member.setIdCardNo(code);
        member.setIdCardNoVerify(MemberIdCardVerifyStatus.NONE.getCode());
        Result updateResult = memberFeign.update(memberId, member);
        if (updateResult == null || !"0".equals(String.valueOf(updateResult.get("code")))) {
            log.error("身份证号写入失败 memberId={}, result={}", memberId, updateResult);
            return Result.error(500, "身份证号写入失败");
        }
        log.info("身份证号已写入 memberId={}，核验状态=NONE", memberId);
        String checkResult = IdCardUtils.IdentityCardVerification(code);
        if (StringUtils.isNotBlank(checkResult)) {
            member.setIdCardNoVerify(MemberIdCardVerifyStatus.FAIL.getCode());
            Result failUpdateResult = memberFeign.update(memberId, member);
            if (failUpdateResult == null || !"0".equals(String.valueOf(failUpdateResult.get("code")))) {
                log.error("身份证校验状态(FAIL)更新失败 memberId={}, result={}", memberId, failUpdateResult);
            }
            log.info("身份证号核验 FAIL memberId={}", memberId);
            return Result.error(400, checkResult);
        }
        // 验证通过 写入客户端
        member.setIdCardNoVerify(MemberIdCardVerifyStatus.SUCCESS.getCode());
        Result successUpdateResult = memberFeign.update(memberId, member);
        if (successUpdateResult == null || !"0".equals(String.valueOf(successUpdateResult.get("code")))) {
            log.error("身份证校验状态(SUCCESS)更新失败 memberId={}, result={}", memberId, successUpdateResult);
            return Result.error(500, "身份证校验状态更新失败");
        }
        log.info("身份证号核验 SUCCESS memberId={}", memberId);
        return Result.ok();
    }


    @SneakyThrows
    @Operation(summary = "路由")
    @Parameter(name = "id", description = "主键", required = true, example = "")
    @ResponseBody
    @GetMapping("route")
    public Result route(String id) {
        log.info("路由信息 ID：{}", id);
        TaskPickupDispatchDTO pickupDispatchTaskDTO;
        Long routeTaskId = toLongOrNull(id);
        if (routeTaskId == null) {
            return Result.error(400, "任务ID不合法");
        }
        pickupDispatchTaskDTO = pickupDispatchTaskFeign.findById(routeTaskId);
        log.info("路由信息 TaskPickupDispatchDTO：{}", pickupDispatchTaskDTO);
        if (pickupDispatchTaskDTO == null) {
            return Result.error(404, "取派件任务不存在");
        }
        // 归属校验（唯一入口）：取派任务必须属于当前登录快递员，防止越权拉取他人订单路由。
        // 必须放在下方 try 之外——那里的 catch(Exception) 会把异常吞成 400「路由信息查询失败」，越权应回 403。
        courierTaskAccess.checkOwner(pickupDispatchTaskDTO.getCourierId(), true);
        try {
            String orderId = String.valueOf(pickupDispatchTaskDTO.getOrderId());

            TransportOrderDTO transportOrderDTO = transportOrderFeign.findByOrderId(Long.valueOf(orderId));
            log.info("路由信息 TransportOrderDTO：{}", transportOrderDTO);
            if (transportOrderDTO == null) {
                return Result.error(404, "运单不存在");
            }

            List<TaskTransportDTO> transportTaskDTOs = transportTaskFeign.findAllByOrderIdOrTaskId(transportOrderDTO.getId(), null);
            if (transportTaskDTOs == null) {
                transportTaskDTOs = new ArrayList<>();
            }

            Set<Long> agencySet = new HashSet<>();
            agencySet.addAll(transportTaskDTOs.stream().map(TaskTransportDTO::getStartOrgId).filter(Objects::nonNull).collect(Collectors.toSet()));
            agencySet.addAll(transportTaskDTOs.stream().map(TaskTransportDTO::getEndOrgId).filter(Objects::nonNull).collect(Collectors.toSet()));

            CompletableFuture<Map<Long, OrgDTO>> orgMapFeture = CourierXfCompletableFuture.agencyMapFuture(orgFeign, null, agencySet, null);
            Map<Long, OrgDTO> orgMap = orgMapFeture.get();
            log.info("路由信息 AgencyMapFuture：{}", orgMap);

            List<CourierRouteDTO> routeArray = new ArrayList<>();

            transportTaskDTOs.stream().forEach(item -> {
                if (null != item.getActualPickUpTime()) {
                    // 修改点：orgMap 可能不含该机构 id，get 返回 null，先判空避免 NPE
                    OrgDTO startOrg = orgMap.get(item.getStartOrgId());
                    routeArray.add(CourierRouteDTO.builder()
                            .arrivalTime(item.getActualPickUpTime())
                            .agencyName("快递在【" + (startOrg != null ? startOrg.getName() : "") + "】已装车，准备发往下一站")
                            .build());
                }
                if (null != item.getActualArrivalTime()) {
                    // 修改点：orgMap 可能不含该机构 id，get 返回 null，先判空避免 NPE
                    OrgDTO endOrg = orgMap.get(item.getEndOrgId());
                    routeArray.add(CourierRouteDTO.builder()
                            .arrivalTime(item.getActualArrivalTime())
                            .agencyName("快递已到达【" + (endOrg != null ? endOrg.getName() : "") + "】")
                            .build());
                }
            });

            Collections.reverse(routeArray);
            routeArray.forEach(item -> {
                log.info("路由信息：{}", item);
            });
            return Result.ok().put("data", routeArray);
        } catch (Exception e) {
            // 不再吞异常返回空数组（前端会误判为"无路由"），明确返回 4xx 让前端感知失败
            log.error("路由查询失败 id={}", id, e);
            return Result.error(400, "路由信息查询失败");
        }
    }


    /**
     * 按订单真实地址 + 本次填写的货物信息预估运费。
     *
     * <p><b>不要把整单 DTO 回传给 orderMsg</b>：courier 侧序列化会把 LocalDateTime 写成
     * 「yyyy-MM-dd HH:mm:ss」，OMS 的 Jackson 按严格 ISO 解析直接 400 JSON parse error，
     * 结果 map 为空、金额被兜底成 20（2026-12-09 实测 totalPrice 恒返 20.00）。
     * 这里只用算价必需字段重建入参，并把「无 amount / 带 errorMsg」当失败上抛，不给假价格。</p>
     */
    private BigDecimal calculateTotalPrice(CourierMailingSaveDTO entity) {
        // 归属校验（唯一入口，C4 Step 2.3）：已存在取件任务时必须是本人任务；
        // 未分配任务的试算场景按放行处理（任务不存在不拒绝）
        courierTaskAccess.checkOwnerByOrder(entity.getOrderNumber(), PickupDispatchTaskType.PICKUP.getCode(), false);
        OrderDTO source = orderFeign.findById(entity.getOrderNumber());
        if (source == null || source.getId() == null) {
            throw new XfException("订单不存在：" + entity.getOrderNumber(), 400);
        }
        // 算价只依赖收发地址与货物重量，其余字段（时间、状态等）一律不传，避免格式不兼容
        OrderDTO priceQuery = new OrderDTO();
        priceQuery.setId(source.getId());
        priceQuery.setSenderAddress(source.getSenderAddress());
        priceQuery.setReceiverAddress(source.getReceiverAddress());
        priceQuery.setSenderProvinceId(source.getSenderProvinceId());
        priceQuery.setSenderCityId(source.getSenderCityId());
        priceQuery.setSenderCountyId(source.getSenderCountyId());
        priceQuery.setReceiverProvinceId(source.getReceiverProvinceId());
        priceQuery.setReceiverCityId(source.getReceiverCityId());
        priceQuery.setReceiverCountyId(source.getReceiverCountyId());
        priceQuery.setOrderCargoDto(buildOrderCargo(entity));
        Map map = orderFeign.getOrderMsg(priceQuery);
        if (map == null || map.get("amount") == null || map.containsKey("errorMsg")) {
            log.error("预估总价失败 orderNumber={}, map={}", entity.getOrderNumber(), map);
            throw new XfException("运费试算失败，请检查收发地址", 500);
        }
        return new BigDecimal(map.get("amount").toString());
    }

    private OrderCargoDto buildOrderCargo(CourierMailingSaveDTO entity) {
        OrderCargoDto cargoDto = new OrderCargoDto();
        cargoDto.setName(entity.getGoodsName());
        cargoDto.setGoodsTypeId(entity.getGoodsType());
        cargoDto.setWeight(new BigDecimal(entity.getGoodsWeight()));
        cargoDto.setQuantity(1);
        cargoDto.setTotalWeight(cargoDto.getWeight().multiply(new BigDecimal(cargoDto.getQuantity())));
        return cargoDto;
    }

    /**
     * 预估总价
     */
    @Operation(summary = "预估总价")
    @PostMapping("totalPrice")
    @ResponseBody
    public Result totalPrice(@RequestBody CourierMailingSaveDTO entity) {
        log.info("计算预估总价：{}", entity);
        return Result.ok().put("amount", calculateTotalPrice(entity));
    }

    /**
     * 配送环节异常上报（D-41 · 定案 T-3 · 2026-10-08 新增）
     *
     * <p>快递员在App 上主动上报破损/拒收/地址错误，<b>落库复用 itxinfei-logistics-netty 的
     * {@code iot_alarm_record}</b>——与 GPS 自动告警同表，按 alarmType 区分来源。</p>
     *
     * <p><b>入参遵循 D-46「类型 + 照片 + 备注」三要素</b>，由 itxinfei-logistics-netty 侧统一校验；
     * 无照片凭证的异常不予受理。</p>
     *
     * <p><b>上报人ID 由服务端从 token 取</b>（{@link RequestContext#getUserId()}），
     * 不接受前端传他人 ID——否则可冒名上报。</p>
     *
     * @param dto 异常上报入参
     * @return 落库后的告警记录（含 id 供前端追单）
     */
    @Operation(summary = "异常上报（破损/拒收/地址错误）")
    @ResponseBody
    @PostMapping("exception/report")
    public Result reportException(@RequestBody ExceptionReportFeignDTO dto) {
        String courierId = RequestContext.getUserId();
        if (dto == null) {
            return Result.error(400, "上报内容不能为空");
        }
        // 服务端覆盖上报人：绝不相信前端传入的 reporterId（防冒名上报）
        dto.setReporterId(courierId);
        // 上报人姓名从 BFF 自身 token-session 取（网关不注入 name 头，避免 HTTP 头 ISO-8859-1 乱码），
        // 经 body 透传给 netty（netty 侧无登录态，取该值落库）
        dto.setReporterName(currentUserName());
        dto.setCourier(true);
        Result result = exceptionReportFeign.report(dto, alarmInternalToken);
        log.info("快递员异常上报: courierId={}, type={}", courierId, dto.getExceptionType());
        return result;
    }

    /**
     * 取当前登录用户姓名（sa-token 会话键 "name"，由 AuthLoginService 写入）。
     * <p>取不到时返回 null：姓名是展示字段，缺失不阻断上报，绝不能因它导致业务失败。</p>
     */
    private String currentUserName() {
        try {
            Object name = StpUtil.getTokenSession().get("name");
            return name == null ? null : String.valueOf(name);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * work 实体 ID 为 Long，归属校验/事件等保持 String 签名，在调用边界安全转换（null 透传）。
     */
    private static String toIdString(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    /**
     * 外部传入 ID 的宽松解析：空串/非数字返回 null。
     * 替代裸 Long.valueOf(...)——后者遇脏入参直接 NumberFormatException，被 @SneakyThrows 打成 500。
     */
    private static Long toLongOrNull(String value) {
        return StringUtils.isBlank(value) ? null : IdUtils.parseOrNull(value.trim());
    }
}
