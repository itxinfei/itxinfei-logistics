package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 到件提醒待通知订单（A-6 /《108》§3.1）
 *
 * <p>由 oms 内部端点 {@code /order/internal/pickup/remind-scan} 返回给 dispatch 的
 * {@code OutletReminderJob}：本服务已完成「扫描 + 原子置状态」，调用方只负责发短信，
 * 避免跨服务分布式事务。字段刻意只带通知所需信息，不含敏感留痕字段。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
public class PickupReminderDTO {

    /**
     * 订单id（String 遗留口径）
     */
    private String orderId;

    /**
     * 订单号（展示用；缺失时调用方回落 orderId）
     */
    private String orderNo;

    /**
     * 收件人姓名
     */
    private String receiverName;

    /**
     * 收件人手机号（短信通道目标）
     */
    private String receiverPhone;

    /**
     * 下单会员ID（member_info.id，可空；站内信用，本站内信由消费端自行取舍）
     */
    private String memberId;

    /**
     * 取件码
     */
    private String pickupCode;

    /**
     * 自提点组织ID（sys_org.id，String 遗留口径）
     */
    private String pickupOrgId;

    /**
     * 入自提点时间
     */
    private LocalDateTime pickupArriveTime;

    /**
     * 置写后的到件通知状态（1=7天提醒 / 2=14天提醒 / 3=退回触发）
     */
    private Integer pickupNoticeStatus;
}
