package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 到自提点事件（A-6 /《108》到件通知触发源）
 *
 * <p>触发时机：{@code OrderServiceImpl.markPickupArrive} 事务提交后发布。到件入库本身不推进订单状态、
 * 也不产生状态变更事件，客户侧「件到了不知道」需要这条事件驱动站内信/短信通知。</p>
 *
 * <p>只带定位字段（orderId / pickupOrgId / arriveTime）：客户姓名与手机号由消费端经 oms 内部端点反查，
 * 避免敏感信息进入 MQ。</p>
 *
 * <p>事件标识：{@code ORDER_PICKUP_ARRIVED}；exchange {@code xinfei.domain.event.exchange}（topic），
 * 路由键同名。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class OrderPickupArrivedEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /**
     * 订单ID
     */
    private String orderId;

    /**
     * 自提点组织ID（sys_org.id，org_type=5）
     */
    private Long pickupOrgId;

    /**
     * 入自提点时间
     */
    private LocalDateTime arriveTime;

    public OrderPickupArrivedEvent() {
        super("ORDER_PICKUP_ARRIVED");
    }

    public OrderPickupArrivedEvent(String orderId, Long pickupOrgId, LocalDateTime arriveTime) {
        super("ORDER_PICKUP_ARRIVED");
        this.orderId = orderId;
        this.pickupOrgId = pickupOrgId;
        this.arriveTime = arriveTime;
    }
}
