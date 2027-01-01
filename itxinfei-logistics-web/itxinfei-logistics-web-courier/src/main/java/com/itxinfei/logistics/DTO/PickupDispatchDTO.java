package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.itxinfei.logistics.common.utils.DateUtils;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Data
public class PickupDispatchDTO implements Serializable {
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
     * 任务类型，1为取件任务，2为派件任务3为取消的任务
     */
    @Schema(description = "任务类型")
    private Integer taskType;

    /**
     * 任务状态，详见取派件任务状态[1.下单2.已取件3.网点入库，待装车4.网点出库，待派送5.派送中6.已签收(或拒收)7已取消]
     */
    @Schema(description = "任务状态")
    private Integer status;

    /**
     * 收件人
     */
    @Schema(description = "收件人")
    private String receiver;

    /**
     * 发件人
     */
    @Schema(description = "发件人")
    private String sender;

    /**
     * 收件人地址
     */
    @Schema(description = "收件人地址")
    private String receiverAddress;

    /**
     * 发件人地址
     */
    @Schema(description = "发件人地址")
    private String senderAddress;

    /**
     * 目的地 取件时为发件人地址  派件是为收件人地址
     */
    @Schema(description = "目的地")
    private String address;

    /**
     * 预计取派件时间
     * 可根据当前时间计算剩余时间
     */
    @Schema(description = "预计取派件时间")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime estimatedTime;
    /**
     * 实际取派件时间
     */
    @Schema(description = "实际取派件时间")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime actualTime;

    /**
     * 剩余时间
     */
    @Schema(description = "剩余时间")
    private Long finishTime;

    @Schema(description = "主键")
    private String id;

    /**
     * 距离（米，DIS-01）：快递员定位到任务地址的直线距离；无定位或无订单坐标时为 null
     */
    @Schema(description = "距离（米，直线距离）")
    private Integer distanceMeters;

    /**
     * 预计时长（分钟，DIS-01）：直线距离 × 道路系数 ÷ 平均速度估算，界面展示「约 N 分钟」；无距离时为 null
     */
    @Schema(description = "预计时长（分钟，估算值）")
    private Integer estimatedMinutes;

    public PickupDispatchDTO() {

    }

    public PickupDispatchDTO(TaskPickupDispatchDTO item, Map<Long, TransportOrderDTO> tranOrderMap, Map<String, OrderDTO> orderMap, Map<Long, AreaDTO> areaMap) {
        OrderDTO order = orderMap.get(String.valueOf(item.getOrderId()));
        log.info("构建快递员取件任务：{},{}", item.getOrderId(), order);
        // 订单查无或下游降级时按「空信息」组装，不能抛 NPE 让整页 500（R-web-courier-002）
        final boolean orderMissing = order == null;
        if (orderMissing) {
            log.warn("取件任务关联订单缺失，降级为空信息返回：taskId={}, orderId={}", item.getId(), item.getOrderId());
        }
        this.id = String.valueOf(item.getId());
        this.orderNumber = String.valueOf(item.getOrderId());
        // DIS-01：聚合层按快递员定位算出的直线距离（米），无定位/无坐标时为 null
        this.distanceMeters = item.getDistanceMeters();
        TransportOrderDTO tranOrder = tranOrderMap.get(item.getOrderId());
        this.tranOrderId = tranOrder != null ? String.valueOf(tranOrder.getId()) : "";
        this.taskType = item.getTaskType();
        this.status = item.getStatus();
        this.receiver = orderMissing ? "" : order.getReceiverName();
        this.sender = orderMissing ? "" : order.getSenderName();
        this.estimatedTime = item.getEstimatedEndTime();
        this.actualTime = item.getActualEndTime();
        if (estimatedTime != null) {
            log.info("时间计算：{},{}", LocalDateTime.now(), estimatedTime);
            log.info("时间计算：{},{}", LocalDateTime.now(), DateUtils.shanghaiToUTC(estimatedTime));
            java.time.Duration duration = java.time.Duration.between(LocalDateTime.now(), DateUtils.shanghaiToUTC(estimatedTime));
            log.info("时间计算：{},{}", duration, duration.toMinutes());
            this.finishTime = duration.toMinutes();
        } else {
            this.finishTime = 0L;
        }

        // 发件人地址（订单缺失时整体留空）
        this.senderAddress = orderMissing ? ""
                : buildAreaAddress(areaMap, order.getSenderProvinceId(), order.getSenderCityId(),
                        order.getSenderCountyId(), order.getSenderAddress());

        // 收件人地址
        this.receiverAddress = orderMissing ? ""
                : buildAreaAddress(areaMap, order.getReceiverProvinceId(), order.getReceiverCityId(),
                        order.getReceiverCountyId(), order.getReceiverAddress());

        if (taskType == PickupDispatchTaskType.PICKUP.getCode()) {
            // 发件人地址
            this.address = this.senderAddress;
        } else {
            // 收件人地址
            this.address = this.receiverAddress;
        }
    }

    private Long parseLong(String value) {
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

    /**
     * 拼接「省 + 市 + 区 + 详细地址」，任一级区划未命中只跳过该级，不产生字面 "null"（R-web-courier-002）。
     */
    private String buildAreaAddress(Map<Long, AreaDTO> areaMap, String provinceId, String cityId,
                                    String countyId, String detail) {
        StringBuilder sb = new StringBuilder();
        appendAreaName(sb, areaMap, parseLong(provinceId));
        appendAreaName(sb, areaMap, parseLong(cityId));
        appendAreaName(sb, areaMap, parseLong(countyId));
        return sb.append(detail == null ? "" : detail).toString();
    }

    private static void appendAreaName(StringBuilder sb, Map<Long, AreaDTO> areaMap, Long areaId) {
        AreaDTO area = areaId == null ? null : areaMap.get(areaId);
        if (area != null && area.getName() != null) {
            sb.append(area.getName());
        }
    }
}
