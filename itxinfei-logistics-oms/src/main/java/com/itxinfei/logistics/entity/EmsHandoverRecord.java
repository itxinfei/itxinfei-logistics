/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 发运交接留痕实体（交接单号 + 线路 + 运单数/总重）
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * EMS 发运交接（EMS-03）：发运交接登记——按线路汇总交接运单数与总重，
 * 交出/接收网点留痕；派件流转复用既有 DIS 取派件链路（本表只记交接事实）。
 */
@Data
@TableName("ems_handover_record")
public class EmsHandoverRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    /** 交接单号 */
    private String handoverNo;

    /** 发运线路ID */
    private Long lineId;

    /** 交接运单数 */
    private Integer waybillCount;

    /** 交接总重量(kg) */
    private BigDecimal totalWeight;

    /** 交出网点 */
    private Long fromStationId;

    /** 接收网点/转运中心 */
    private Long toStationId;

    /** 交接人 */
    private Long handoverBy;

    /** 交接时间 */
    private LocalDateTime handoverTime;

    private String remark;
    /** 本次交接生成的派件任务数（非表字段，仅接口回传） */
    @TableField(exist = false)
    private Integer dispatchTaskCreated;
    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
    /** 逻辑删除标记：全局 logic-delete-value=1；服务内多处手工 setDeleted(0) 也印证本意即逻辑删 */
    @TableLogic
    private Integer deleted;
}
