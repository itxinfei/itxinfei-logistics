package com.itxinfei.logistics.service.dto;

import lombok.Data;

/**
 * 自提核销入参（A-6 /《108》§3.2.1 三种核销模式）
 *
 * <p>模式由入参组合判定，落 {@code oms_order.pickup_verify_method}：</p>
 * <ul>
 *   <li>有 {@code confirmerName}/{@code confirmerPhone} → {@code PROXY}（网点代取，三项 + 照片必填）</li>
 *   <li>否则一律 {@code PICKUP_CODE_PHONE}（客户自取双因子，{@code phoneSuffix} 必填且须与收件人手机号后 4 位一致）</li>
 *   <li>{@code PICKUP_CODE} 单因子档仅保留给历史数据，新请求不再命中（2026-12-28 拍板强制双因子）</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
public class PickupVerifyCmd {

    /**
     * 订单id（String 遗留口径）
     */
    private String orderId;

    /**
     * 核销人ID（sys_user.id）
     */
    private String verifierId;

    /**
     * 取件码（入库时生成，须一致）
     */
    private String pickupCode;

    /**
     * 客户手机号后 4 位（PICKUP_CODE_PHONE 模式必填）
     */
    private String phoneSuffix;

    /**
     * 代取人姓名（PROXY 模式必填）
     */
    private String confirmerName;

    /**
     * 代取人手机号（PROXY 模式必填）
     */
    private String confirmerPhone;

    /**
     * 核销照片 URL（PROXY 模式必填）
     */
    private String confirmPhoto;
}
