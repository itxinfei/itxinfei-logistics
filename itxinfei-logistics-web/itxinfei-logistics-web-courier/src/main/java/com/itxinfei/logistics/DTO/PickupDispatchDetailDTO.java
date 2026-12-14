package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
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

        StringBuffer senderAddress = new StringBuffer();
        senderAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getSenderProvinceId())) ? areaMap.get(parseLong(orderInfoDTO.getSenderProvinceId())).getName() : "");
        senderAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getSenderCityId())) ? areaMap.get(parseLong(orderInfoDTO.getSenderCityId())).getName() : "");
        senderAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getSenderCountyId())) ? areaMap.get(parseLong(orderInfoDTO.getSenderCountyId())).getName() : "");
        senderAddress.append(orderInfoDTO.getSenderAddress());
        dto.sender = AddressInfoDTO.builder().name(orderInfoDTO.getSenderName()).phoneNumber(orderInfoDTO.getSenderPhone()).address(senderAddress.toString()).build();


        StringBuffer receiverAddress = new StringBuffer();
        receiverAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getReceiverProvinceId())) ? areaMap.get(parseLong(orderInfoDTO.getReceiverProvinceId())).getName() : "");
        receiverAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getReceiverCityId())) ? areaMap.get(parseLong(orderInfoDTO.getReceiverCityId())).getName() : "");
        receiverAddress.append(areaMap.containsKey(parseLong(orderInfoDTO.getReceiverCountyId())) ? areaMap.get(parseLong(orderInfoDTO.getReceiverCountyId())).getName() : "");
        receiverAddress.append(orderInfoDTO.getReceiverAddress());
        dto.receiver = AddressInfoDTO.builder().name(orderInfoDTO.getReceiverName()).phoneNumber(orderInfoDTO.getReceiverPhone()).address(receiverAddress.toString()).build();
        return dto;
    }


    private static Long parseLong(String value) {
        if (StringUtils.isNotBlank(value)) {
            return Long.parseLong(value);
        }
        return null;
    }
}
