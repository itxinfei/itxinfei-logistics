package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典项（平台表 sys_dict_item）。
 *
 * <p>卡 A-2 / C24：仅用于读取 {@code pickup_time_slot} 等字典档位，不做通用字典服务
 * （auth 模块已有面向登录用户的 DictService）。{@code tenant_id} 由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@TableName("sys_dict_item")
public class SysDictItem implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.INPUT)
    private Long id;

    /** 字典类型ID（sys_dict_type.id） */
    private Long dictTypeId;

    /** 展示名（如 08:00-10:00） */
    private String label;

    /** 字典值（如 08-10） */
    private String value;

    /** 样式标签（info/warning/...） */
    private String tagType;

    /** 排序值（小者为先） */
    private Integer sortValue;

    /** 状态：1启用 0停用 */
    private Integer status;
}
