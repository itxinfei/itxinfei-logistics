package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 动态表单提交数据（《113》§1）：提交时快照 form_version/form_json/options_json，
 * 详情回显用提交时版本的规则，保证历史数据不随定义演进漂移。
 */
@Data
@TableName("wf_form_data")
public class WfFormData {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 表单标识 */
    private String formKey;

    /** 提交时定义版本快照 */
    private Integer formVersion;

    /** 提交时规则快照（详情回显用） */
    private String formJson;

    /** 提交时配置快照 */
    private String optionsJson;

    /** field -> value JSON */
    private String dataJson;

    /** 提交人（匿名提交为 NULL） */
    private Long createBy;

    private LocalDateTime createTime;

    @TableLogic
    private Integer deleted;
}
