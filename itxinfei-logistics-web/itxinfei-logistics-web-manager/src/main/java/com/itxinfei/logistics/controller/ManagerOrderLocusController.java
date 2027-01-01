/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics
 */

package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.vo.oms.OrderLocusVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 订单轨迹
 *
 * @author itxinfei（心飞为你飞）
 */
@RestController
@RequestMapping("/orderLocus")
@Tag(name = "订单轨迹")
@Slf4j
public class ManagerOrderLocusController {

    private static final DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private TransportOrderFeign transportOrderFeign;

    @Autowired
    private TransportTaskFeign transportTaskFeign;

    @Autowired
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;

    @GetMapping("{id}")
    @SaCheckPermission("order:detail")
    @Operation(summary = "查询订单轨迹参数")
    public List<OrderLocusVo> findLocusByOrderId(@PathVariable("id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long orderId = IdUtils.parseOrNull(id);
        if (orderId == null) {
            throw new XfException("订单ID不合法", 400);
        }
        List<OrderLocusVo> orderLocusVos = new ArrayList<>();
        // 根据订单号查询快递员取件任务
        TaskPickupDispatchDTO pickupDispatchTaskDto = pickupDispatchTaskFeign.findByOrderId(orderId, PickupDispatchTaskType.PICKUP.getCode());
        // R-web-mgr-ctl-014 订正：DTO 内无手机号/地址，但含收发人姓名，整对象打印已收敛为关键字段 + 掩码
        log.info("订单轨迹-取件任务：taskId={}, orderId={}, 收件人={}",
                pickupDispatchTaskDto == null ? null : pickupDispatchTaskDto.getId(),
                pickupDispatchTaskDto == null ? null : pickupDispatchTaskDto.getOrderId(),
                pickupDispatchTaskDto == null ? null : SensitiveMasker.maskName(pickupDispatchTaskDto.getReceiverName()));
        if (pickupDispatchTaskDto != null) {
            OrderLocusVo orderLocusVo = new OrderLocusVo();

            if (pickupDispatchTaskDto.getCourierId() != null) {
                orderLocusVo.setBusinessId(String.valueOf(pickupDispatchTaskDto.getCourierId()));
            }
            orderLocusVo.setGe___time(formatLocusTime(pickupDispatchTaskDto.getCreateTime())); // 起始时间设置成任务创建时间
            if (pickupDispatchTaskDto.getActualEndTime() == null) {
                orderLocusVo.setLe___time(formatLocusTime(LocalDateTime.now()));
            } else {
                orderLocusVo.setLe___time(formatLocusTime(pickupDispatchTaskDto.getActualEndTime()));
            }
            orderLocusVos.add(orderLocusVo);
        }


        // 根据订单号 查询运单信息
        TransportOrderDTO transportOrderDto = transportOrderFeign.findByOrderId(orderId);
        log.info("订单轨迹-运输任务：运单id={}, orderId={}, status={}",
                transportOrderDto == null ? null : transportOrderDto.getId(),
                transportOrderDto == null ? null : transportOrderDto.getOrderId(),
                transportOrderDto == null ? null : transportOrderDto.getStatus());
        if (transportOrderDto != null) {
            List<TaskTransportDTO> transportTaskDto = transportTaskFeign.findAllByOrderIdOrTaskId(transportOrderDto.getId(), null);

            if (transportTaskDto != null) {
                for (TaskTransportDTO taskTransportDTO : transportTaskDto) {
                    OrderLocusVo orderLocusVo = new OrderLocusVo();
                    orderLocusVo.setTransportTaskId(String.valueOf(taskTransportDTO.getId()));
                    orderLocusVos.add(orderLocusVo);
                }
            }
        }

        // 根据订单号查询快递员派件任务
        TaskPickupDispatchDTO pickupDispatchTaskPushDto = pickupDispatchTaskFeign.findByOrderId(orderId, PickupDispatchTaskType.DISPATCH.getCode());
        log.info("订单轨迹-派件任务：taskId={}, orderId={}, 收件人={}",
                pickupDispatchTaskPushDto == null ? null : pickupDispatchTaskPushDto.getId(),
                pickupDispatchTaskPushDto == null ? null : pickupDispatchTaskPushDto.getOrderId(),
                pickupDispatchTaskPushDto == null ? null : SensitiveMasker.maskName(pickupDispatchTaskPushDto.getReceiverName()));
        if (pickupDispatchTaskPushDto != null) {
            OrderLocusVo orderLocusVo = new OrderLocusVo();

            if (pickupDispatchTaskPushDto.getCourierId() != null) {
                orderLocusVo.setBusinessId(String.valueOf(pickupDispatchTaskPushDto.getCourierId()));
            }
            orderLocusVo.setGe___time(formatLocusTime(pickupDispatchTaskPushDto.getCreateTime())); // 起始时间设置成任务创建时间
            if (pickupDispatchTaskPushDto.getActualEndTime() == null) {
                orderLocusVo.setLe___time(formatLocusTime(LocalDateTime.now()));
            } else {
                orderLocusVo.setLe___time(formatLocusTime(pickupDispatchTaskPushDto.getActualEndTime()));
            }
            orderLocusVos.add(orderLocusVo);
        }

        log.info("订单轨迹-轨迹参数：{}", orderLocusVos);
        return orderLocusVos;
    }

    /**
     * 轨迹时间格式化：为空时回落当前时间，保证前端拿到的起止时间非空（原实现直接 format 会 NPE）。
     */
    private String formatLocusTime(LocalDateTime time) {
        return dtf.format(time == null ? LocalDateTime.now() : time);
    }
}
