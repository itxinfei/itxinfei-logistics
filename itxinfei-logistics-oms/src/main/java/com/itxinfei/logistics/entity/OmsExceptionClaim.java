package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 异常理赔（EXC-01 三段式：登记 → 定责 → 赔付）。
 *
 * <p>状态流转唯一真源在 {@code StateTransitionValidator#validateExceptionClaimTransition}
 * （EXCEPTION_CLAIM_TRANSITIONS：1→{2,4}、2→{3}、3/4 终态），本类不判断合法性。</p>
 *
 * <p>🔴 赔付不入支付通道：compensate_amount/compensate_type 仅作记账与状态推进。</p>
 */
@Data
@TableName("oms_exception_claim")
@Schema
public class OmsExceptionClaim implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 租户ID（多租户插件自动注入/过滤，代码无需手写）
     */
    private Long tenantId;

    /**
     * 订单ID（oms_order.id）
     */
    private Long orderId;

    /**
     * 运单ID（work_transport_order.id，可空）
     */
    private Long tranOrderId;

    /**
     * 异常类型（netty ExceptionType 名）
     */
    private String exceptionType;

    /**
     * 责任方（ResponsibleParty 名）：DRIVER/COURIER/STATION/CARRIER/CUSTOMER
     */
    private String responsibleParty;

    /**
     * 定责理由（ResponsibilityReason 名，枚举白名单禁自由文本）
     */
    private String responsibilityReason;

    /**
     * 赔付金额（元）
     */
    private BigDecimal compensateAmount;

    /**
     * 赔付方式（CompensateType 名）：FREIGHT_DEDUCTION/OFFLINE_TRANSFER
     */
    private String compensateType;

    /**
     * 状态：1登记 2已定责 3已赔付 4已取消
     */
    private Integer status;

    /**
     * 结案时限（登记时间 + deadline-days）
     */
    private LocalDateTime deadline;

    /**
     * 备注
     */
    private String remark;

    private Long registerBy;
    private LocalDateTime registerTime;
    private Long confirmBy;
    private LocalDateTime confirmTime;
    private Long compensateBy;
    private LocalDateTime compensateTime;
    private Long cancelBy;
    private LocalDateTime cancelTime;

    /**
     * 退回的自提点网点ID（sys_org.id，K1《107》§SPEC-3.3；库存 +1 目标）
     */
    private Long returnOrgId;

    /**
     * 退回操作人（sys_user.id）
     */
    private Long returnBy;

    /**
     * 退回时间（仅记录动作，不改 claim 状态——与三段式状态正交）
     */
    private LocalDateTime returnTime;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    // ==================== 非持久化字段 ====================

    /**
     * 是否超期（读时计算：status∈{1,2} 且 deadline < now）
     */
    @TableField(exist = false)
    private Boolean overdue;

    /**
     * 状态名称（列表展示用，读时按枚举翻译）
     */
    @TableField(exist = false)
    private String statusName;

    /**
     * 责任方中文名（列表展示用）
     */
    @TableField(exist = false)
    private String responsiblePartyName;

    /**
     * 赔付方式中文名（列表展示用）
     */
    @TableField(exist = false)
    private String compensateTypeName;

    /**
     * 定责理由中文名（详情展示用）
     */
    @TableField(exist = false)
    private String responsibilityReasonName;
}
