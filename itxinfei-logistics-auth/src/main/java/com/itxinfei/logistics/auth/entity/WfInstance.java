package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审批流程实例（一次发起 = 一条实例）。
 *
 * <p>{@link #stageIndex} 是线性环节模型里的游标：0 表示挂在第 1 个环节，
 * 等于环节总数表示已办完；驳回会把游标往回拨并补建对应环节的任务。</p>
 */
@Data
@TableName("wf_instance")
public class WfInstance {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    private Long definitionId;

    private String definitionKey;

    /** 实例名称（默认「流程名称-发起人-月日」，发起人可改） */
    private String processName;

    /** 业务主键（绑定表单时的数据 ID） */
    private String businessKey;

    private String formKey;

    private Long startUserId;

    private String startUserName;

    /** running / finished / terminated */
    private String status;

    /** 当前进行中环节下标（0 基） */
    private Integer stageIndex;

    private String deleteReason;

    /** 表单数据 + 流程变量快照（JSON） */
    private String dataJson;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
