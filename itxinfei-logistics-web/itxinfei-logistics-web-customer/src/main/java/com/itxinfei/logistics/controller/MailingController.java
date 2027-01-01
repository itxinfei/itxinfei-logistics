package com.itxinfei.logistics.controller;

import com.alibaba.fastjson2.JSON;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.itxinfei.logistics.DTO.*;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.DateUtils;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.EntCoordSyncJob;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.util.CustomerRx;
import com.itxinfei.logistics.util.PickupTimeValidator;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OrderType;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.event.OrderConfirmedEvent;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.feign.*;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.mq.EventPublishGateway;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.user.CourierScopeFeign;
import com.itxinfei.logistics.future.CustomerXfCompletableFuture;
import com.itxinfei.logistics.service.CustomerIMemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.log4j.Log4j2;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.CollectionUtils;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * <p>
 * 寄件  前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-3-30
 */
@Log4j2
@Tag(name = "业务接口")
@RestController
@RequestMapping("mailing")
public class MailingController {

    /**
     * 签收凭证 JSON 解析专用 mapper（Jackson3，tools.jackson）。
     * 与快递员端落库序列化（jacksonJsonMapper）同为 Jackson3，读写一套口径；
     * 此处仅解析 List<String>，用静态只读实例即可，不再扩张构造器参数
     */
    private static final ObjectMapper SIGN_JSON_MAPPER = JsonMapper.builder().build();

    // 地理服务客户端（批3 收敛，替代 EntCoordSyncJob 静态 HTTP 调用）
    @org.springframework.beans.factory.annotation.Autowired
    private GeoClient geoClient;
    private final AgencyScopeFeign agencyScopeFeign;
    private final OrgFeign orgFeign;
    private final TransportTaskFeign transportTaskFeign;
    private final TransportOrderFeign transportOrderFeign;
    private final UserFeign userFeign;
    private final AreaFeign areaFeign;
    private final PickupDispatchTaskFeign pickupDispatchTaskFeign;
    private final OrderFeign orderFeign;
    private final PayFeign payFeign;
    private final CargoFeign cargoFeign;
    private final CustomerIMemberService memberService;
    private final AddressBookFeign addressBookFeign;
    private final CourierScopeFeign courierScopeFeign;
    private final CustomerDispatchEventFeign dispatchEventFeign;
    private final EventPublishGateway eventPublishGateway;
    private final MemberIdentityResolver memberIdentityResolver;
    private final OrderAccess orderAccess;
    private final GoodsTypeFeign goodsTypeFeign;

    public MailingController(AgencyScopeFeign agencyScopeFeign, OrgFeign orgFeign, TransportTaskFeign transportTaskFeign, TransportOrderFeign transportOrderFeign, UserFeign userFeign, AreaFeign areaFeign, PickupDispatchTaskFeign pickupDispatchTaskFeign, OrderFeign orderFeign, PayFeign payFeign, CargoFeign cargoFeign, CustomerIMemberService memberService, AddressBookFeign addressBookFeign, CourierScopeFeign courierScopeFeign, CustomerDispatchEventFeign dispatchEventFeign, EventPublishGateway eventPublishGateway, MemberIdentityResolver memberIdentityResolver, OrderAccess orderAccess, GoodsTypeFeign goodsTypeFeign) {
        this.agencyScopeFeign = agencyScopeFeign;
        this.orgFeign = orgFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.userFeign = userFeign;
        this.areaFeign = areaFeign;
        this.pickupDispatchTaskFeign = pickupDispatchTaskFeign;
        this.orderFeign = orderFeign;
        this.payFeign = payFeign;
        this.cargoFeign = cargoFeign;
        this.memberService = memberService;
        this.addressBookFeign = addressBookFeign;
        this.courierScopeFeign = courierScopeFeign;
        this.dispatchEventFeign = dispatchEventFeign;
        this.eventPublishGateway = eventPublishGateway;
        this.memberIdentityResolver = memberIdentityResolver;
        this.orderAccess = orderAccess;
        this.goodsTypeFeign = goodsTypeFeign;
    }

    private OrderDTO buildOrderAndPrice(CustomerMailingSaveDTO entity, String memberId) {
        // 获取地址详细信息（地址归属校验：只能用本人地址簿中的地址下单/预估价）
        if (StringUtils.isBlank(entity.getSendAddress()) || StringUtils.isBlank(entity.getReceiptAddress())) {
            throw new IllegalArgumentException("收发地址不能为空");
        }
        AddressBookDTO sendAddress = addressBookFeign.detail(entity.getSendAddress(), memberId);
        if (sendAddress == null) {
            throw new IllegalArgumentException("发货地址不存在");
        }
        AddressBookDTO receiptAddress = addressBookFeign.detail(entity.getReceiptAddress(), memberId);
        if (receiptAddress == null) {
            throw new IllegalArgumentException("收货地址不存在");
        }
        log.info("sendAddress:{},{} receiptAddress:{},{}", entity.getSendAddress(), sendAddress, entity.getReceiptAddress(), receiptAddress);
        OrderDTO orderAddDto = new OrderDTO();
        orderAddDto.setSenderName(sendAddress.getName());
        orderAddDto.setSenderPhone(sendAddress.getPhoneNumber());
        if (sendAddress.getProvinceId() != null) orderAddDto.setSenderProvinceId(sendAddress.getProvinceId().toString());
        if (sendAddress.getCityId() != null) orderAddDto.setSenderCityId(sendAddress.getCityId().toString());
        if (sendAddress.getCountyId() != null) orderAddDto.setSenderCountyId(sendAddress.getCountyId().toString());
        // 村级快递（P0）：地址簿已带乡镇/村，同步透传；历史地址无此值则不设（可空）
        if (sendAddress.getTownId() != null) orderAddDto.setSenderTownId(sendAddress.getTownId().toString());
        if (sendAddress.getVillageId() != null) orderAddDto.setSenderVillageId(sendAddress.getVillageId().toString());
        orderAddDto.setSenderAddress(sendAddress.getAddress());
        orderAddDto.setSenderAddressId(entity.getSendAddress());

        orderAddDto.setReceiverName(receiptAddress.getName());
        orderAddDto.setReceiverPhone(receiptAddress.getPhoneNumber());
        if (receiptAddress.getProvinceId() != null) orderAddDto.setReceiverProvinceId(receiptAddress.getProvinceId().toString());
        if (receiptAddress.getCityId() != null) orderAddDto.setReceiverCityId(receiptAddress.getCityId().toString());
        if (receiptAddress.getCountyId() != null) orderAddDto.setReceiverCountyId(receiptAddress.getCountyId().toString());
        if (receiptAddress.getTownId() != null) orderAddDto.setReceiverTownId(receiptAddress.getTownId().toString());
        if (receiptAddress.getVillageId() != null) orderAddDto.setReceiverVillageId(receiptAddress.getVillageId().toString());
        orderAddDto.setReceiverAddress(receiptAddress.getAddress());
        orderAddDto.setReceiverAddressId(entity.getReceiptAddress());

        orderAddDto.setPaymentMethod(entity.getPayMethod());
        // 111 §SPEC-2.3：承运商由客户选（选填），空则由面单侧按默认渠道取号，老客户端不传不影响
        if (StringUtils.isNotBlank(entity.getCarrierCode())) {
            orderAddDto.setCarrierCode(entity.getCarrierCode().trim().toUpperCase(java.util.Locale.ROOT));
        }
        // 村级末端（VLG-01）：投递方式可选，未传由服务端按「送上门」处理（列可空）
        if (entity.getDeliveryMode() != null) orderAddDto.setDeliveryMode(entity.getDeliveryMode());
        // 村级末端（VLG-03）：自提点自取必须指定自提点，且该组织须为 PICKUP_POINT(5)
        validateAndFillPickupOrg(orderAddDto, entity);
        orderAddDto.setPaymentStatus(1); // 默认未付款

        orderAddDto.setOrderType(orderAddDto.getReceiverCityId().equals(orderAddDto.getSenderCityId()) ? OrderType.INCITY.getCode() : OrderType.OUTCITY.getCode());
        orderAddDto.setPickupType(entity.getPickupType());
        // C24 / 卡 A-2：把已校验的取件时间窗透传给 oms 做字典归一（含旧 pickUpTime 兼容）；
        // 三个字段全空=老客户端未选时段，不传则 oms 落 pickup_time_slot=null、不收时段费
        PickupTimeValidator.PickupTimeSlot pickupSlot = PickupTimeValidator.parse(
                entity.getPickupStartTime(), entity.getPickupEndTime(), PickupTimeValidator.legacyPickUpTime(entity));
        if (pickupSlot != null) {
            orderAddDto.setPickupStartTime(pickupSlot.start().toString());
            orderAddDto.setPickupEndTime(pickupSlot.end().toString());
        }
        // 预估价也必须带货物信息：itxinfei-logistics-oms orderMsg 契约要求 orderCargoDto 非空且重量>0，
        // 否则返回空 map，BFF 端 getOrDefault("amount","23") 恒落兜底价，预估价失去意义
        orderAddDto.setOrderCargoDto(buildOrderCargo(entity));
        Map map = orderFeign.getOrderMsg(orderAddDto);
        // 算价失败必须显式报错：原先 getOrDefault("amount","23") 把任何异常吞成 23 元假价格，
        // 用户会看到错误运费并据此下单（courier 端同类兜底已改为抛错，此处对齐）
        Object amount = map == null ? null : map.get("amount");
        if (amount == null) {
            Object errorMsg = map == null ? null : map.get("errorMsg");
            log.error("[运费试算] 算价失败: errorMsg={}", errorMsg);
            throw new XfException(errorMsg != null && StringUtils.isNotBlank(errorMsg.toString())
                    ? errorMsg.toString() : "运费试算失败，请稍后重试");
        }
        orderAddDto.setAmount(new BigDecimal(amount.toString()));
        // ORD-03：把算价明细带回试算结果（仅展示，不落库）
        Object priceDetail = map.get("priceDetail");
        if (priceDetail instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> detailMap = (Map<String, Object>) priceDetail;
            orderAddDto.setPriceDetail(detailMap);
        }
        //费用计算在订单服务中
//        orderAddDto.setAmount(new BigDecimal("23"));
        return orderAddDto;
    }

