package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * sys_org 只读投影（work 侧）—— 111 补贴结算取网点层级/经营性质用。
 *
 * <p>sys_org 的属主是 itxinfei-logistics-auth（{@code CoreOrg}），但全库同库共享
 * （oms/base/dispatch 均直接以 org_id 关联、base 的 DemoDataGenerator 直查 sys_org）。
 * 本投影只映射补贴结算需要的列，避免为了读两个字段引入跨服务 Feign 往返；
 * 不新增任何写入路径，不改变 sys_org 的属主关系。</p>
 */
@Data
@TableName("sys_org")
public class SysOrgProjection implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 名称 */
    private String name;

    /** 部门类型 1分公司 2一级转运中心 3二级转运中心 4网点 */
    private Integer orgType;

    /** 行政层级 1县 2镇 3村（仅网点有值） */
    private Integer level;

    /** 经营性质 1自营 2加盟 3合作自提点 4自提柜 5快递代收点 */
    private Integer bizMode;

    /** 补贴规则ID（预留列，本功能接上消费方：优先于通用规则） */
    private Long subsidyRuleId;

    /** 启用状态 1启用 0禁用 */
    private Integer status;

    private Long tenantId;

    /** 逻辑删除：0 未删 1 已删（sys_org 属主 auth，本投影只读过滤用） */
    @TableLogic
    private Integer deleted;
}
