package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Data
@NoArgsConstructor
public class PickupDispatchDetailDTO implements Serializable {
    /**
     * 取件任务主键
     */
    @Schema(description = "主键")
    private String id;
    /**
     * 订单号
     */
    @Schema(description = "订单号")
    private String orderNumber;
    /**
     * 运单号
     */
    @Schema(description = "运单号")
    private String tranOrderId;

    /**
     * 任务状态（取自取派件任务，供快递员端详情头部标签展示；缺失时前端会显示「未知」）
     */
    @Schema(description = "任务状态")
    private Integer status;

    /**
     * 任务类型（1 揽收 / 2 派送）
     */
    @Schema(description = "任务类型")
    private Integer taskType;

    /**
     * 物品类型
     */
    @Schema(description = "物品类型")
    private String goodsTypeId;

    /**
     * 物品类型名称
     */
    @Schema(description = "物品类型名称")
    private String goodsTypeName;

    /**
     * 收件人
     */
    @Schema(description = "收件人")
    private AddressInfoDTO receiver;

    /**
     * 发件人
     */
    @Schema(description = "发件人")
    private AddressInfoDTO sender;

    /**
     * 寄托物
     */
    @Schema(description = "寄托物")
    private String sustenance;

    /**
     * 重量
     */
    @Schema(description = "重量")
    private BigDecimal weight;

    /**
     * 体积
     */
    @Schema(description = "体积")
    private BigDecimal volume;

    /**
     * 数量
     */
    @Schema(description = "数量")
    private Integer quantity;

    /**
     * 付款方式
     */
    @Schema(description = "付款方式")
    private Integer paymentMethod;

    /**
     *
     */
    @Schema(description = "运费合计")
    private String amount;

    @Schema(description = "身份证号是否验证  1 已验证 其他未验证")
    private int idCardNoVerify;

    /**
     * 投递方式：1送上门 2自提点自取（VLG-03）
     */
    @Schema(description = "投递方式：1送上门 2自提点自取")
    private Integer deliveryMode;

    /**
     * 自提点组织ID（delivery_mode=2 时有值，供「入自提点」入口回传校验）
     */
    @Schema(description = "自提点组织ID")
    private String pickupOrgId;

    /**
     * 入自提点时间（已入自提点后下发，入口按钮据此隐藏）
     */
    @Schema(description = "入自提点时间")
    private LocalDateTime pickupArriveTime;

    /**
     * 签收照片URL JSON数组字符串（最多3张；FEAT-010 快递员端回查，未采集为 null）
     */
    @Schema(description = "签收照片URL JSON数组字符串")
    private String signPictures;

    /**
     * 手写签名图片URL（FEAT-010 回查，未采集为 null）
     */
    @Schema(description = "手写签名图片URL")
    private String signSignature;

    /**
     * 签收备注/拒收原因（FEAT-010 回查，未采集为 null）
     */
    @Schema(description = "签收备注/拒收原因")
    private String signRemark;

    /**
     * 签收经度（GCJ-02，移动端上报；FEAT-010 结构化追溯）
     */
    @Schema(description = "签收经度（GCJ-02）")
    private String signLng;

    /**
     * 签收纬度（GCJ-02，移动端上报）
     */
    @Schema(description = "签收纬度（GCJ-02）")
    private String signLat;

