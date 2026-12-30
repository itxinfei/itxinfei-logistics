package com.itxinfei.logistics.support.courier.model;

import lombok.Data;

/**
 * 创建电子面单的入参（111《111》§SPEC-2.1）。
 *
 * <p>只带渠道取号必需的最小字段：运费、时效等由渠道按自身口径回填。
 * 收货信息已在 BFF 侧脱敏后再进来，本对象不做二次脱敏。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Data
public class WaybillCreateRequest {

    /** oms_order.id */
    private Long orderId;

    /** 订单号 */
    private String orderNo;

    /** 运输单号（可空；本地渲染时优先用它当面单号） */
    private String transportOrderNo;

    /** 承运商 code（用于路由到具体渠道，如 SF / ZTO），可空 */
    private String carrierCode;

    private String receiverName;
    private String receiverPhone;
    private String receiverAddress;
}
