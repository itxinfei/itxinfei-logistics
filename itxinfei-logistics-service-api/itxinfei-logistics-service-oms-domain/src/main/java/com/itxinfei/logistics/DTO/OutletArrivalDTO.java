package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 自提点到货行（A-6 /《108》§4.2）
 *
 * <p>员工端「本网点到货列表」与客户「我的到件」共用同一归属字段
 * {@code oms_order.pickup_org_id}（sys_org.id，org_type=5），仅按状态过滤差异。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
public class OutletArrivalDTO {

    /**
     * 订单id（String 遗留口径）
     */
    private String orderId;

    /**
     * 订单号
     */
    private String orderNo;

    /**
     * 订单状态（OrderStatus code）
     */
    private Integer status;

    /**
     * 收件人姓名
     */
    private String receiverName;

    /**
     * 收件人手机号（脱敏由端侧处理）
     */
    private String receiverPhone;

    /**
     * 取件码
     */
    private String pickupCode;

    /**
     * 自提点组织ID（String 遗留口径）
     */
    private String pickupOrgId;

    /**
     * 入自提点时间
     */
    private LocalDateTime pickupArriveTime;

    /**
     * 到件通知状态 0=已通知 1=7天提醒 2=14天提醒 3=退回触发 4=已核销
     */
    private Integer pickupNoticeStatus;

    /**
     * 网点异常 0=无 1=拒收 2=退回 3=改址 4=破损
     */
    private Integer outletException;

    /**
     * 自取核销时间（空=未取）
     */
    private LocalDateTime pickupVerifyTime;

    /**
     * 核销方式 PICKUP_CODE/PICKUP_CODE_PHONE/PROXY
     */
    private String pickupVerifyMethod;
}
