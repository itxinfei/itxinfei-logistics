package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审批任务（待办 + 已办 + 审批记录三合一）。
 *
 * <p>办理人归属两种：指定 {@link #assigneeId}（发起人本环节），或按
 * {@link #roleCodes} 候选角色——待办列表对「拥有其中任一角色」的用户可见，
 * 任一人办理后同环节其余待办自动置 cancelled（抢办语义）。</p>
 */
@Data
@TableName("wf_task")
public class WfTask {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    private Long instanceId;

    private String definitionKey;

    /** 任务名称（= 环节名称） */
    private String name;

    /** 环节下标 */
    private Integer stageIndex;

    /** BPMN 节点 ID（= 环节 ID，用于流程图高亮与驳回定位） */
    private String nodeId;

    /** 候选角色编码，逗号分隔（空=仅 assigneeId 可办） */
    private String roleCodes;

    /** 指定办理人 ID */
    private Long assigneeId;

    /** 办理人账号（办结后有值） */
    private String assigneeName;

    /** pending / completed / cancelled */
    private String status;

    /** completed 时的动作：complete / reject */
    private String action;

    private String comment;

    private LocalDateTime createTime;

    private LocalDateTime endTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
