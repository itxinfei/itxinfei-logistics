package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单查询入参（C19，列表/导出共用筛选）。
 */
@Data
@Schema(description = "客服工单查询入参")
public class ComplaintQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "关联运单ID")
    private Long orderId;

    @Schema(description = "状态 ComplaintStatus.code")
    private Integer status;

    @Schema(description = "工单类型 ComplaintType 名")
    private String type;

    @Schema(description = "来源 1客户端 2快递员 3后台代录")
    private Integer source;

    @Schema(description = "定责方 ResponsibleParty 名")
    private String responsibleParty;

    @Schema(description = "仅看超期未结")
    private Boolean overdue;

    /** 发起人（客户端「我的工单」按当前登录用户 createBy 过滤） */
    @Schema(description = "发起人 sys_user.id")
    private Long createBy;

    @Schema(description = "SLA 场景 VILLAGE_OUTLET/TRUNK_LINE/CROSS_BORDER/VALUE_ADDED/DEFAULT")
    private String complaintScene;

    @Schema(description = "升级级别 0未升级 1剩余50% 2超时100%")
    private Integer escalationLevel;
}
