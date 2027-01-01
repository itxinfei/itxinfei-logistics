package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;

/**
 * 妥投（签收/拒收）编排入参（C2 / SIG-006 跨服务签收一致性）。
 *
 * <p>背景：快递员妥投原本在 web-courier 的 {@code CourierController.delivered} 里连续发起
 * 三次跨服务写（运单 → 订单 → 派件任务），任一步失败都会留下「三方状态不一致」
 * （运单已签收但订单还停在派送中）。本 DTO 是 BFF 把写编排下沉到 itxinfei-logistics-work
 * 后的统一入参，由 work 的补偿表 {@code work_sign_compensation} 承接失败重试。</p>
 *
 * <p>幂等键 {@link #requestNo} 由 BFF 生成（建议 {@code 运单ID:状态码}），重复提交同一单据
 * 命中同一行，不会二次写三方状态。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-18
 */
@Data
public class SignApplyDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 幂等键（全局唯一，建议 运单ID:1或0）
     */
    private String requestNo;

    /**
     * 订单ID（oms_order.id，字符串口径，与 OrderFeign 一致）
     */
    private String orderId;

    /**
     * 运单ID（work_transport_order.id）
     */
    private Long transportOrderId;

    /**
     * 派件任务ID（work_pickup_dispatch_task.id）
     */
    private Long taskId;

    /**
     * true=签收(10)，false=拒收(11)
     */
    private Boolean signed;

    /**
     * 签收照片 URL 的 JSON 数组字符串（已由 BFF 过滤空白元素并限 3 张）
     */
    private String signPictures;

    /**
     * 手写签名图片URL（签收必填）
     */
    private String signSignature;

    /**
     * 签收备注 / 拒收原因（拒收必填）
     */
    private String signRemark;

    /**
     * 签收经度（GCJ-02，选填；随单据透传落 task 表）
     */
    private String signLng;

    /**
     * 签收纬度（GCJ-02，选填）
     */
    private String signLat;

    /**
     * 签收采集时间（移动端上报时刻，选填）
     */
    private String signTime;

    /**
     * 操作快递员 sys_user.id（仅审计留痕，不参与归属判定）
     */
    private String courierId;

    /**
     * 计划件数（C20 部分签收基准；选填，缺省视为全量。透传字段，判定与写库留批②-2）
     */
    private Integer planQuantity;

    /**
     * 实收件数（C20；少于计划判部分签收，透传至补偿表由 stepTask 消费）
     */
    private Integer receivedCount;

    /**
     * 部分签收原因（C20，透传）
     */
    private String partialReason;
}