    /**
     * 签收采集时间（移动端上报时刻，区别于服务端 confirm_time）
     */
    @Schema(description = "签收采集时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime signTime;

    /**
     * P0-4 收寄验视：揽收提交时**必填**，1=已开箱验视。为空或 0 时后端拒绝揽收（不是前端拦一下）。
     * 详情回显时同时返回该值，供快递员端展示「已验视/未验视」。
     */
    @Schema(description = "是否已开箱验视：1已验视（揽收必填），0/null未验视", example = "1")
    private Integer inspected;

    /**
     * P0-4 验视结论：1=通过，2=拒收，3=需开箱复核（字典 inspect_result）。
     * 结论为 2 时后端拒绝揽收，须走拒收流转。
     */
    @Schema(description = "验视结论：1通过 2拒收 3需开箱复核", example = "1")
    private Integer inspectResult;

    /**
     * P0-4 验视内件品名（开箱所见实际内件，可不等于申报品名 sustenance）
     */
    @Schema(description = "验视内件品名")
    private String innerGoods;

    /**
     * P0-4 验视实重（kg，实测），与计费重可不同，重量须如实
     */
    @Schema(description = "验视实重(kg)")
    private BigDecimal actualWeight;

    /**
     * 导航坐标-寄件地址经度/纬度（DIS-01：来自 oms_order_location.send_*，格式 "经度,纬度" 拆出；无则 null）
     */
    @Schema(description = "寄件地址经度")
    private String senderLng;

    @Schema(description = "寄件地址纬度")
    private String senderLat;

    /**
     * 导航坐标-收件地址经度/纬度（DIS-01：来自 oms_order_location.receive_*；无则 null）
     */
    @Schema(description = "收件地址经度")
    private String receiverLng;

    @Schema(description = "收件地址纬度")
    private String receiverLat;

    /**
     * 详情装配工厂。
     * 必须是 static：本类同时存在无参构造器（JSON 反序列化用）与本方法，
     * 若写成实例构造器，Jackson 会把它当作 property-based creator 优先选用，
     * 反序列化请求体时 pickupDispatchTaskDTO=null 直接 NPE（揽收接口 400）。
     */
    public static PickupDispatchDetailDTO of(TaskPickupDispatchDTO pickupDispatchTaskDTO, OrderDTO orderInfoDTO, OrderCargoDto orderCargoDto, GoodsTypeDto goodsType, Map<Long, AreaDTO> areaMap, TransportOrderDTO transportOrder, MemberDTO member) {
        PickupDispatchDetailDTO dto = new PickupDispatchDetailDTO();
        dto.id = String.valueOf(pickupDispatchTaskDTO.getId());
        dto.status = pickupDispatchTaskDTO.getStatus();
        dto.taskType = pickupDispatchTaskDTO.getTaskType();
        dto.amount = orderInfoDTO.getAmount() == null ? "0.00" : orderInfoDTO.getAmount().toString();
        dto.orderNumber = String.valueOf(pickupDispatchTaskDTO.getOrderId());
        dto.tranOrderId = transportOrder == null ? "" : String.valueOf(transportOrder.getId());
        dto.goodsTypeId = orderCargoDto.getGoodsTypeId();
        dto.goodsTypeName = goodsType != null ? goodsType.getName() : "";
        dto.sustenance = orderCargoDto.getName();
        dto.weight = orderCargoDto.getWeight() == null ? BigDecimal.ZERO : orderCargoDto.getWeight();
        dto.volume = orderCargoDto.getVolume() == null ? BigDecimal.ZERO : orderCargoDto.getVolume();
        dto.quantity = orderCargoDto.getQuantity();
        dto.paymentMethod = orderInfoDTO.getPaymentMethod();
        dto.idCardNoVerify = member != null ? member.getIdCardNoVerify() : 0;
        // VLG-03：自提点自取件下发投递方式与自提点ID，供快递员端「入自提点」入口判定与回传
        dto.deliveryMode = orderInfoDTO.getDeliveryMode();
        dto.pickupOrgId = orderInfoDTO.getPickupOrgId();
        dto.pickupArriveTime = orderInfoDTO.getPickupArriveTime();
        // FEAT-010：POD 凭证回查（快递员查看本人已妥投记录）；字段为空表示未采集
        dto.signPictures = pickupDispatchTaskDTO.getSignPictures();
        dto.signSignature = pickupDispatchTaskDTO.getSignSignature();
        dto.signRemark = pickupDispatchTaskDTO.getSignRemark();
        dto.signLng = pickupDispatchTaskDTO.getSignLng();
        dto.signLat = pickupDispatchTaskDTO.getSignLat();
        dto.signTime = pickupDispatchTaskDTO.getSignTime();
        // P0-4 验视回显：已验视订单在详情里带出结论/内件/实重，供快递员端展示与复核
        dto.inspected = orderInfoDTO.getInspected();
        dto.inspectResult = orderInfoDTO.getInspectResult();
        dto.innerGoods = orderInfoDTO.getInnerGoods();
        dto.actualWeight = orderInfoDTO.getActualWeight();

        StringBuffer senderAddress = new StringBuffer();
        appendPart(senderAddress, areaName(areaMap, orderInfoDTO.getSenderProvinceId()));
        appendPart(senderAddress, areaName(areaMap, orderInfoDTO.getSenderCityId()));
        appendPart(senderAddress, areaName(areaMap, orderInfoDTO.getSenderCountyId()));
        appendPart(senderAddress, orderInfoDTO.getSenderAddress());
        dto.sender = AddressInfoDTO.builder().name(SensitiveMasker.maskName(orderInfoDTO.getSenderName())).phoneNumber(SensitiveMasker.maskPhone(orderInfoDTO.getSenderPhone())).address(senderAddress.toString()).build();


        StringBuffer receiverAddress = new StringBuffer();
        appendPart(receiverAddress, areaName(areaMap, orderInfoDTO.getReceiverProvinceId()));
        appendPart(receiverAddress, areaName(areaMap, orderInfoDTO.getReceiverCityId()));
        appendPart(receiverAddress, areaName(areaMap, orderInfoDTO.getReceiverCountyId()));
        appendPart(receiverAddress, orderInfoDTO.getReceiverAddress());
        dto.receiver = AddressInfoDTO.builder().name(SensitiveMasker.maskName(orderInfoDTO.getReceiverName())).phoneNumber(SensitiveMasker.maskPhone(orderInfoDTO.getReceiverPhone())).address(receiverAddress.toString()).build();
        return dto;
    }


    /**
     * 拼接地址段：null/空白直接跳过，避免 {@code StringBuffer.append((String) null)} 写出字面「null」
     * 污染地址展示（R-web-courier-004）。
     */
    private static void appendPart(StringBuffer target, String part) {
        if (part != null && !part.isBlank()) {
            target.append(part);
        }
    }

    /** 区划名：id 非法或未命中返回空串（不再走三元内联，减少重复解析） */
    private static String areaName(Map<Long, AreaDTO> areaMap, String areaId) {
        Long id = parseLong(areaId);
        AreaDTO area = id == null ? null : areaMap.get(id);
        return area == null ? "" : StringUtils.defaultString(area.getName());
    }

    private static Long parseLong(String value) {
        if (StringUtils.isNotBlank(value)) {
            try {
                return Long.parseLong(value.trim());
            } catch (NumberFormatException e) {
                // 区划脏数据按「未命中」处理，不能抛异常打断整个 DTO 组装
                return null;
            }
        }
        return null;
    }
}
