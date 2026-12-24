/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 收件登记实体（收件即建运单，与 oms_order 一一对应）
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * EMS 收件登记（EMS-01）
 *
 * <p>收件登记与订单一一对应：运单号 = 订单号口径，订单由既有 OrderService 链路创建
 * （网点自寄路径），本服务只登记称重复核与收件清单留痕。</p>
 */
@Data
@TableName("ems_intake_record")
public class EmsIntakeRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 租户ID（多租户插件补入） */
    private Long tenantId;

    /** 运单号（与订单号一致口径） */
    private String waybillNo;

    /** 关联订单ID（收件即建单） */
    private Long orderId;

    /** 收件网点ID */
    private Long stationId;

    /** 收件快递员ID */
    private Long courierId;

    /** 称重复核重量(kg) */
    private BigDecimal grossWeight;

    /** 件数 */
    private Integer pieceCount;

    /** 收件人姓名快照 */
    private String receiverName;

    /** 收件人电话快照 */
    private String receiverPhone;

    /** 目的地文本（分拣路由匹配键） */
    private String destinationText;

    /** 分拣状态：0待分拣 1已分拣 */
    private Integer sortStatus;

    /** 交接状态：0未交接 1已交接 */
    private Integer handoverStatus;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
    /** 逻辑删除标记：全局 logic-delete-value=1；服务内多处手工 setDeleted(0) 也印证本意即逻辑删 */
    @TableLogic
    private Integer deleted;
}
