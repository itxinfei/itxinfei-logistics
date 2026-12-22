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
 * 客服工单（C19，闭环：客户发起 → 受理 → 处理 → 关闭，回写司机投诉次数）。
 *
 * <p>状态流转唯一真源在 {@code StateTransitionValidator#validateComplaintTransition}
 * （COMPLAINT_TRANSITIONS：1→{2,5}、2→{3}、3→{4}、4/5 终态），本类不判断合法性。</p>
 *
 * <p>数据落 oms 域 {@code exc_complaint_order}（与 {@link OmsExceptionClaim} 同库同域）。
 * 破损类工单可转 EXC-01 理赔并回填 {@code claimId}；{@code complaintCount}（work 模块 KPI）
 * 与理赔归因是两个独立指标，不合并（见《C19落地方案》D3）。</p>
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

    /** 来源：1客户端 2快递员 3后台代录 */
    private Integer source;

    /** 工单类型（ComplaintType 枚举名） */
    private String type;

    /** 标题 */
    private String title;

    /** 诉求描述 */
    private String description;

    /** 附件URL列表（JSON 文本；一期纯文字，列预留） */
    private String attachments;

    /** 优先级：1紧急 2普通 3低 */
    private Integer priority;

    /** 状态：ComplaintStatus 1待受理 2处理中 3已解决 4已关闭 5已取消 */
    private Integer status;

    /** 受理人 sys_user.id */
    private Long handlerId;

    /** 定责方（对齐理赔 responsibleParty 口径：DRIVER/COURIER/STATION/CARRIER/CUSTOMER） */
    private String responsibleParty;

    /** 定责司机（KPI complaintCount 回写键） */
    private Long responsibleDriverId;

    /** 处理结论 */
    private String handleResult;

    /** 破损转理赔回填 oms_exception_claim.id（可空） */
    private Long claimId;

    /** 处理时限（受理时按配置计算，参考 EXC 结案时限） */
    private LocalDateTime deadline;

    /** 关闭时间（终态，KPI 归因触发点） */
    private LocalDateTime closeTime;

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
}
