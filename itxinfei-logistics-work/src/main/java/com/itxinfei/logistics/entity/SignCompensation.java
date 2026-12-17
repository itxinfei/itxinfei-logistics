package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 签收补偿消息（C2 签收跨服务补偿）
 *
 * <p>本地消息表：一次签收 = 运单签收(work) + 订单签收(oms) + 派件任务妥投(work)。
 * work 在本地事务里写消息 + 运单 + 派件任务，提交后中继订单状态到 oms；
 * 中继失败留在 {@link #STATUS_PENDING}，由定时任务按 {@link #signNo} 幂等重放，
 * 解决「第一段成功、第二/三段失败」的半成功问题。</p>
 */
@Data
@TableName("work_sign_compensation")
public class SignCompensation implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待中继（本地已提交，订单状态未确认） */
    public static final int STATUS_PENDING = 0;

    /** 已完成（运单/订单/派件任务三方一致） */
    public static final int STATUS_DONE = 1;

    /** 重试耗尽（需人工介入，不再自动重试） */
    public static final int STATUS_FAILED = 2;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 幂等键：SIGN-{运单ID}，唯一索引 uk_sign_no 兜底并发重复提交 */
    private String signNo;

    /** 订单ID（oms 口径，String 防雪花精度丢失） */
    private String orderId;

    /** 运单ID */
    private Long transportOrderId;

    /** 派件任务ID */
    private Long taskId;

    /** true=签收 false=拒收 */
    private Boolean signed;

    /** 结算方式快照：PREPAID / POSTPAID / UNKNOWN（签收瞬间固化） */
    private String settlementMode;

    /** 操作人（快递员ID） */
    private String operatorId;

    /** 签收照片 JSON 数组字符串 */
    private String signPictures;

    /** 签收签名 */
    private String signSignature;

    /** 签收/拒收备注 */
    private String signRemark;

    /** 状态：0待中继 1已完成 2重试耗尽 */
    private Integer status;

    /** 已重试次数 */
    private Integer retryCount;

    /** 下次重试时间（创建时给足 BFF 完成首轮的时间窗） */
    private LocalDateTime nextRetryTime;

    /** 最近一次失败原因（截断落库，便于排障） */
    private String lastError;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
