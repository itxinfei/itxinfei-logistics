package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 妥投（签收/拒收）本地消息补偿表（C2 / SIG-006）。
 *
 * <p>落地背景：快递员妥投要在运单、订单、派件任务三处写状态，历史上由 web-courier BFF
 * 顺序发起三次跨服务调用，任一步失败即留下三方不一致。现把写编排下沉到本服务，
 * 用本表做「本地消息表」：先落一行待处理，再按 {@link #step} 游标逐步推进；
 * 失败保留待处理并按 {@link #nextRetryTime} 退避，由 {@code SignCompensationRetryTask}
 * 定时续跑，直至成功或超重试上限转「失败待人工」。</p>
 *
 * <p>租户口径：本表<b>不参与</b>线程级多租户过滤（见 work 的 {@code WorkTenantLineHandler#ignoreTable}），
 * {@link #tenantId} 由代码显式落库；补偿线程没有请求头，靠处理单行前绑定
 * {@code TenantContextHolder} 保证对 oms 的 Feign 调用带对租户头。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-18
 */
@Data
@TableName("work_sign_compensation")
public class WorkSignCompensation implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 状态：待处理（含首次待执行与补偿等待中）
     */
    public static final int STATUS_PENDING = 0;

    /**
     * 状态：成功（三方状态已一致）
     */
    public static final int STATUS_SUCCESS = 1;

    /**
     * 状态：失败待人工（重试超限）
     */
    public static final int STATUS_FAILED = 2;

    /**
     * 步骤游标：未开始
     */
    public static final int STEP_NONE = 0;

    /**
     * 步骤游标：运单状态已落
     */
    public static final int STEP_TRANSPORT_ORDER = 1;

    /**
     * 步骤游标：订单状态已落
     */
    public static final int STEP_ORDER = 2;

    /**
     * 步骤游标：派件任务已落（终态，全部完成）
     */
    public static final int STEP_TASK = 3;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 租户ID（代码显式落库，不依赖线程上下文）
     */
    private Long tenantId;

    /**
     * 幂等键（BFF 生成，建议 运单ID:状态码）
     */
    private String requestNo;

    /**
     * 订单ID（oms_order.id）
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
     * 签收标记：1签收 0拒收
     */
    private Integer signed;

    /**
     * 签收照片 URL JSON 数组字符串
     */
    private String signPictures;

    /**
     * 手写签名图片URL
     */
    private String signSignature;

    /**
     * 签收备注 / 拒收原因
     */
    private String signRemark;

    /**
     * 签收经度（GCJ-02，选填）
     */
    private String signLng;

    /**
     * 签收纬度（GCJ-02，选填）
     */
    private String signLat;

    /**
     * 签收采集时间（移动端上报时刻，选填；与 work_pickup_dispatch_task.sign_time 同型）
     */
    private LocalDateTime signTime;

    /**
     * 操作快递员 sys_user.id（审计留痕）
     */
    private String courierId;

    /**
     * 计划件数（C20 部分签收透传；stepTask 写任务表用，批②-2 接入）
     */
    private Integer planQuantity;

    /**
     * 实收件数（C20 部分签收透传）
     */
    private Integer receivedCount;

    /**
     * 部分签收原因（C20 部分签收透传）
     */
    private String partialReason;

    /**
     * 状态：0待处理 1成功 2失败待人工
     */
    private Integer status;

    /**
     * 步骤游标：0未开始 1运单 2订单 3任务
     */
    private Integer step;

    /**
     * 已重试次数
     */
    private Integer retryCount;

    /**
     * 下次可执行时间（同时兼作多实例抢占租约：处理前原子后推，防止两个实例并发处理同一行）
     */
    private LocalDateTime nextRetryTime;

    /**
     * 最近一次失败原因
     */
    private String errorMsg;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /**
     * 成功时间
     */
    private LocalDateTime finishTime;
}
