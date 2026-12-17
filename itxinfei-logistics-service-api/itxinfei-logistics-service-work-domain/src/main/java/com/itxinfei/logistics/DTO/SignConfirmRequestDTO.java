package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 签收补偿确认请求（C2 签收跨服务补偿）
 *
 * <p>快递员「妥投」时由 BFF 组装：一次签收 = 运单签收 + 订单签收 + 派件任务妥投。
 * work 侧以本请求落本地消息表 {@code work_sign_compensation}，在同一本地事务里完成
 * 运单/派件任务写入，再中继订单状态到 oms；失败由定时任务按幂等重放。</p>
 */
@Data
@Schema(description = "签收补偿确认请求")
public class SignConfirmRequestDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 幂等键：一次签收固定为 {@code SIGN-<运单ID>}，重放/重复提交共用同一行消息
     */
    @Schema(description = "签收幂等键")
    private String signNo;

    @Schema(description = "订单ID（oms 口径 String）")
    private String orderId;

    @Schema(description = "运单ID（work 口径 Long）")
    private Long transportOrderId;

    @Schema(description = "派件任务ID（work 口径 Long）")
    private Long taskId;

    @Schema(description = "true=签收 false=拒收")
    private Boolean signed;

    /**
     * 结算方式快照（PREPAID/POSTPAID/UNKNOWN），签收瞬间固化，后续不再重算
     */
    @Schema(description = "结算方式快照")
    private String settlementMode;

    @Schema(description = "操作人（快递员 sys_user.id）")
    private String operatorId;

    @Schema(description = "签收照片 JSON 数组字符串")
    private String signPictures;

    @Schema(description = "签收签名")
    private String signSignature;

    @Schema(description = "签收/拒收备注")
    private String signRemark;
}
