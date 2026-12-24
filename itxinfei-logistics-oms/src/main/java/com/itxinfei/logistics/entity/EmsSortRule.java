/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 分拣路由规则实体（目的地前缀 → 线路路由）
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * EMS 分拣路由规则（EMS-02）：目的地前缀 startsWith 匹配 → 命中线路 + 时效档；
 * 多规则命中时按 priority 小者先匹配，规则调整后路由结果随之变化。
 */
@Data
@TableName("ems_sort_rule")
public class EmsSortRule implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    /** 规则名称 */
    private String ruleName;

    /** 目的地前缀（省市或区划码，startsWith 匹配） */
    private String destinationPrefix;

    /** 命中路由线路ID（base 线路） */
    private Long lineId;

    /** 时效档：1标准 2加急 */
    private Integer timeLevel;

    /** 规则优先级（小者先匹配） */
    private Integer priority;

    /** 1启用 0停用 */
    private Integer status;

    private String remark;
    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
    /** 逻辑删除标记：全局 logic-delete-value=1；服务内多处手工 setDeleted(0) 也印证本意即逻辑删 */
    @TableLogic
    private Integer deleted;
}
