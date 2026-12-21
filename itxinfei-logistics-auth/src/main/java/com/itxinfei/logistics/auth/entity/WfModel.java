package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审批流程模型（可编辑草稿）。
 *
 * <p>一个 model 对应一条业务流程（如「运费账单审批」），{@link #stagesJson} 是环节定义真源，
 * {@link #bpmnXml} 是给 bpmn-js 渲染的图形。发布（deploy）时把两者快照进
 * {@code wf_definition}，实例只引用定义，改模型不影响已发起流程。</p>
 */
@Data
@TableName("wf_model")
public class WfModel {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 流程名称 */
    private String name;

    /** 流程标识（创建后不可修改） */
    private String modelKey;

    /** 流程说明 */
    private String description;

    /** 模型版本号（每次保存 XML +1，仅展示用） */
    private Integer version;

    /** 环节定义 JSON：[{nodeId,nodeName,roleCodes,initiator}] */
    private String stagesJson;

    /** BPMN 2.0 XML（含 BPMNDiagram，供 bpmn-js 渲染与高亮） */
    private String bpmnXml;

    /** 最新发布定义 ID */
    private Long definitionId;

    /** 最新发布版本号 */
    private Integer publishedVersion;

    /** 最新定义是否停用：0启用 1停用 */
    private Integer suspended;

    /** 发布时间 */
    private LocalDateTime deploymentTime;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
