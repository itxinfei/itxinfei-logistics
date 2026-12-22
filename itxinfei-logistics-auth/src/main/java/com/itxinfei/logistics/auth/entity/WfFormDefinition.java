package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 动态表单定义（《113》§1）。契约真源为前端 {@code api/form/types.ts}。
 *
 * <p>status: 0草稿 1已发布 -1已停用；version 每次保存草稿 +1；渲染端仅允许取已发布态。
 * formKey 租户内唯一（创建后不可改），被 {@code wf_definition.form_key} 引用时禁止删除。</p>
 */
@Data
@TableName("wf_form_definition")
public class WfFormDefinition {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 表单标识（创建后不可修改） */
    private String formKey;

    /** 表单名称 */
    private String formName;

    /** 表单描述 */
    private String description;

    /** form-create rule 数组 JSON */
    private String formJson;

    /** 全局配置 JSON */
    private String optionsJson;

    /** 0草稿 1已发布 -1已停用 */
    private Integer status;

    /** 版本号（每次保存草稿 +1） */
    private Integer version;

    /** 匿名公开访问总开关 0否 1是 */
    private Integer isPublic;

    /** normal通用 workflow工作流 */
    private String category;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
