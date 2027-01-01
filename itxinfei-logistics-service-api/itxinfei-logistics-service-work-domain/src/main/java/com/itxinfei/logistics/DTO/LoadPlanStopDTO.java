package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 配载方案单个停靠点（FTL-01 整车多点装卸）维护入参。
 *
 * <p>一次保存＝整趟车的停靠序列全量覆盖：前端把排好序的停靠点整体提交，服务层校验
 * 「seq 从 1 连续、同订单装点先于卸点、装货合计不超过允许载重」后软删旧序列重建，
 * 已产生打卡记录的点（status&gt;0）不允许被覆盖重排，避免抹掉现场事实。</p>
 *
 * <p>{@code items} 为该点的装卸明细；件重体留空时服务层回落装车清单的计划量。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class LoadPlanStopDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 停靠顺序 1 起连续（服务层按提交顺序重排，也可显式指定） */
    private Integer seq;

    /** 停靠类型 1装货 2卸货 3装卸 */
    private Integer stopType;

    /** 停靠机构 sys_org.id */
    private Long orgId;

    /** 停靠机构名称（留空按机构表缺失回显「未命名机构」） */
    private String orgName;

    /** 停靠详细地址 */
    private String address;

    /** 现场联系人 */
    private String contactName;

    /** 现场联系电话 */
    private String contactPhone;

    /** 计划到达时间 */
    private LocalDateTime planArriveTime;

    private String remark;

    /** 本点装卸明细 */
    private List<Item> items;

    /** 停靠点内的单条装卸明细 */
    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 订单ID oms_order.id */
        private Long orderId;

        /** 运单ID work_transport_order.id（可空） */
        private Long transportOrderId;

        /** 动作 1装货 2卸货 */
        private Integer action;

        private Integer quantity;
        private BigDecimal weight;
        private BigDecimal volume;
    }
}