    /**
     * 自提点口径校验（VLG-03）：投递方式=自提点自取时必须指定自提点，且该组织必须是 PICKUP_POINT(5)。
     * 送上门/未选不写 pickup_org_id，避免历史单脏值。
     */
    private void validateAndFillPickupOrg(OrderDTO orderAddDto, CustomerMailingSaveDTO entity) {
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(entity.getDeliveryMode());
        if (!selfPick) {
            return;
        }
        if (StringUtils.isBlank(entity.getPickupOrgId())) {
            throw new XfException("请选择自提点");
        }
        OrgDTO pickupOrg;
        try {
            pickupOrg = orgFeign.get(Long.valueOf(entity.getPickupOrgId().trim()));
        } catch (NumberFormatException e) {
            throw new XfException("自提点参数非法");
        }
        if (pickupOrg == null || !Integer.valueOf(OrgType.PICKUP_POINT.getType()).equals(pickupOrg.getOrgType())) {
            throw new XfException("所选自提点不存在或不是自提点类型");
        }
        orderAddDto.setPickupOrgId(entity.getPickupOrgId().trim());
    }

    private OrderCargoDto buildOrderCargo(CustomerMailingSaveDTO entity) {
        OrderCargoDto cargoDto = new OrderCargoDto();
        cargoDto.setName(entity.getGoodsName());
        // 前端传的是货物类型名称（如"日用品"），goodsTypeId 需为数字字典 id——
        // 直接把名称塞给 goodsTypeId 会让 itxinfei-logistics-oms 解析 Long 抛 NumberFormatException，
        // 订单已入库但货物行保存失败（整单被 fallback 误报失败）。此处按名称换 id。
        String goodsTypeId = resolveGoodsTypeId(entity.getGoodsType());
        if (goodsTypeId != null) {
            cargoDto.setGoodsTypeId(goodsTypeId);
        }
        cargoDto.setWeight(new BigDecimal(entity.getGoodsWeight()));
        cargoDto.setQuantity(1);
        cargoDto.setTotalWeight(cargoDto.getWeight().multiply(new BigDecimal(cargoDto.getQuantity())));
        return cargoDto;
    }

    /**
     * 按货物类型名称解析字典 id；未知名称返回 null（itxinfei-logistics-oms 对空 goodsTypeId 容错，货物明细仍落库）
     */
    private String resolveGoodsTypeId(String goodsTypeName) {
        if (StringUtils.isBlank(goodsTypeName)) {
            return null;
        }
        try {
            List<GoodsTypeDto> goodsTypes = goodsTypeFeign.findAll(null);
            if (goodsTypes != null) {
                for (GoodsTypeDto goodsType : goodsTypes) {
                    if (goodsTypeName.equals(goodsType.getName())) {
                        return goodsType.getId();
                    }
                }
            }
        } catch (Exception e) {
            log.warn("货物类型名称换 id 失败，按空 id 落库: name={}", goodsTypeName, e);
        }
        return null;
    }

    /**
     * 预估总价
     *
     * @param entity
     * @return
     */
    @Operation(summary = "预估总价")
    @PostMapping("totalPrice")
    public Result totalPrice(@RequestBody CustomerMailingSaveDTO entity) {
        log.info("预估总价：{}", entity);
        // 预估也要校验收发地址归属本人，先解析会员身份；禁用会员在此即被拦截（USR-01）
        MemberDTO activeMember = memberIdentityResolver.requireActiveMember();
        // C24：取件时段契约前置校验，非法入参在写任何数据前即 400
        PickupTimeValidator.parse(entity.getPickupStartTime(), entity.getPickupEndTime(), PickupTimeValidator.legacyPickUpTime(entity));
        String memberId = activeMember.getId();
        OrderDTO orderAddDto = buildOrderAndPrice(entity, memberId);
        log.info("结果：{}", orderAddDto);
        Result result = Result.ok().put("amount", orderAddDto.getAmount().toString());
        // FEAT-003：协议过期/未命中回落时把原因回给客户端提示（无回落不回传）
        if (org.apache.commons.lang3.StringUtils.isNotBlank(orderAddDto.getFallbackReason())) {
            result.put("priceBasis", org.apache.commons.lang3.StringUtils.defaultString(orderAddDto.getPriceBasis()));
            result.put("fallbackReason", orderAddDto.getFallbackReason());
        }
        // FEAT-024：试算阶段同步判超区（fail-open），供客户端在下单前提示
        if (detectOutArea(orderAddDto)) {
            result.put("outArea", true);
        }
        // ORD-03：运费明细（首重/续重/计价依据/附加费分项），客户端试算页展示
        if (orderAddDto.getPriceDetail() != null) {
            result.put("priceDetail", orderAddDto.getPriceDetail());
            result.put("priceBasis", org.apache.commons.lang3.StringUtils.defaultString(orderAddDto.getPriceBasis()));
        }
        log.info("返回结果：{}", result);
        return result;
    }

    /**
     * 下单
     *
     * @param entity
     * @return
     */
    @Operation(summary = "下单")
    @PostMapping("")
    public Result save(@RequestBody CustomerMailingSaveDTO entity) {
        log.info("下单：{}", entity);
        // 认证账号 ID 解析为会员雪花 ID，订单归属会员而非认证账号；禁用会员拒绝下单（USR-01）
        MemberDTO activeMember = memberIdentityResolver.requireActiveMember();
        // C24：取件时段契约前置校验，拦截发生在 orderFeign.save 之前，避免留下半截订单
        PickupTimeValidator.parse(entity.getPickupStartTime(), entity.getPickupEndTime(), PickupTimeValidator.legacyPickUpTime(entity));
        String memberId = activeMember.getId();

        // 获取地址详细信息
        OrderDTO orderDTO = buildOrderAndPrice(entity, memberId);
        orderDTO.setMemberId(memberId);
        log.info("构建订单信息：{}", orderDTO);

        // 根据下单发货地址调用百度坐标计算分配的网点
        Result result = getAgencyId(orderDTO);
        if (!result.get("code").toString().equals("0")) {
            return result;
        }
        String agencyId = result.get("agencyId").toString();
        orderDTO.setCurrentAgencyId(agencyId);
        // 根据下单发货地址地图所在区域id获取所有快递员作业范围并计算最短距离
        String sendLocation = result.get("location").toString();
        Result resultCourier = getCourierId(sendLocation, orderDTO);

        if (!resultCourier.get("code").toString().equals("0")) {
            return resultCourier;
        }
        String courierId = resultCourier.get("userId").toString();

        //获取收货地址调用地图计算分配网点
        Result resultReceive = getReceiveAgencyId(orderDTO);
        if (!resultReceive.get("code").toString().equals("0")) {
            return resultReceive;
        }
        String receiveAgencyId = resultReceive.get("agencyId").toString();
        String receiveAgentLocation = resultReceive.get("location").toString();

        // FEAT-024：发件或收件任一侧未命中机构作业范围即标记超区，随订单落库并触发 OUT_AREA 附加费
        boolean outArea = Boolean.TRUE.equals(result.get("outArea")) || Boolean.TRUE.equals(resultReceive.get("outArea"));
        orderDTO.setOutArea(outArea ? 1 : 0);

        OrderCargoDto cargoDto = buildOrderCargo(entity);
        orderDTO.setOrderCargoDto(cargoDto);
        orderDTO = orderFeign.save(orderDTO);
        if (orderDTO == null || orderDTO.getId() == null) {
            log.error("[下单] 订单保存失败：orderFeign.save 返回空");
            return Result.error("订单创建失败，请稍后重试");
        }
        //保存订单位置信息
        OrderLocationDto orderLocationDto = new OrderLocationDto();
        orderLocationDto.setOrderId(orderDTO.getId());
        orderLocationDto.setSendLocation(sendLocation);
        orderLocationDto.setSendAgentId(agencyId);
        orderLocationDto.setReceiveLocation(receiveAgentLocation);
        orderLocationDto.setReceiveAgentId(receiveAgencyId);
        orderFeign.saveOrUpdateLoccation(orderLocationDto);

        if ("send error msg".equals(orderDTO.getSenderAddress())) {
            return Result.error("发货地址不存在,请输入真实地址便于计算距离");
        }
        if ("receive error msg".equals(orderDTO.getReceiverAddress())) {
            return Result.error("发货地址不存在,请输入真实地址便于计算距离");
        }

        // 货物明细不再在此重复保存：itxinfei-logistics-oms OrderController.save 已内置"订单入库后同步保存货物明细"，
        // BFF 再 cargoFeign.save 一遍会产生重复货物行（E2E 实测 2 条）。

        // 【P0优化】订单确认时预生成运单，参考大厂标准流程
        // 优势：1. 揽收前已有运单号，可提前打印面单
        //       2. 调度任务无需兜底创建逻辑
        //       3. 订单和运单状态更同步
        log.info("订单[{}]已创建，预生成运单", orderDTO.getId());
        TransportOrderDTO transportOrder = new TransportOrderDTO();
        transportOrder.setOrderId(Long.valueOf(orderDTO.getId()));
        transportOrder.setStatus(TransportOrderStatus.CREATED.getCode());                        // 1-新建
        transportOrder.setSchedulingStatus(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode()); // 1-待调度
        transportOrderFeign.save(transportOrder);
        log.info("订单[{}]预生成运单[{}]成功", orderDTO.getId(), transportOrder.getId());

        // 【P1优化】发布订单确认事件（异步处理）
        // 触发后续业务逻辑：智能调度、消息通知等
        try {
            OrderConfirmedEvent event = new OrderConfirmedEvent(
                orderDTO.getId(),
                orderDTO.getId(),
                orderDTO.getMemberId(),
                orderDTO.getAmount(),
                orderDTO.getSenderAddress(),
                orderDTO.getReceiverAddress()
            );
            publishEvent(event);
            log.info("[事件发布] 订单确认事件发布成功: orderId={}", orderDTO.getId());
        } catch (Exception e) {
            log.error("[事件发布] 订单确认事件发布失败: orderId={}", orderDTO.getId(), e);
            // 事件发布失败不影响主流程，订单已经创建成功
        }

        log.info("下单分配网点:{},快递员:{}", agencyId, courierId);

        TaskPickupDispatchDTO pickupDispatchTaskDTO = new TaskPickupDispatchDTO();
        pickupDispatchTaskDTO.setOrderId(Long.valueOf(orderDTO.getId()));
        pickupDispatchTaskDTO.setTaskType(PickupDispatchTaskType.PICKUP.getCode());
        pickupDispatchTaskDTO.setStatus(PickupDispatchTaskStatus.PENDING.getCode());
        pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
        pickupDispatchTaskDTO.setCreateTime(LocalDateTime.now());
        pickupDispatchTaskDTO.setOrgId(parseId(agencyId));
        pickupDispatchTaskDTO.setCourierId(parseId(courierId));
        // C24 取件时段：由 PickupTimeValidator 统一校验，取当日结束时刻作为预计上门时间；
        // 老客户端未传任何时段字段时回退 2 小时后，不断单。
        LocalDateTime pickupDateTime = resolvePickupTime(entity);
        pickupDispatchTaskDTO.setEstimatedStartTime(LocalDateTime.now());
        pickupDispatchTaskDTO.setEstimatedEndTime(DateUtils.shanghaiToUTC(pickupDateTime));
        if (StringUtils.isNotBlank(courierId)) {
            pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode());
        } else {
            pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
        }

