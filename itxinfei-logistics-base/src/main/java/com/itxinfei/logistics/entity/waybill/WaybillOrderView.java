package com.itxinfei.logistics.entity.waybill;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 面单渲染用的订单投影（读 oms_order，跨域只读）。
 *
 * <p><b>只读</b>：本类仅用于面单渲染查询，不做任何写操作；明文地址/电话在此取出后
 * 立即在渲染层脱敏（PI-01），不落库、不外发。</p>
 *
 * <p>运费口径：dev 阶段取 {@code oms_order.amount}（订单金额）作为「运费」展示位，
 * 待 oms_order_fee 按 fee_code 拆分接入后再改为运费合计（见《104》§3.2 待办说明）。</p>
 */
@Data
public class WaybillOrderView {

    private Long orderId;

    /** 租户ID（取自 oms_order，落库与越权校验基准） */
    private Long tenantId;

    private String orderNo;

    /**
     * 快递承运商编码（oms_order.carrier_code）：面单按此路由到对应渠道，
     * 空则走 {@code xinfei.courier.default-code}（111 §SPEC-2.3）。
     */
    private String carrierCode;

    /** 寄件人姓名（明文，仅渲染前使用） */
    private String senderName;

    /** 寄件人电话（明文，仅渲染前使用） */
    private String senderPhone;

    /** 寄件详细地址（明文，仅渲染前使用） */
    private String senderAddress;

    /** 收件人姓名（明文，仅渲染前使用） */
    private String receiverName;

    /** 收件人电话（明文，仅渲染前使用） */
    private String receiverPhone;

    /** 收件详细地址（明文，仅渲染前使用） */
    private String receiverAddress;

    /** 费用展示位（= oms_order.amount） */
    private BigDecimal freight;

    /** 备注 */
    private String remark;
}
