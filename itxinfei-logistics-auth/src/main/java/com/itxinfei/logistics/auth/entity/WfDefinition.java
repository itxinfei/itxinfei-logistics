package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审批流程定义（发布快照）。
 *
 * <p>同一 model 每次发布生成一条新版本定义；实例创建后永远指向它当时用的定义，
 * 因此后续改模型不会让在途实例「变形」。</p>
 */
@Data
@TableName("wf_definition")
public class WfDefinition {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 来源模型 ID */
    private Long modelId;

    /** 流程定义名称 */
    private String name;

    /** 流程定义标识（= model.modelKey） */
    private String definitionKey;

    /** 定义版本号 */
    private Integer version;

    /** 发布时快照的环节定义 JSON */
    private String stagesJson;

    /** 发布时快照的 BPMN XML */
    private String bpmnXml;

    /** 绑定发起表单标识（空=无表单，发起后直接进第一个环节） */
    private String formKey;

    /** 0启用 1停用（停用后不可发起，在途实例不受影响） */
    private Integer suspended;

    private LocalDateTime deployTime;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
