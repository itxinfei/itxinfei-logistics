package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 网点异常登记入参（A-6 /《108》§3.3、§4.2）
 *
 * <p>一个对象承载 4 类异常动作，具体字段按动作取用：</p>
 * <ul>
 *   <li>拒收：{@code reason}（登记原因，展示/审计用）；</li>
 *   <li>退回触发：仅 {@code operatorId}；</li>
 *   <li>改址：{@code targetPickupOrgId} 必填，{@code reason} 可空；</li>
 *   <li>破损：{@code complaintTitle}/{@code complaintDescription}/{@code attachments}。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
@Schema(description = "网点异常登记入参")
public class OutletExceptionCmd {

    /**
     * 订单id（String 遗留口径）：由内部端点从路径参数注入，忽略客户端传值，防篡改
     */
    private String orderId;

    /**
     * 操作人ID（sys_user.id，String 遗留口径）
     */
    private String operatorId;

    /**
     * 操作人所属网点组织ID（sys_org.id）：服务端强制校验订单 pickup_org_id 与其一致，防跨网点越权登记
     */
    private Long operatorOrgId;

    /**
     * 登记原因 / 备注
     */
    private String reason;

    /**
     * 改址目标自提点组织ID（仅改址动作必填）
     */
    private String targetPickupOrgId;

    /**
     * 破损工单标题（仅破损动作；缺省由服务侧按单号生成）
     */
    private String complaintTitle;

    /**
     * 破损描述（仅破损动作，必填）
     */
    private String complaintDescription;

    /**
     * 附件URL（JSON 文本，仅破损动作，可空）
     */
    private String attachments;
}
