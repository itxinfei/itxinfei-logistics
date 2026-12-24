/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 分拣结果实体（装车清单：线路 + 装车序号）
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
 * EMS 分拣结果（EMS-02）：分拣产出的装车清单——命中线路 lineId + 同线路内装车序号 loadNo；
 * 同 tenant + waybillNo 唯一（重跑分拣幂等覆盖）。
 */
@Data
@TableName("ems_sort_result")
public class EmsSortResult implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    /** 运单号 */
    private String waybillNo;

    /** 订单ID */
    private Long orderId;

    /** 命中规则ID */
    private Long ruleId;

    /** 路由线路ID */
    private Long lineId;

    /** 装车序号（同线路内按优先级） */
    private Integer loadNo;

    /** 分拣时间 */
    private LocalDateTime sortTime;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
    /** 逻辑删除标记：全局 logic-delete-value=1；服务内多处手工 setDeleted(0) 也印证本意即逻辑删 */
    @TableLogic
    private Integer deleted;
}