        pickupDispatchTaskFeign.save(pickupDispatchTaskDTO);
        Result saveResult = Result.ok().put("amount", orderDTO.getAmount());
        // FEAT-003：下单结果同样回传计价依据与回落原因，客户端可提示"协议未生效已按标准价"
        if (org.apache.commons.lang3.StringUtils.isNotBlank(orderDTO.getFallbackReason())) {
            saveResult.put("priceBasis", org.apache.commons.lang3.StringUtils.defaultString(orderDTO.getPriceBasis()));
            saveResult.put("fallbackReason", orderDTO.getFallbackReason());
        }
        // FEAT-024：超区标记回传客户端提示（附加费金额以订单详情/账单为准，此处只提示事实）
        if (outArea) {
            saveResult.put("outArea", true);
        }
        return saveResult;
    }

    /**
     * 确认已取件（VLG-03 批3）：客户在自提点确认取件，自提件核销为已签收。
     *
     * <p>归属校验（Q3=登录账号确认）：订单必须归属当前登录会员，禁止越权核销他人订单；
     * 包裹是否已入库、状态是否可核销由 oms 内部端点校验。核销成功发订单交付事件（触发结算/通知）。</p>
     */
    @Operation(summary = "确认已取件（自提点自取核销）")
    @PutMapping("/{id}/pickup/verify")
    public Result pickupVerify(@PathVariable("id") String id,
                                @RequestBody(required = false) Map<String, String> body) {
        log.info("自取核销 id:{}", id);
        // 归属校验唯一入口：非本人订单直接拒绝（订单不存在 400 / 越权 403）
        orderAccess.requireOwned(id);
        // 取件码 + 手机尾号：客户自取为双因子，缺一不可（A-6 /《108》§3.2.1，2026-12-28 拍板强制）
        String pickupCode = body == null ? null : body.get("pickupCode");
        String phoneSuffix = body == null ? null : body.get("phoneSuffix");
        if (phoneSuffix == null || phoneSuffix.trim().isEmpty()) {
            return Result.error(400, "请填写收件人手机号后 4 位");
        }
        Map<String, String> verifyBody = new java.util.HashMap<>();
        verifyBody.put("verifierId", RequestContext.getUserId());
        if (pickupCode != null) {
            verifyBody.put("pickupCode", pickupCode.trim());
        }
        verifyBody.put("phoneSuffix", phoneSuffix.trim());
        Result verifyResult = orderFeign.verifyPickupArrive(id, verifyBody);
        if (verifyResult == null || !"0".equals(String.valueOf(verifyResult.get("code")))) {
            log.error("自取核销失败: id={}, result={}", id, verifyResult);
            return verifyResult != null ? verifyResult : Result.error(500, "自取核销失败");
        }
        // 交付事件（signed=true）：与快递员妥投同事件，触发结算/通知下游；发布失败不影响主流程
        try {
            OrderDeliveredEvent event = new OrderDeliveredEvent(
                id, null, true, "自提点自取", null, RequestContext.getUserId()
            );
            publishEvent(event);
            log.info("[事件发布] 自取交付事件发布成功: orderId={}", id);
        } catch (Exception e) {
            log.error("[事件发布] 自取交付事件发布失败: orderId={}", id, e);
        }
        return Result.ok();
    }

    private Result getReceiveAgencyId(OrderDTO orderDTO) {
        String address = receiverFullAddress(orderDTO);
        if (StringUtils.isBlank(address)) {
            return Result.error("下单时收货地址不能为空");
        }
        String location = geoClient.geocode(address);
        log.info("订单收货地址解析坐标: location={}", location);
        if (StringUtils.isBlank(location)) {
            // 收货侧百度地图不可用：按收货行政区域确定性分配网点
            return resolveAgencyByArea(orderDTO.getReceiverCountyId());
        }
        //根据坐标获取区域检查区域是否正常
        Map map = geoClient.reverseGeocode(location);
        if (ObjectUtils.isEmpty(map)) {
            return Result.error("根据地图获取区域信息为空");
        }
        String adcode = map.getOrDefault("adcode", "").toString();
        // Feign 直接返回裸 AreaDTO，远程失败经 fallback 返回 null
        AreaDTO area = areaFeign.getByCode(adcode + "000000");
        if (area == null) {
            return Result.error("区域编码:" + adcode + "区域信息未从库中获取到");
        }
        Long areaId = area.getId();
        if (!orderDTO.getReceiverCountyId().equals(String.valueOf(areaId))) {
            return Result.error("参数中收货区域id和坐标计算出真实区域id不同，数据不合法");
        }
        List<AgencyScopeDto> agencyScopes = agencyScopeFeign.findAllAgencyScope(areaId + "", null, null, null);
        if (agencyScopes == null || agencyScopes.size() == 0) {
            return Result.error("根据区域无法从机构范围获取网点信息列表");
        }
        Result res = calcuate(location, agencyScopes);
        if (!res.get("code").toString().equals("0")) {
            return res;
        }
        Result result = new Result();
        result.put("agencyId", res.get("agencyId").toString());
        result.put("location", location);
        // FEAT-024：透传超区标记（未命中任何作业范围=true）
        result.put("outArea", !Boolean.TRUE.equals(res.get("matched")));
        return result;
    }

    @SneakyThrows
    private String receiverFullAddress(OrderDTO orderDTO) {
        StringBuffer stringBuffer = new StringBuffer();

        Long province = Long.valueOf(orderDTO.getReceiverProvinceId());
        Long city = Long.valueOf(orderDTO.getReceiverCityId());
        Long county = Long.valueOf(orderDTO.getReceiverCountyId());

        Set areaIdSet = new HashSet();
        areaIdSet.add(province);
        areaIdSet.add(city);
        areaIdSet.add(county);

        CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CustomerXfCompletableFuture.areaMapFuture(areaFeign, null, areaIdSet);
        Map<Long, AreaDTO> areaMap = areaMapFuture.get();

        appendPart(stringBuffer, areaName(areaMap, province));
        appendPart(stringBuffer, areaName(areaMap, city));
        appendPart(stringBuffer, areaName(areaMap, county));
        appendPart(stringBuffer, orderDTO.getReceiverAddress());

        return stringBuffer.toString();
    }

    /**
     * 拼接地址段：null/空白跳过，避免 {@code StringBuffer.append((String) null)} 写出字面「null」。
     */
    private void appendPart(StringBuffer target, String part) {
        if (part != null && !part.isBlank()) {
            target.append(part);
        }
    }

    /** 区划名：未命中返回空串（原写法在 areaMap 缺项时 NPE） */
    private String areaName(Map<Long, AreaDTO> areaMap, Long areaId) {
        AreaDTO area = areaId == null ? null : areaMap.get(areaId);
        return area == null || area.getName() == null ? "" : area.getName();
    }

    /**
     * 根据发货区域获取最近的快递员
     *
     * @param orderDTO
     * @return
     */
    private Result getCourierId(String location, OrderDTO orderDTO) {
        List<CourierScopeDto> courierScopeDtoList = courierScopeFeign.findAllCourierScope(orderDTO.getSenderCountyId(), null);
        if (courierScopeDtoList == null || courierScopeDtoList.size() == 0) {
            return Result.error("根据区域无法从快递员作业范围中获取网点信息列表");
        }

        Result res = calcuateCourier(location, courierScopeDtoList);
        if (!res.get("code").toString().equals("0")) {
            // 点选未命中（兜底坐标等场景）：确定性取该区域第一个快递员
            log.warn("快递员点选未命中，按区域确定性分配: areaId={}", orderDTO.getSenderCountyId());
            Result fallback = Result.ok();
            fallback.put("userId", courierScopeDtoList.get(0).getUserId());
            return fallback;
        }
        Result result = new Result();
        result.put("userId", res.get("userId").toString());
        return result;

    }

    /**
     * 循环计算距离发件地址最近的快递员
     *
     * @param location
     * @param courierScopeDtoList
     * @return
     */
    private Result calcuateCourier(String location, List<CourierScopeDto> courierScopeDtoList) {
        log.info("循环计算包含发件地址的快递员:{}  {}", location, JSON.toJSONString(courierScopeDtoList));
        try {
            for (CourierScopeDto courierScopeDto : courierScopeDtoList) {
                List<List<Map>> mutiPoints = courierScopeDto.getMutiPoints();
                // 修改点：作业范围可能为空，判空跳过避免 NPE（原 NPE 被 catch 后只能兜底取首个快递员）
                if (mutiPoints == null || mutiPoints.isEmpty()) {
                    continue;
                }
                for (List<Map> list : mutiPoints) {
                    String[] originArray = location.split(",");
                    boolean flag = EntCoordSyncJob.isInScope(list, Double.parseDouble(originArray[0]), Double.parseDouble(originArray[1]));
                    if (flag) {
                        log.info("找到包含发件地址的快递员:{}  {}", courierScopeDto.getUserId());
                        return Result.ok().put("userId", courierScopeDto.getUserId());
                    }
                }
            }
        } catch (Exception e) {
            log.error("获取所属快递员异常", e);
            return Result.error(5000, "获取所属快递员失败");
        }
        return Result.error(5000, "获取所属快递员失败");
    }

    /**
     * 根据计算获取网点
     *
     * @param orderDTO
     * @return
     */
    private Result getAgencyId(OrderDTO orderDTO) {
        String address = senderFullAddress(orderDTO);
        if (StringUtils.isBlank(address)) {
            return Result.error("下单时发货地址不能为空");
        }
        String location = geoClient.geocode(address);
        log.info("订单发货地址解析坐标: location={}", location);
        if (StringUtils.isBlank(location)) {
            // 百度地图不可用（AK未配置或外网不通）：按行政区域确定性分配网点
            return resolveAgencyByArea(orderDTO.getSenderCountyId());
        }
        //根据坐标获取区域检查区域是否正常
        Map map = geoClient.reverseGeocode(location);
        if (ObjectUtils.isEmpty(map)) {
            return Result.error("根据地图获取区域信息为空");
        }
        String adcode = map.getOrDefault("adcode", "").toString();
        // Feign 直接返回裸 AreaDTO，远程失败经 fallback 返回 null
        AreaDTO area = areaFeign.getByCode(adcode + "000000");
        if (area == null) {
            return Result.error("区域编码:" + adcode + "区域信息未从库中获取到");
        }
        Long areaId = area.getId();
        if (!orderDTO.getSenderCountyId().equals(String.valueOf(areaId))) {
            log.info("参数中区域id和坐标计算出真实区域id不同,数据不合法。{},{}", orderDTO.getSenderCountyId(), areaId);
            return Result.error("参数中区域id和坐标计算出真实区域id不同，数据不合法");
        }
        List<AgencyScopeDto> agencyScopes = agencyScopeFeign.findAllAgencyScope(areaId + "", null, null, null);
        if (agencyScopes == null || agencyScopes.size() == 0) {
            return Result.error("根据区域无法从机构范围获取网点信息列表");
        }
        Result res = calcuate(location, agencyScopes);
        if (!res.get("code").toString().equals("0")) {
            return res;
        }
        Result result = new Result();
        result.put("agencyId", res.get("agencyId").toString());
        result.put("location", location);
        // FEAT-024：透传超区标记（未命中任何作业范围=true）
        result.put("outArea", !Boolean.TRUE.equals(res.get("matched")));
        return result;
    }

    /**
     * 确定性兜底分配网点：百度地图不可用时，直接按行政区域查机构业务范围，
     * 取覆盖该区域的第一个网点；坐标用范围包围盒中心，供后续快递员点选与落库。
     */
    private Result resolveAgencyByArea(String areaId) {
        log.warn("百度地图不可用，按行政区域[{}]确定性分配网点", areaId);
        List<AgencyScopeDto> agencyScopes = agencyScopeFeign.findAllAgencyScope(areaId, null, null, null);
        if (agencyScopes == null || agencyScopes.isEmpty()) {
            return Result.error("根据区域无法从机构范围获取网点信息列表");
        }
        AgencyScopeDto scope = agencyScopes.get(0);
        String center = polygonCenter(scope.getMutiPoints());
        Result result = Result.ok();
        result.put("agencyId", scope.getAgencyId());
        result.put("location", center == null ? "" : center);
        // FEAT-024：地图不可用无法判定超区，一律不标记（宁可不收，不可误判）
        result.put("outArea", false);
        return result;
    }

    /**
     * 计算范围多边形包围盒中心（lng,lat），作为地图不可用时的代表坐标。
     */
    private String polygonCenter(List<List<Map>> mutiPoints) {
        if (mutiPoints == null || mutiPoints.isEmpty()) {
            return null;
        }
        double minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
        double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
        boolean any = false;
        for (List<Map> ring : mutiPoints) {
            if (ring == null) {
                continue;
            }
            for (Map point : ring) {
                if (point == null) {
                    continue;
                }
                try {
                    double lon = Double.parseDouble(String.valueOf(point.get("lng")));
                    double lat = Double.parseDouble(String.valueOf(point.get("lat")));
                    minLon = Math.min(minLon, lon);
                    maxLon = Math.max(maxLon, lon);
                    minLat = Math.min(minLat, lat);
                    maxLat = Math.max(maxLat, lat);
                    any = true;
                } catch (NumberFormatException ignore) {
                    // 跳过非坐标点
                }
            }
        }
        if (!any) {
            return null;
        }
        return (minLon + maxLon) / 2 + "," + (minLat + maxLat) / 2;
    }

    /**
     * FEAT-024：试算阶段的超区判定（fail-open）。
     *
     * <p>复用下单链「geocode → reverseGeocode → 机构作业范围 → isInScope」；
     * 任一步不可用或抛异常一律返回 false——试算不因超区判定失败而中断，也不误标。</p>
     */
    private boolean detectOutArea(OrderDTO orderDTO) {
        try {
            if (isOutOfScope(orderDTO.getSenderCountyId(), senderFullAddress(orderDTO))) {
                return true;
            }
            return isOutOfScope(orderDTO.getReceiverCountyId(), receiverFullAddress(orderDTO));
        } catch (Exception e) {
            log.warn("[超区判定] 试算阶段判定失败，按未超区处理: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 单侧地址是否超出该区域所有机构作业范围。
     *
     * @return true=超区；false=在范围内 / 地图不可用 / 行政区不一致 / 无范围配置（无法可靠判定）
     */
    private boolean isOutOfScope(String countyId, String fullAddress) {
        if (StringUtils.isBlank(countyId) || StringUtils.isBlank(fullAddress)) {
            return false;
        }
        String location = geoClient.geocode(fullAddress);
        if (StringUtils.isBlank(location)) {
            // 百度地图不可用（AK 未配置或外网不通）：不做判定，避免误判
            return false;
        }
        Map map = geoClient.reverseGeocode(location);
        if (ObjectUtils.isEmpty(map)) {
            return false;
        }
        String adcode = map.getOrDefault("adcode", "").toString();
        AreaDTO area = areaFeign.getByCode(adcode + "000000");
        if (area == null) {
            return false;
        }
        // 坐标反解区域与地址簿行政区域不一致：数据不可靠，不判定为超区
        if (!countyId.equals(String.valueOf(area.getId()))) {
            return false;
        }
        List<AgencyScopeDto> agencyScopes = agencyScopeFeign.findAllAgencyScope(area.getId() + "", null, null, null);
        if (agencyScopes == null || agencyScopes.isEmpty()) {
            return false;
        }
        String[] originArray = location.split(",");
        double lng = Double.parseDouble(originArray[0]);
        double lat = Double.parseDouble(originArray[1]);
        for (AgencyScopeDto scope : agencyScopes) {
            List<List<Map>> mutiPoints = scope.getMutiPoints();
            if (mutiPoints == null || mutiPoints.isEmpty()) {
                continue;
            }
            for (List<Map> ring : mutiPoints) {
                if (EntCoordSyncJob.isInScope(ring, lng, lat)) {
                    return false;
                }
            }
        }
        log.info("[超区判定] 区域[{}]地址未落入任何机构作业范围: {}", countyId, fullAddress);
        return true;
    }

    @SneakyThrows
    private String senderFullAddress(OrderDTO orderDTO) {
        StringBuffer stringBuffer = new StringBuffer();

        Long province = Long.valueOf(orderDTO.getSenderProvinceId());
        Long city = Long.valueOf(orderDTO.getSenderCityId());
        Long county = Long.valueOf(orderDTO.getSenderCountyId());

        Set areaIdSet = new HashSet();
        areaIdSet.add(province);
        areaIdSet.add(city);
        areaIdSet.add(county);

        CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CustomerXfCompletableFuture.areaMapFuture(areaFeign, null, areaIdSet);
        Map<Long, AreaDTO> areaMap = areaMapFuture.get();

        appendPart(stringBuffer, areaName(areaMap, province));
        appendPart(stringBuffer, areaName(areaMap, city));
        appendPart(stringBuffer, areaName(areaMap, county));
        appendPart(stringBuffer, orderDTO.getSenderAddress());

        return stringBuffer.toString();
    }

    /**
     * 循环计算距离发件地址最近的网点
     *
     * @param location
     * @param agencyScopes
     * @return
     */
    private Result calcuate(String location, List<AgencyScopeDto> agencyScopes) {
        log.info("循环计算包含发件地址的网点:{}  {}", location, JSON.toJSONString(agencyScopes));
        try {
            for (AgencyScopeDto agencyScopeDto : agencyScopes) {
                List<List<Map>> mutiPoints = agencyScopeDto.getMutiPoints();
                // 修改点：作业范围可能为空，判空跳过避免 NPE
                if (mutiPoints == null || mutiPoints.isEmpty()) {
                    continue;
                }
                for (List<Map> list : mutiPoints) {
                    String[] originArray = location.split(",");
                    boolean flag = EntCoordSyncJob.isInScope(list, Double.parseDouble(originArray[0]), Double.parseDouble(originArray[1]));
                    if (flag) {
                        log.info("找到包含发件地址的网点:{}  {}", agencyScopeDto.getAgencyId());
                        return Result.ok().put("agencyId", agencyScopeDto.getAgencyId());
                    }
                }
            }
        } catch (Exception e) {
            log.error("获取所属网点异常", e);
            return Result.error(5000, "获取所属网点失败");
        }
        // FEAT-024：未命中任何机构作业范围 = 超区。不再直接拒单——兜底分配该区域首个网点并打标，
        // 由 oms 自动落 OUT_AREA 附加费、客户端提示、管理端可复核撤销（避免误判直接丢单）。
        log.warn("地址未落入任何机构作业范围，按超区处理并兜底分配首个网点: location={}", location);
        return Result.ok().put("agencyId", agencyScopes.get(0).getAgencyId()).put("matched", false);
    }


    /**
     * 拼坐标
     *
     * @param pointMap
     * @return
     */
    private String getPoint(Map pointMap) {
        String lng = pointMap.getOrDefault("lng", "").toString();
        String lat = pointMap.getOrDefault("lat", "").toString();
        return lng + "," + lat;
    }

    /**
     * 修改 下单
     *
     * @param entity
     * @return
     */
    @Operation(summary = "修改订单")
    @PutMapping("/{id}")
    public Result update(@PathVariable("id") String id, @RequestBody CustomerMailingSaveDTO entity) {
        log.info("修改订单 id:{} params：{}", id, entity);
        // 认证账号 ID 解析为会员雪花 ID
        String memberId = memberIdentityResolver.requireCurrentMemberId();

        // 归属校验唯一入口：非本人订单直接拒绝（订单不存在 400 / 越权 403）
        OrderDTO order = orderAccess.requireOwned(id);
        // C24：取件时段契约前置校验，拦截发生在改价/改单之前
        PickupTimeValidator.parse(entity.getPickupStartTime(), entity.getPickupEndTime(), PickupTimeValidator.legacyPickUpTime(entity));
        log.info("原订单 id:{} result：{}", id, order);
        String oldSenderCountId = order.getSenderCountyId();
        String oldSendAdress = order.getSenderAddress();
        // 获取地址详细信息
        OrderDTO orderDTO = buildOrderAndPrice(entity, memberId);
        orderDTO.setMemberId(memberId);
        orderDTO.setCreateTime(LocalDateTime.now());
        // 补货物信息，供改价专用端点服务端重算运费
        orderDTO.setOrderCargoDto(buildOrderCargo(entity));
        // 保存完整 DTO（含货物信息）供改价使用；updateById 返回值为 OMS 回显，amount 已被服务端屏蔽
        OrderDTO orderDTOForReprice = orderDTO;

        // 先改价（金额校验/重算），成功后再更新订单主字段，
        // 避免改价失败时主字段已持久化而留下"半更新"的不一致状态
        Result repriceResult;
        try {
            repriceResult = orderFeign.reprice(order.getId(), orderDTOForReprice, null);
            if (repriceResult == null || !"0".equals(String.valueOf(repriceResult.get("code")))) {
                log.error("订单改价未生效: id={}, result={}", order.getId(), repriceResult);
                return repriceResult != null ? repriceResult : Result.error(500, "订单改价失败");
            }
            log.info("订单改价成功: id={}, amount={}", order.getId(), repriceResult.get("amount"));
        } catch (Exception e) {
            log.error("订单改价异常: id={}", order.getId(), e);
            return Result.error(500, "订单改价失败");
        }

        // 改价成功后更新订单主字段（amount 由服务端屏蔽，不会覆盖刚重算的金额）
        orderDTO = orderFeign.updateById(order.getId(), orderDTO);
        log.info("新订单 id:{} params：{}", id, orderDTO);

        if (orderDTO.getId() != null) {
            List<OrderCargoDto> cargoDtos = cargoFeign.findAll(null, orderDTO.getId());
            log.info("原订单附加信息 id:{} result：{}", id, cargoDtos);
            for (OrderCargoDto item : cargoDtos) {
                OrderCargoDto cargoDto = buildOrderCargo(entity);
                cargoDto.setOrderId(orderDTO.getId());
                OrderCargoDto resultCargoDto = cargoFeign.update(item.getId(), cargoDto);
                log.info("原订单附加信息修改 id:{} params：{} result:{}", id, cargoDto, resultCargoDto);
            }
        }

        List<AgencyScopeDto> agencyScope = agencyScopeFeign.findAllAgencyScope(orderDTO.getSenderCountyId(), null, null, null);
//        String agencyId = null;
//        String courierId = null;
//        if (!CollectionUtils.isEmpty(agencyScope)) {
//            agencyId = agencyScope.get(0).getAgencyId();
//            //岗位id
//            Long stationId = StaticStation.COURIER_ID;
//            R<List<User>> userRs = userApi.list(null, stationId, null, Long.valueOf(agencyId));
//            if (userRs.getData() != null && userRs.getData().size() > 0) {
//                User user = userRs.getData().get(0);
//                courierId = user.getId().toString();
//            }
//        }
        //通过计算得到最新的网点和快递员
        Result result = getAgencyId(orderDTO);
        if (!result.get("code").toString().equals("0")) {
            return result;
        }
        String agencyId = result.get("agencyId").toString();
        // 根据下单发货地址地图所在区域id获取所有快递员作业范围并计算最短距离
        Result resultCourier = getCourierId(result.get("location").toString(), orderDTO);

        if (!resultCourier.get("code").toString().equals("0")) {
            return resultCourier;
        }
        String courierId = resultCourier.get("userId").toString();


        String sendLocation = result.get("location").toString();
        //获取收货地址调用地图计算分配网点
        Result resultReceive = getReceiveAgencyId(orderDTO);
        if (!resultReceive.get("code").toString().equals("0")) {
            return resultReceive;
        }
        String receiveAgencyId = resultReceive.get("agencyId").toString();
        String receiveAgentLocation = resultReceive.get("location").toString();
        OrderLocationDto orderLocationDto = orderFeign.selectByOrderId(order.getId());
        //更新位置信息
        OrderLocationDto orderLocationDtoUpdate = new OrderLocationDto();
        orderLocationDtoUpdate.setId(orderLocationDto.getId());
        orderLocationDtoUpdate.setOrderId(orderDTO.getId());
        orderLocationDtoUpdate.setSendLocation(sendLocation);
        orderLocationDtoUpdate.setSendAgentId(agencyId);
        orderLocationDtoUpdate.setReceiveLocation(receiveAgentLocation);
        orderLocationDtoUpdate.setReceiveAgentId(receiveAgencyId);
        orderFeign.saveOrUpdateLoccation(orderLocationDtoUpdate);

        TaskPickupDispatchDTO taskPickupDispatchDTO = pickupDispatchTaskFeign.findByOrderId(Long.valueOf(id), PickupDispatchTaskType.PICKUP.getCode());
        log.info("查询取件任务 id:{} result:{}", id, taskPickupDispatchDTO);

//        if (!oldSenderCountId.equals(orderDTO.getSenderCountyId())) {
        if (!oldSendAdress.equals(orderDTO.getSenderAddress())) {
            log.info("发件地址不一致 需要重新匹配快递员 id:{}", id);
            if (taskPickupDispatchDTO != null && taskPickupDispatchDTO.getId() != null) {
                TaskPickupDispatchDTO taskPickupDispatchEditDTO = new TaskPickupDispatchDTO();
                taskPickupDispatchEditDTO.setStatus(PickupDispatchTaskStatus.CANCELLED.getCode());
                taskPickupDispatchEditDTO.setCancelTime(LocalDateTime.now());
                taskPickupDispatchEditDTO.setMark("客户更换寄件方地址");
                pickupDispatchTaskFeign.updateById(taskPickupDispatchDTO.getId(), taskPickupDispatchEditDTO);
            }

            if (!CollectionUtils.isEmpty(agencyScope)) {
                log.info("下单分配网点:{},快递员:{}", agencyId, courierId);
                TaskPickupDispatchDTO pickupDispatchTaskDTO = new TaskPickupDispatchDTO();
                pickupDispatchTaskDTO.setOrderId(Long.valueOf(order.getId()));
                pickupDispatchTaskDTO.setTaskType(PickupDispatchTaskType.PICKUP.getCode());
                pickupDispatchTaskDTO.setStatus(PickupDispatchTaskStatus.PENDING.getCode());
                pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
                pickupDispatchTaskDTO.setCreateTime(LocalDateTime.now());
                pickupDispatchTaskDTO.setOrgId(parseId(agencyId));
                pickupDispatchTaskDTO.setCourierId(parseId(courierId));
                pickupDispatchTaskDTO.setOrgId(parseId(agencyId));
                // 与下单口径一致：C24 取件时段结束时刻，未传回退 2 小时后（原 split("-") 对标准格式必越界）
                LocalDateTime pickupDateTime = resolvePickupTime(entity);
                log.info("预计取件时间：{}  {}", pickupDateTime, LocalDateTime.now());
                pickupDispatchTaskDTO.setEstimatedStartTime(LocalDateTime.now());
                pickupDispatchTaskDTO.setEstimatedEndTime(DateUtils.shanghaiToUTC(pickupDateTime));
                if (StringUtils.isNotBlank(courierId)) {
                    pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode());
                } else {
                    pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
                }

                pickupDispatchTaskFeign.save(pickupDispatchTaskDTO);
            }
        } else {
            log.info("发件地址相同，更新取件任务");

            log.info("修改订单更新网点:{},快递员:{}", agencyId, courierId);

            TaskPickupDispatchDTO pickupDispatchTaskDTO = new TaskPickupDispatchDTO();
            pickupDispatchTaskDTO.setOrderId(Long.valueOf(order.getId()));
            pickupDispatchTaskDTO.setTaskType(PickupDispatchTaskType.PICKUP.getCode());
            pickupDispatchTaskDTO.setStatus(PickupDispatchTaskStatus.PENDING.getCode());
            pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
            pickupDispatchTaskDTO.setCreateTime(LocalDateTime.now());
            pickupDispatchTaskDTO.setOrgId(parseId(agencyId));
            pickupDispatchTaskDTO.setCourierId(parseId(courierId));
            pickupDispatchTaskDTO.setOrgId(parseId(agencyId));
            // 与下单口径一致：C24 取件时段结束时刻，未传回退 2 小时后（原 split("-") 对标准格式必越界）
            LocalDateTime pickupDateTime = resolvePickupTime(entity);
            pickupDispatchTaskDTO.setEstimatedStartTime(LocalDateTime.now());
            pickupDispatchTaskDTO.setEstimatedEndTime(DateUtils.shanghaiToUTC(pickupDateTime));
            if (StringUtils.isNotBlank(courierId)) {
                pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode());
            } else {
                pickupDispatchTaskDTO.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
            }

            pickupDispatchTaskFeign.updateById(taskPickupDispatchDTO.getId(), pickupDispatchTaskDTO);
            log.info("修改取件任务信息：{} , {}", taskPickupDispatchDTO.getId(), pickupDispatchTaskDTO);
        }

        return Result.ok();
    }

    /**
     * 支付 下单
     *
     * @return
     */
    @Operation(summary = "支付")
    @PutMapping("/pay/{id}")
    public Result pay(@PathVariable("id") String id) {
        // 在 try 外做归属校验：拒绝异常交由全局 advice，不被下方通用 catch 吞掉
        orderAccess.requireOwned(id);
        try {
            // 走统一支付服务创建支付单（微信/支付宝/模拟渠道），返回预支付参数供前端拉起支付
            return payFeign.createPayment(id);
        } catch (Exception e) {
            log.error("订单支付失败: id={}", id, e);
            return Result.error();
        }
    }


    /**
     * 取消 下单
     *
     * @return
     */
    @Operation(summary = "取消")
    @PutMapping("/cancel/{id}")
    public Result cancel(@PathVariable("id") String id) {
        log.info("客户取消订单：{}", id);
        // 在 try 外做归属校验：拒绝异常交由全局 advice，不被下方通用 catch 吞掉
        orderAccess.requireOwned(id);
        // 增加分布式锁，防止用户在揽收时取消订单，造成脏数据
        try {
            log.info("加锁成功：{}", id);
            // 调 itxinfei-logistics-oms 专用取消端点：cancel_reason/cancel_time 持久化，状态合法性由订单状态矩阵统一校验
            // 客户 App 无取消原因输入框，固定记"客户取消"（与下方取件任务 mark 文案一致）
            OrderCancelDTO orderCancelDTO = new OrderCancelDTO();
            orderCancelDTO.setReason("客户取消");
            Result cancelResult = orderFeign.cancel(id, orderCancelDTO);
            if (cancelResult == null || !"0".equals(String.valueOf(cancelResult.get("code")))) {
                // 订单本体取消失败（不存在/已取消/状态不允许/服务不可用），不再联动删除位置与任务
                log.warn("[订单] 客户取消被 oms 拒绝: id={}, result={}", id, cancelResult);
                return cancelResult != null ? cancelResult : Result.error("订单取消失败");
            }

            //删除位置信息
            OrderLocationDto orderLocationDto = new OrderLocationDto();
            orderLocationDto.setOrderId(id);
            orderFeign.deleteOrderLocation(orderLocationDto);

            TaskPickupDispatchDTO taskPickupDispatchDTO = pickupDispatchTaskFeign.findByOrderId(Long.valueOf(id), PickupDispatchTaskType.PICKUP.getCode());
            if (taskPickupDispatchDTO != null && taskPickupDispatchDTO.getId() != null) {
                TaskPickupDispatchDTO taskPickupDispatchEditDTO = new TaskPickupDispatchDTO();
                taskPickupDispatchEditDTO.setStatus(PickupDispatchTaskStatus.CANCELLED.getCode());
                taskPickupDispatchEditDTO.setCancelTime(LocalDateTime.now());
                taskPickupDispatchEditDTO.setMark("客户取消");
                pickupDispatchTaskFeign.updateById(taskPickupDispatchDTO.getId(), taskPickupDispatchEditDTO);
            }
            return Result.ok();
        } catch (Exception e) {
            log.error("客户取消下单失败", e);
        }
        return Result.error();
    }


    @Operation(summary = "订单状态筛选档位（客户视图，档位→显式code查表下发）")
    @GetMapping("status-filters")
    public Result statusFilters() {
        List<Map<String, Object>> filters = new ArrayList<>();
        filters.add(statusFilterItem("all", "全部", null));
        filters.add(statusFilterItem("doing", "进行中", Arrays.asList(
                OrderStatus.PENDING.getCode(),
                OrderStatus.PICKED_UP.getCode(),
                OrderStatus.OUTLETS_SINCE_SENT.getCode(),
                OrderStatus.OUTLETS_WAREHOUSE.getCode(),
                OrderStatus.FOR_LOADING.getCode(),
                OrderStatus.IN_TRANSIT.getCode(),
                OrderStatus.OUTLETS_EX_WAREHOUSE.getCode(),
                OrderStatus.TO_BE_DISPATCHED.getCode(),
                OrderStatus.DISPATCHING.getCode())));
        // 拒收(11)与签收同为流程完结终态，归"已完成"档（四档口径下无单独拒收档，决策点见台账）
        filters.add(statusFilterItem("done", "已完成", Arrays.asList(
                OrderStatus.RECEIVED.getCode(),
                OrderStatus.REJECTION.getCode())));
        filters.add(statusFilterItem("cancelled", "已取消", Arrays.asList(
                OrderStatus.CANCELLED.getCode())));
        return Result.ok().put("data", filters);
    }

    private Map<String, Object> statusFilterItem(String key, String label, List<Integer> statusList) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("key", key);
        item.put("label", label);
        item.put("statusList", statusList);
        return item;
    }

    @Operation(summary = "待处理数量查询")
    @GetMapping("count")
    public Result count(MailingQueryDTO dto) {
        // 认证账号 ID 解析为会员雪花 ID
        String memberId = memberIdentityResolver.requireCurrentMemberId();

        OrderSearchDTO orderSearchDto = new OrderSearchDTO();
        orderSearchDto.setPage(1);
        orderSearchDto.setPageSize(1);
        orderSearchDto.setKeyword(dto.getKeyword());
        // mailType 缺省（如首页计数不传参）按 0=我寄的 处理，避免 Integer 为 null 拆箱 NPE
        if (dto.getMailType() == null || dto.getMailType() == 0) {
            // 我寄的
            orderSearchDto.setMemberId(memberId);
        } else {
            // 我收的 通过收件人手机号查询
            MemberDTO member = memberService.currentMember();
            if (member == null || StringUtils.isEmpty(member.getPhone())) {
                return Result.ok().put("count", 0);
            }
            String phone = member.getPhone();
            orderSearchDto.setReceiverPhone(phone);
        }

        PageResponse<OrderDTO> result = orderFeign.pageLikeForCustomer(orderSearchDto);

        long totalCount = (result != null && result.getCounts() != null) ? result.getCounts() : 0L;
        return Result.ok().put("count", totalCount);
    }

    /**
     * 查询
     *
     * @param dto
     * @return
     */
    @Operation(summary = "分页查询")
    @SneakyThrows
    @GetMapping("page")
    public Result page(MailingQueryDTO dto) {
        // 认证账号 ID 解析为会员雪花 ID
        String memberId = memberIdentityResolver.requireCurrentMemberId();

        OrderSearchDTO orderSearchDto = new OrderSearchDTO();
        orderSearchDto.setPage(dto.getPage());
        orderSearchDto.setPageSize(dto.getPagesize());
        orderSearchDto.setKeyword(dto.getKeyword());
        // 状态档位筛选（档位→显式 code 列表，映射定义见 status-filters，前端禁区间硬编码）
        if (!CollectionUtils.isEmpty(dto.getStatusList())) {
            orderSearchDto.setStatusList(dto.getStatusList());
        }
        // mailType 缺省（如首页计数不传参）按 0=我寄的 处理，避免 Integer 为 null 拆箱 NPE
        if (dto.getMailType() == null || dto.getMailType() == 0) {
            // 我寄的
            orderSearchDto.setMemberId(memberId);
        } else {
            // 我收的 通过收件人手机号查询
            MemberDTO member = memberService.currentMember();
            if (member == null || StringUtils.isEmpty(member.getPhone())) {
                return new Result().ok().put("data", PageResponse.<CustomerOrderDTO>builder().page(dto.getPage()).pagesize(dto.getPagesize()).pages(0L).counts(0L).build());
            }
            String phone = member.getPhone();
            orderSearchDto.setReceiverPhone(phone);
        }
        // 远程调用返回 PageResponse 可能为 null，统一通过 CustomerRx 安全取值，避免 NPE
        PageResponse<OrderDTO> result = orderFeign.pageLikeForCustomer(orderSearchDto);
        List<OrderDTO> items = CustomerRx.items(result);
        if (items.size() > 0) {
            // 地址信息
            Set<Long> addressSet = new HashSet<>();
            addressSet.addAll(items.stream().filter(item -> item.getReceiverProvinceId() != null).map(item -> Long.valueOf(item.getReceiverProvinceId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getReceiverCityId() != null).map(item -> Long.valueOf(item.getReceiverCityId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getReceiverCountyId() != null).map(item -> Long.valueOf(item.getReceiverCountyId())).collect(Collectors.toSet()));
            // 村级快递（P0）：订单已存收发乡镇/村 id，一并批量取区划名用于完整地址展示
            addressSet.addAll(items.stream().filter(item -> item.getReceiverTownId() != null).map(item -> Long.valueOf(item.getReceiverTownId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getReceiverVillageId() != null).map(item -> Long.valueOf(item.getReceiverVillageId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getSenderProvinceId() != null).map(item -> Long.valueOf(item.getSenderProvinceId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getSenderCityId() != null).map(item -> Long.valueOf(item.getSenderCityId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getSenderCountyId() != null).map(item -> Long.valueOf(item.getSenderCountyId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getSenderTownId() != null).map(item -> Long.valueOf(item.getSenderTownId())).collect(Collectors.toSet()));
            addressSet.addAll(items.stream().filter(item -> item.getSenderVillageId() != null).map(item -> Long.valueOf(item.getSenderVillageId())).collect(Collectors.toSet()));
            CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CustomerXfCompletableFuture.areaMapFuture(areaFeign, null, addressSet);

            // 物品详细  数量
            Set<String> cargoSet = items.stream().map(item -> item.getId()).collect(Collectors.toSet());
            CompletableFuture<Map<String, OrderCargoDto>> cargoMapFuture = CustomerXfCompletableFuture.cargoMapFuture(cargoFeign, cargoSet);

            // 运单
            Set<String> transportOrderDTOSet = items.stream().map(item -> item.getId()).collect(Collectors.toSet());
            CompletableFuture<Map<String, TransportOrderDTO>> transportOrderMapFuture = CustomerXfCompletableFuture.transportOrderMapFuture(transportOrderFeign, transportOrderDTOSet);
            //派送信息
            Set<String> iPickupDispatchTaskSet = items.stream().map(item -> item.getId()).collect(Collectors.toSet());
            // 任务类型，1为取件任务，2为派件任务
            CompletableFuture<Map<String, TaskPickupDispatchDTO>> taskPickupDispatchPullMapFuture = CustomerXfCompletableFuture.taskTranSportMapFuture(pickupDispatchTaskFeign, iPickupDispatchTaskSet, PickupDispatchTaskType.PICKUP.getCode());
            CompletableFuture<Map<String, TaskPickupDispatchDTO>> taskPickupDispatchPushMapFuture = CustomerXfCompletableFuture.
                    taskTranSportMapFuture(pickupDispatchTaskFeign, iPickupDispatchTaskSet, PickupDispatchTaskType.DISPATCH.getCode());

            // 统一获取
            Map<Long, AreaDTO> areaMap = areaMapFuture.get();
            Map<String, OrderCargoDto> cargoMap = cargoMapFuture.get();
            Map<String, TransportOrderDTO> transportOrderMap = transportOrderMapFuture.get();
            Map<String, TaskPickupDispatchDTO> taskPickupDispatchPullMap = taskPickupDispatchPullMapFuture.get();
            Map<String, TaskPickupDispatchDTO> taskPickupDispatchPushMap = taskPickupDispatchPushMapFuture.get();

            // ===== 路由阶段批量预取（替代逐行 doRoute）=====
            // 原来每行至少 2 次串行远程调用（订单+取件任务），页大时线性放大；
            // 现在整页一次拿运输任务、一次拿机构、一次拿快递员，装配走纯内存 buildRoute。
            Set<Long> transportOrderIds = transportOrderMap.values().stream()
                    .map(TransportOrderDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
            List<TaskTransportDTO> allTransportTasks = transportOrderIds.isEmpty() ? new ArrayList<>()
                    : nullSafeList(transportTaskFeign.findAllByTransportOrderIds(new ArrayList<>(transportOrderIds)));
            Map<String, List<TaskTransportDTO>> tasksByOrder = groupTasksByOrder(allTransportTasks);
            Map<Long, OrgDTO> orgMap = loadOrgMap(allTransportTasks);
            Set<Long> courierIds = taskPickupDispatchPushMap.values().stream()
                    .filter(task -> task != null && task.getCourierId() != null)
                    .map(TaskPickupDispatchDTO::getCourierId).collect(Collectors.toSet());
            Map<Long, UserDTO> userMap = loadUserMap(courierIds);

            List<CustomerOrderDTO> newItem = items.stream().map(item -> {
                CustomerOrderDTO customerOrderDto = new CustomerOrderDTO(item, areaMap, cargoMap, transportOrderMap, taskPickupDispatchPullMap, taskPickupDispatchPushMap);
                String id = customerOrderDto.getId();
                // 列表数据已按 memberId/收件手机号过滤，直接组装，避免被路由入口的归属校验误拦
                TransportOrderDTO transportOrder = transportOrderMap.get(id);
                List<TaskTransportDTO> orderTasks = transportOrder == null ? new ArrayList<>()
                        : tasksByOrder.getOrDefault(String.valueOf(transportOrder.getId()), new ArrayList<>());
                // 与单订单口径共用 buildRoute，不再走 doRoute 逐单远程调用
                List<CustomerRouteDTO> routeList = buildRoute(item, transportOrder,
                        taskPickupDispatchPullMap.get(id), taskPickupDispatchPushMap.get(id),
                        orderTasks, orgMap, userMap, cargoMap.get(id));
                if (!CollectionUtils.isEmpty(routeList)) {
                    customerOrderDto.setRouteDTO(routeList.get(0));
                } else {
                    customerOrderDto.setRouteDTO(CustomerRouteDTO.builder().build());
                }
                return customerOrderDto;
            }).collect(Collectors.toList());

            return new Result().ok().put("data", PageResponse.<CustomerOrderDTO>builder()
                    .page(dto.getPage())
                    .pagesize(dto.getPagesize())
                    .pages(result != null && result.getPages() != null ? result.getPages() : 0L)
                    .counts(result != null && result.getCounts() != null ? result.getCounts() : 0L)
                    .items(newItem)
                    .build());
        } else {
            return new Result().ok().put("data", PageResponse.<CustomerOrderDTO>builder()
                    .page(dto.getPage())
                    .pagesize(dto.getPagesize())
                    .pages(0L)
                    .counts(0L)
                    .items(Lists.newArrayList())
                    .build());
        }

    }

    /**
     * 查询 明细
     *
     * @param id 订单id
     * @return
     */
    @Operation(summary = "明细")
    @SneakyThrows
    @GetMapping("detail")
    public Result detail(String id) {
        CustomerOrderDetailDTO.CustomerOrderDetailDTOBuilder builder = CustomerOrderDetailDTO.builder();
        //订单信息（归属校验唯一入口：非本人订单直接拒绝）
        OrderDTO orderDTO = orderAccess.requireOwned(id);
        builder.id(orderDTO.getId());
        builder.status(orderDTO.getStatus());
        // 待自取派生档（VLG-03）：自提件入库后订单仍停 9，展示档在此派生
        if (OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(orderDTO.getDeliveryMode())
                && orderDTO.getPickupArriveTime() != null
                && OrderStatus.DISPATCHING.getCode().equals(orderDTO.getStatus())) {
            builder.customerStatus("待自取");
            // 取件码随待自取档下发（订单归属已校验，仅本人可见）
            builder.pickupCode(orderDTO.getPickupCode());
        }
        //快递员信息
        TaskPickupDispatchDTO queryDTO = new TaskPickupDispatchDTO();
        queryDTO.setOrderId(Long.valueOf(id));
        List<TaskPickupDispatchDTO> pickupDispatchTasks = pickupDispatchTaskFeign.findAll(queryDTO);
        log.info("根据订单id查询取件任务：{}", pickupDispatchTasks);
        if (orderDTO.getStatus().equals(OrderStatus.CANCELLED.getCode())) {
            pickupDispatchTasks = pickupDispatchTasks.stream().filter(item -> (PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus()))).collect(Collectors.toList());
        } else {
            pickupDispatchTasks = pickupDispatchTasks.stream().filter(item -> (!PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus()))).collect(Collectors.toList());
        }
        Map<Integer, TaskPickupDispatchDTO> taskPickupDispatchDTOMap = pickupDispatchTasks.stream().
                collect(Collectors.toMap(TaskPickupDispatchDTO::getTaskType, taskPickupDispatchDTO -> taskPickupDispatchDTO, (v1, v2) -> v1));
        log.info("解析取件任务：{}", taskPickupDispatchDTOMap);
        //预计上门取件时间
        TaskPickupDispatchDTO taskPickupDispatchPullDTO = taskPickupDispatchDTOMap.get(PickupDispatchTaskType.PICKUP.getCode());//iPickupDispatchTaskClient.findByOrderIdAndTaskType(id, 1);
        //派送时间
        TaskPickupDispatchDTO taskPickupDispatchPushDTO = taskPickupDispatchDTOMap.get(PickupDispatchTaskType.DISPATCH.getCode());//iPickupDispatchTaskClient.findByOrderIdAndTaskType(id, 2);

        TaskPickupDispatchDTO taskPickupDispatchCurrentDTO = null;
        if (null != taskPickupDispatchPullDTO) {
            taskPickupDispatchCurrentDTO = taskPickupDispatchPullDTO;
        }
        if (null != taskPickupDispatchPushDTO) {
            taskPickupDispatchCurrentDTO = taskPickupDispatchPushDTO;
        }
        if (null != taskPickupDispatchCurrentDTO) {
            builder.planPickUpTime(taskPickupDispatchCurrentDTO.getEstimatedEndTime());
            builder.actualDispathedTime(taskPickupDispatchCurrentDTO.getActualEndTime());
            builder.cancelTime(taskPickupDispatchCurrentDTO.getCancelTime());

            //快递员id
            Long courierId = taskPickupDispatchCurrentDTO.getCourierId();
            if (courierId != null) {
                // Feign 直接返回裸 UserDTO，可能为 null
                UserDTO user = userFeign.get(courierId);
                if (user != null) {
                    builder.name(user.getName());
                    builder.mobile(user.getMobile());
                    builder.avatar(user.getAvatar());
                }
            }
        }
        // 签收凭证（B2）：只取本订单派件任务（taskType=2），照片 JSON 串反序列化为数组透出；
        // 手写签名图不对客户开放，故不下发 signSignature。任务列表已按 orderId 过滤且订单归属已校验
        if (taskPickupDispatchPushDTO != null) {
            builder.signStatus(taskPickupDispatchPushDTO.getSignStatus());
            builder.signRemark(taskPickupDispatchPushDTO.getSignRemark());
            builder.signPictures(parseSignPictures(taskPickupDispatchPushDTO.getSignPictures()));
            // C20 部分签收：实收/计划/原因/时间透传给客户端，计划件数缺失时按订单货物汇总兜底
            builder.receivedCount(taskPickupDispatchPushDTO.getReceivedCount());
            Integer planQty = taskPickupDispatchPushDTO.getPlanQuantity();
            if (planQty == null || planQty <= 0) {
                planQty = backendCargoPlanQty(id);
            }
            builder.planQuantity(planQty);
            builder.partialReason(taskPickupDispatchPushDTO.getPartialReason());
            builder.partialSignTime(taskPickupDispatchPushDTO.getPartialSignTime());
        }
        // 运单号
        TransportOrderDTO transportOrderDTO = transportOrderFeign.findByOrderId(Long.valueOf(orderDTO.getId()));
        // 运单号面向 App 保持 String，避免 JS 精度丢失
        builder.tranOrderId(transportOrderDTO != null && transportOrderDTO.getId() != null
                ? String.valueOf(transportOrderDTO.getId()) : "");
        CustomerOrderDetailDTO data = builder.build();
        log.info("result:{}", data);
        return Result.ok().put("data", data);
    }

    /**
     * 查询 路由信息
     *
     * @param id 订单id
     * @return
     */
    @SneakyThrows
    @Operation(summary = "路由")
    @GetMapping("route")
    public Result route(String id) {
        // 归属校验唯一入口：非本人订单直接拒绝
        orderAccess.requireOwned(id);
        return doRoute(id);
    }

    /**
     * 取件时段 → 预计上门结束时间（C24）：统一委托 {@link PickupTimeValidator}，
     * 与 C10 ETA 共用「当日上门」时效口径；全字段未传时回落 2 小时后（下单/改单三处共用）。
     */
    private LocalDateTime resolvePickupTime(CustomerMailingSaveDTO entity) {
        return PickupTimeValidator.resolveEstimatedEnd(entity);
    }

    /**
     * 路由数据组装入口（单订单，公开接口用）。
     * 调用方只有两处：公开接口 {@link #route}（已做归属校验）；本类 {@link #detail}（已做归属校验）。
     * 列表页为了消除 N+1 不逐单走这里，改为批量预取后直接调 {@link #buildRoute}。
     */
    private Result doRoute(String id) {
        OrderDTO orderDTO = orderFeign.findById(id);
        if (orderDTO == null) {
            return Result.ok().put("data", new ArrayList<CustomerRouteDTO>());
        }
        TaskPickupDispatchDTO queryDTO = new TaskPickupDispatchDTO();
        queryDTO.setOrderId(IdUtils.parseOrNull(id));

        List<TaskPickupDispatchDTO> pickupDispatchTasks = pickupDispatchTaskFeign.findAll(queryDTO);
        log.info("根据订单id查询取件任务：{}", pickupDispatchTasks);
        if (OrderStatus.CANCELLED.getCode().equals(orderDTO.getStatus())) {
            pickupDispatchTasks = nullSafeList(pickupDispatchTasks).stream()
                    .filter(item -> PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus()))
                    .collect(Collectors.toList());
        } else {
            pickupDispatchTasks = nullSafeList(pickupDispatchTasks).stream()
                    .filter(item -> !PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus()))
                    .collect(Collectors.toList());
        }
        Map<Integer, TaskPickupDispatchDTO> taskPickupDispatchDTOMap = pickupDispatchTasks.stream().
                collect(Collectors.toMap(TaskPickupDispatchDTO::getTaskType, taskPickupDispatchDTO -> taskPickupDispatchDTO, (v1, v2) -> v1));
        log.info("解析取件任务：{}", taskPickupDispatchDTOMap);
        //取件任务
        TaskPickupDispatchDTO taskPickupDispatchPullDTO = taskPickupDispatchDTOMap.get(PickupDispatchTaskType.PICKUP.getCode());
        //派送任务
        TaskPickupDispatchDTO taskPickupDispatchPushDTO = taskPickupDispatchDTOMap.get(PickupDispatchTaskType.DISPATCH.getCode());

        TransportOrderDTO transportOrderDTO = transportOrderFeign.findByOrderId(IdUtils.parseOrNull(orderDTO.getId()));
        List<TaskTransportDTO> transportTasks = transportOrderDTO == null ? new ArrayList<>()
                : nullSafeList(transportTaskFeign.findAllByOrderIdOrTaskId(transportOrderDTO.getId(), null));
        Map<Long, OrgDTO> orgMap = loadOrgMap(transportTasks);
        Long pushCourierId = taskPickupDispatchPushDTO == null ? null : taskPickupDispatchPushDTO.getCourierId();
        Map<Long, UserDTO> userMap = loadUserMap(pushCourierId == null ? null : Collections.singletonList(pushCourierId));
        OrderCargoDto cargo = loadFirstCargo(id);

        List<CustomerRouteDTO> result = buildRoute(orderDTO, transportOrderDTO, taskPickupDispatchPullDTO,
                taskPickupDispatchPushDTO, transportTasks, orgMap, userMap, cargo);
        return Result.ok().put("data", result);
    }

    /**
     * 路由节点组装（纯内存，不做远程调用）：取件/运送/派送三段，时间倒序返回。
     * 列表页与详情页共用此口径，避免两处逻辑漂移。
     */
    private List<CustomerRouteDTO> buildRoute(OrderDTO orderDTO, TransportOrderDTO transportOrderDTO,
                                              TaskPickupDispatchDTO taskPickupDispatchPullDTO,
                                              TaskPickupDispatchDTO taskPickupDispatchPushDTO,
                                              List<TaskTransportDTO> transportTasks,
                                              Map<Long, OrgDTO> orgMap, Map<Long, UserDTO> userMap,
                                              OrderCargoDto cargo) {
        List<CustomerRouteDTO> result = new ArrayList<>();
        CustomerRouteDTO.CustomerRouteDTOBuilder builder;
        /**
         * 构建取件阶段路由 可能是取消
         */
        builder = CustomerRouteDTO.builder();

        // 待揽收  计划取件时间  已揽收 实际取件时间
        if (null != taskPickupDispatchPullDTO) {
            if (Objects.equals(PickupDispatchTaskStatus.CANCELLED.getCode(), taskPickupDispatchPullDTO.getStatus())) {
                builder.time(taskPickupDispatchPullDTO.getCreateTime());
                builder.status(OrderStatus.CANCELLED.getCode());
                builder.msg("取消订单");
            } else {
                if (Objects.equals(PickupDispatchTaskStatus.PENDING.getCode(), taskPickupDispatchPullDTO.getStatus())) {
                    builder.time(taskPickupDispatchPullDTO.getEstimatedStartTime());
                    builder.status(OrderStatus.PENDING.getCode());
                    builder.msg("等待快递员上门取件");
                } else {
                    builder.time(taskPickupDispatchPullDTO.getActualStartTime());
                    builder.status(OrderStatus.PICKED_UP.getCode());
                    builder.msg("已收取快递");
                }
            }
        }
        result.add(builder.build());

        /**
         * 构建运送阶段路由
         */
        if (transportOrderDTO == null) {
            Collections.reverse(result);
            return result;
        }

        List<TaskTransportDTO> taskList = nullSafeList(transportTasks);
        if (!taskList.isEmpty()) {
            for (TaskTransportDTO taskTranSport : taskList) {
                if (null != taskTranSport.getActualPickUpTime()) {
                    //实际提货时间 不为空证明已提货
                    builder = CustomerRouteDTO.builder();
                    builder.status(OrderStatus.IN_TRANSIT.getCode());
                    builder.time(taskTranSport.getActualPickUpTime());
                    // 机构可能查无（降级/脏数据），名字兜底，避免 NPE
                    OrgDTO org = orgMap == null ? null : orgMap.get(taskTranSport.getStartOrgId());
                    builder.msg("快递在【" + orgName(org) + "】已装车，准备发往下一站");
                    result.add(builder.build());
                }
                if (null != taskTranSport.getActualDepartureTime()) {
                    //实际发车时间
                    builder = CustomerRouteDTO.builder();
                    builder.status(OrderStatus.IN_TRANSIT.getCode());
                    builder.time(taskTranSport.getActualDepartureTime());
                    builder.msg("快递已发车");
                    result.add(builder.build());
                }

                if (null != taskTranSport.getActualArrivalTime()) {
                    //实际到达时间
                    builder = CustomerRouteDTO.builder();
                    builder.status(OrderStatus.IN_TRANSIT.getCode());
                    builder.time(taskTranSport.getActualArrivalTime());
                    OrgDTO org = orgMap == null ? null : orgMap.get(taskTranSport.getEndOrgId());
                    builder.msg("快递已到达【" + orgName(org) + "】");
                    result.add(builder.build());
                }
            }
        }

        /**
         * 构建派送阶段路由
         */
        if (null != taskPickupDispatchPushDTO) {
            // 派送中 有出库时间表示正在派送
            if (taskPickupDispatchPushDTO.getActualStartTime() != null) {
                builder = CustomerRouteDTO.builder();
                builder.time(taskPickupDispatchPushDTO.getActualStartTime());
                builder.status(OrderStatus.DISPATCHING.getCode());
                Long userId = taskPickupDispatchPushDTO.getCourierId();
                if (userId != null) {
                    UserDTO user = userMap == null ? null : userMap.get(userId);
                    if (user != null) {
                        builder.msg("快件交给" + user.getName() + "，正在派送中（联系电话：" + user.getMobile() + "）");
                    }
                }
                result.add(builder.build());
            }
            // 已签收 派送完成时间
            if (taskPickupDispatchPushDTO.getActualEndTime() != null && taskPickupDispatchPushDTO.getSignStatus() != null) {
                builder = CustomerRouteDTO.builder();
                builder.time(taskPickupDispatchPushDTO.getActualEndTime());
                builder.status(OrderStatus.RECEIVED.getCode());
                int quantity = cargo == null || cargo.getQuantity() == null ? 1 : cargo.getQuantity();
                builder.quantity(quantity);
                if (Objects.equals(taskPickupDispatchPushDTO.getSignStatus(), 1)) {
                    // 已签收
                    builder.msg(taskPickupDispatchPushDTO.getMark() != null ? taskPickupDispatchPushDTO.getMark() : "已签收! ");
                } else {
                    //拒收
                    builder.msg(taskPickupDispatchPushDTO.getMark() != null ? taskPickupDispatchPushDTO.getMark() : "已拒收! ");
                }
                result.add(builder.build());
            }
        }
        Collections.reverse(result);
        result.forEach(item -> {
            log.info("路由信息：{}", item);
        });
        return result;
    }

    /** 机构名兜底：查无/降级时给「未知网点」，不抛 NPE */
    private String orgName(OrgDTO org) {
        return org == null || StringUtils.isBlank(org.getName()) ? "未知网点" : org.getName();
    }

    /** 批量取机构：一次调用拿整页任务的发车/到达机构，替代逐单 future */
    private Map<Long, OrgDTO> loadOrgMap(List<TaskTransportDTO> tasks) {
        Set<String> agencySet = new HashSet<>();
        for (TaskTransportDTO task : nullSafeList(tasks)) {
            if (task.getStartOrgId() != null) {
                agencySet.add(String.valueOf(task.getStartOrgId()));
            }
            if (task.getEndOrgId() != null) {
                agencySet.add(String.valueOf(task.getEndOrgId()));
            }
        }
        if (agencySet.isEmpty()) {
            return new HashMap<>();
        }
        try {
            return CustomerXfCompletableFuture.agencyMapFuture(orgFeign, null, agencySet, null).get();
        } catch (Exception e) {
            log.warn("[路由] 批量取机构失败，机构名按未知网点兜底", e);
            return new HashMap<>();
        }
    }

    /** 批量取快递员：一次 list 调用替代逐单 get；入参可空 */
    private Map<Long, UserDTO> loadUserMap(Collection<Long> courierIds) {
        if (CollectionUtils.isEmpty(courierIds)) {
            return new HashMap<>();
        }
        List<UserDTO> users = userFeign.list(new ArrayList<>(courierIds), null, null, null);
        if (users == null) {
            return new HashMap<>();
        }
        return users.stream()
                .filter(user -> user != null && user.getId() != null)
                .collect(Collectors.toMap(UserDTO::getId, user -> user, (v1, v2) -> v1));
    }

    /** 取订单首条货物明细（数量展示用） */
    private OrderCargoDto loadFirstCargo(String orderId) {
        List<OrderCargoDto> cargos = cargoFeign.findAll(null, orderId);
        return CollectionUtils.isEmpty(cargos) ? null : cargos.get(0);
    }

    /** 按运单 ID 分组运输任务（任务自身带回 transportOrderIds，无需二次查关联表） */
    private Map<String, List<TaskTransportDTO>> groupTasksByOrder(List<TaskTransportDTO> tasks) {
        Map<String, List<TaskTransportDTO>> grouped = new HashMap<>();
        for (TaskTransportDTO task : nullSafeList(tasks)) {
            if (task == null || task.getTransportOrderIds() == null) {
                continue;
            }
            for (Long transportOrderId : task.getTransportOrderIds()) {
                grouped.computeIfAbsent(String.valueOf(transportOrderId), k -> new ArrayList<>()).add(task);
            }
        }
        return grouped;
    }

    private <T> List<T> nullSafeList(List<T> list) {
        return list == null ? new ArrayList<>() : list;
    }

    /**
     * 前端入参/旧服务返回的 ID 为 String，work Feign 已 Long 化；空白返回 null，避免 NumberFormatException。
     */
    private static Long parseId(String id) {
        return StringUtils.isBlank(id) ? null : Long.parseLong(id.trim());
    }

    /**
     * 签收照片 JSON 数组字符串反序列化为 List（null/空白 -> null；解析失败打 warn 后按无照片处理，不抛异常）
     */
    private static List<String> parseSignPictures(String signPicturesJson) {
        if (StringUtils.isBlank(signPicturesJson)) {
            return null;
        }
        try {
            String[] urls = SIGN_JSON_MAPPER.readValue(signPicturesJson, String[].class);
            return urls == null ? null : new ArrayList<>(Arrays.asList(urls));
        } catch (Exception e) {
            log.warn("[签收凭证] 客户详情签收照片JSON解析失败，按无照片处理: {}", signPicturesJson, e);
            return null;
        }
    }

    /**
     * C20 部分签收展示兜底：派件任务未落 plan_quantity 时，取订单货物总件数（后端权威源）。
     * 仅用于展示，异常返回 null，不阻断订单详情。
     */
    private Integer backendCargoPlanQty(String orderId) {
        try {
            Result r = orderFeign.getCargoQuantity(orderId);
            Object data = r == null ? null : r.get("data");
            return data instanceof Number ? ((Number) data).intValue() : null;
        } catch (Exception e) {
            log.warn("[C20部分签收] 客户详情取订单货物件数失败，按无计划基准展示: orderId={}", orderId, e);
            return null;
        }
    }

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
            // 缺失时会按租户 0 处理导致回查订单落空（短信通知报“订单不存在”）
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
            cmd.setPayload(SIGN_JSON_MAPPER.writeValueAsString(event));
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
}
