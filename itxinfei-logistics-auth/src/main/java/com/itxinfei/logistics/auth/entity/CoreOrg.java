package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 组织（部门）。租户内树形结构，tree_path 以逗号包裹记录所有祖先，便于子孙查询。
 */
@Data
@TableName("sys_org")
public class CoreOrg {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属租户ID（由租户拦截器自动写入与过滤） */
    private Long tenantId;

    /** 名称 */
    private String name;

    /** 简称 */
    private String abbreviation;

    /** 父组织ID，根节点为 0 */
    private Long parentId;

    /** 部门类型 1分公司 2一级转运中心 3二级转运中心 4网点 */
    private Integer orgType;

    /** 省行政区划ID（dict_area.id） */
    private Integer provinceId;

    /** 市行政区划ID（dict_area.id） */
    private Integer cityId;

    /** 区县行政区划ID（dict_area.id） */
    private Integer countyId;

    /** 归属村（dict_area.id，level=4；可空，仅自提点使用） */
    private Long villageId;

    /** 详细地址 */
    private String address;

    /** 联系电话 */
    private String contractNumber;

    /** 负责人ID */
    private Long managerId;

    /** 树路径，形如 ,1,5, 以逗号包裹，根节点为 , */
    private String treePath;

    /** 排序值，升序 */
    private Integer sortValue;

    /** 启用状态：1 启用 0 禁用 */
    private Integer status;

    /** 描述 */
    private String description;

    /** 经度 */
    private BigDecimal longitude;

    /** 纬度 */
    private BigDecimal latitude;

    /** 营业时间 */
    private String businessHours;

    // ===== 村级三级网点扩展字段（《107》§SPEC-3.1，落点 sys_org；迁移 V20261221_1237）=====

    /** 行政层级：1县级 2镇级 3村级。与 orgType（经营类型）正交，不是同一套编码 */
    private Integer level;

    /** 经营性质：1自营 2加盟 3合作自提点 4自提柜 5快递代收点（见 OrgBizMode） */
    private Integer bizMode;

    /** 最大包裹容量 */
    private Integer capacity;

    /** 当前包裹数（冗余字段，入库 +1 / 出库 -1） */
    private Integer currentStock;

    /** 库存预警百分比，默认 80 */
    private Integer alertThreshold;

    /** 服务半径（km）；为空时按层级默认 县15/镇8/村5（《91》§SPEC-3.7） */
    private BigDecimal serviceRadiusKm;

    /** 补贴规则 id（预留，K3 /《111》） */
    private Long subsidyRuleId;

    /** 弱网适配模式：0=4G正常 1=离线优先 */
    private Integer weaknet;

    /** 网点联系人（联系电话沿用 contractNumber） */
    private String contactName;

    /** 子组织（仅树形查询时装配，非表字段） */
    @TableField(exist = false)
    private List<CoreOrg> children;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
