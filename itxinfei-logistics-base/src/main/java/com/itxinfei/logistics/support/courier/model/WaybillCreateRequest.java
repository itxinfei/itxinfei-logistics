package com.itxinfei.logistics.support.courier.model;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 创建电子面单的入参（111《111》§SPEC-2.1）。
 *
 * <p>只带渠道取号必需的最小字段：运费、时效等由渠道按自身口径回填。</p>
 *
 * <p><b>两套联系方式，别混用：</b></p>
 * <ul>
 *   <li>{@code receiverName/Phone/Address} 是脱敏值，只用于本地渲染与日志（PI-01 口径）；</li>
 *   <li>{@code *Plain} 是明文值，<b>只用于向快递公司下单</b>——第三方必须拿到真实收寄件人
 *       才出得了面单，这几个字段禁止写日志、禁止进模板渲染、禁止落库。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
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

    /** 收件人明文（仅向渠道下单用，禁止日志/渲染/落库） */
    private String receiverNamePlain;
    private String receiverPhonePlain;
    private String receiverAddressPlain;

    /** 寄件人明文（仅向渠道下单用，禁止日志/渲染/落库） */
    private String senderNamePlain;
    private String senderPhonePlain;
    private String senderAddressPlain;

    /** 货物名称（面单「内件品名」） */
    private String cargoName;

    /** 包裹件数（默认 1） */
    private Integer count;

    /** 总重量（kg，可空；极兔必填，其他公司非必填） */
    private BigDecimal weight;

    /** 备注（可空，渠道部分公司会印在面单上） */
    private String remark;
}
