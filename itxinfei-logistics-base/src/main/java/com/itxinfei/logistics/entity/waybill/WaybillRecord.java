package com.itxinfei.logistics.entity.waybill;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 电子面单记录（A-5 /《104-电子面单MVP规格》§4.3 + 验收补 status 列）
 *
 * <p>签收成功即创建一条 UNPRINTED 记录；打印后置 PRINTED 并累计 printCount。
 * htmlContent 为渲染后的 HTML，<b>仅存脱敏值</b>（PI-01：姓名隐≥1字、电话隐≥6位、地址隐户室号）；
 * 明文只在 oms_order 等源表，不在本表落。</p>
 */
@Data
@TableName("waybill_record")
public class WaybillRecord {

    /** 状态：未打印 */
    public static final int STATUS_UNPRINTED = 0;
    /** 状态：已打印 */
    public static final int STATUS_PRINTED = 1;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID（多租户隔离） */
    private Long tenantId;

    /** 订单ID（oms_order.id，关联键：按订单查面单 / 越权校验用；orderNo 只是展示号） */
    private Long orderId;

    /** 订单号（oms_order.order_no） */
    private String orderNo;

    /** 运输单号（work_transport_order.id 的字符串形态） */
    private String transportOrderNo;

    /**
     * 面单/运单号（111 §SPEC-2 接入真实渠道后落渠道返回号）。
     *
     * <p>本地渲染渠道没有第三方单号，此值与 orderNo 相同（由 service 兜底写入），
     * 保证面单「运单号」一栏永远有值。</p>
     */
    private String waybillNo;

    /**
     * 派件任务ID（work_pickup_dispatch_task.id）：生成时的那次签收任务，
     * 用于回溯签名/派送员，避免同单多次派送时取错人。
     */
    private Long dispatchTaskId;

    /** 所用模板 */
    private Long templateId;

    /** 状态 0未打印 1已打印 */
    private Integer status;

    /** MinIO 对象 URL（PDF）；异步生成，可能为空 */
    private String pdfUrl;

    /** 渲染后的 HTML（脱敏值） */
    private String htmlContent;

    /** 累计打印次数 */
    private Integer printCount;

    /** 最后打印时间 */
    private LocalDateTime lastPrintAt;

    /** 最后打印人 userId */
    private Long lastPrintBy;

    /** 电子签名图（work_pickup_dispatch_task.sign_signature） */
    private String signImageUrl;

    /**
     * 签收派送员 userId（非表字段）：由 service 从 work_pickup_dispatch_task.courier_id 填充，
     * 供司机端打印做「本人校验」（record.courierId == 当前登录人），不落库、不外泄。
     */
    @TableField(exist = false)
    private Long courierId;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
