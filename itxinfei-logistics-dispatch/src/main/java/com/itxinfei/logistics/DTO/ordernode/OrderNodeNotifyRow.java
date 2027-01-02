package com.itxinfei.logistics.DTO.ordernode;

import lombok.Data;

import java.io.Serializable;

/**
 * 待触达订单行（MSG-02 节点扩面扫描结果）。
 *
 * <p>只带触达必须的最小字段，避免把整张 {@code oms_order} 拉进内存：
 * 订单号与手机号用于文案，会员 ID 用于站内信收件人。</p>
 *
 * <p>列别名由 {@code OrderNodeNotifyMapper} 的 SQL 显式给出（{@code AS order_id} 等），
 * 依赖 MyBatis 的下划线转驼峰映射，改名时两边要同步。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class OrderNodeNotifyRow implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 订单ID（oms_order.id，即业务主键与短信幂等键的一部分） */
    private Long orderId;

    /** 下单会员 member_info.id；为空表示后台代下单/散客，无站内信通道 */
    private Long memberId;

    /** 订单号（展示用，可为空，为空时文案回落订单ID） */
    private String orderNo;

    /** 收件人手机号（短信优先） */
    private String receiverPhone;

    /** 寄件人手机号（收件人缺失时兜底） */
    private String senderPhone;
}
