package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 客服工单（C19，《86》§7.3 6 态重做，闭环：提交 → 受理 → 定责 → 赔付 → 关闭 / 驳回）。
 *
 * <p>状态流转唯一真源在 {@code StateTransitionValidator#validateComplaintTransition}
 * （COMPLAINT_TRANSITIONS：1→{2,6}、2→{3,6}、3→{4,5}、4→{5}、5/6 终态），本类不判断合法性。</p>
 *
 * <p>数据落 oms 域 {@code exc_complaint_order}（与 {@link OmsExceptionClaim} 同库同域）。
 * 破损类工单可转 EXC-01 理赔并回填 {@code exceptionClaimId}；{@code complaintCount}（work 模块 KPI）
 * 与理赔归因是两个独立指标，不合并。</p>
 *
 * <p>为兼容存量前端，保留旧字段名（type/responsibleParty/claimId/closeTime）的读写委托方法，
 * 新代码一律使用《86》§7.3 改名后的字段。</p>
 */
@Data
@TableName("exc_complaint_order")
@Schema
public class OmsComplaintOrder implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID（多租户插件自动注入/过滤，代码无需手写） */
    private Long tenantId;

    /** 工单号 */
    private String orderNo;

    /** 关联运单 oms_order.id（可空，无单也可投诉平台/客服服务） */
    private Long orderId;

    /** 会员ID（《86》§7.3 新增，兼容存量可空） */
    private Long memberId;

    /** 来源：1客户端 2快递员 3后台代录 */
    private Integer source;

    /** 投诉原因类型（ComplaintType 枚举名，原 type） */
    private String reasonType;

    /** 标题 */
    private String title;

    /** 诉求描述 */
    private String description;

    /** 附件URL列表（JSON 文本；一期纯文字，列预留） */
    private String attachments;

    /** 优先级：1紧急 2普通 3低 */
    private Integer priority;

    /** 状态：ComplaintStatus 1已提交 2已受理 3已定责 4已赔付 5已关闭 6已驳回 */
    private Integer status;

    /** 受理人 sys_user.id */
    private Long handlerId;

    /** 定责方向（对齐理赔 responsibleParty 口径：DRIVER/COURIER/STATION/CARRIER/CUSTOMER，原 responsibleParty） */
    private String faultDirection;

    /** 定责司机（KPI complaintCount 回写键） */
    private Long responsibleDriverId;

    /** 定责明细（《86》§7.3 从 handleResult 拆出） */
    private String faultDetail;

    /** 处理结论 */
    private String handleResult;

    /** 驳回原因（REJECTED 终态必填） */
    private String rejectReason;

    /** 关闭备注 */
    private String closeRemark;

    /** 破损转理赔回填 oms_exception_claim.id（原 claimId） */
    private Long exceptionClaimId;

    /** 处理时限（受理时按配置计算，参考 EXC 结案时限） */
    private LocalDateTime deadline;

    /** SLA 场景（VILLAGE_OUTLET/TRUNK_LINE/CROSS_BORDER/VALUE_ADDED/DEFAULT） */
    private String complaintScene;

    /** SLA 截止时间（创建时按场景算好） */
    private LocalDateTime slaDeadline;

    /** SLA 状态：0未超时 1剩余50% 2已超时 */
    private Integer slaBreached;

    /** 升级级别：0未升级 1剩余50%升级 2超时100%升级 */
    private Integer escalationLevel;

    /** 解决/关闭时间（原 closeTime，终态，KPI 归因触发点） */
    private LocalDateTime resolveTime;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    // ==================== 非持久化字段 ====================

    /** 状态名称（列表展示用，读时按枚举翻译） */
    @TableField(exist = false)
    private String statusName;

    /** 工单类型中文名（列表展示用） */
    @TableField(exist = false)
    private String typeName;

    // ==================== 旧字段兼容委托（过渡期，禁止新代码使用） ====================

    /** @deprecated 改用 {@link #getReasonType()} */
    @Deprecated
    public String getType() {
        return reasonType;
    }

    /** @deprecated 改用 {@link #setReasonType(String)} */
    @Deprecated
    public void setType(String type) {
        this.reasonType = type;
    }

    /** @deprecated 改用 {@link #getFaultDirection()} */
    @Deprecated
    public String getResponsibleParty() {
        return faultDirection;
    }

    /** @deprecated 新字段由 Lombok 生成 getter/setter */
    @Deprecated
    public Long getClaimId() {
        return exceptionClaimId;
    }

    /** @deprecated 改用 {@link #getResolveTime()} */
    @Deprecated
    public LocalDateTime getCloseTime() {
        return resolveTime;
    }
}
