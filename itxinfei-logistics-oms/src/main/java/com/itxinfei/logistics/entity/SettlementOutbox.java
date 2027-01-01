package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 签收结算待发箱（B-1，2026-12-24）。
 *
 * <p>用途：结算失败不再静默吞掉。签收事务内若 {@code settle} 返回失败即落本表一行（与订单改动同生共死），
 * 提交后由 XXL-Job 扫描重试；重试超限置「失败」待人工，避免应收结算单永久缺失无人知。</p>
 *
 * <p>口径与 {@link OutletStockOutbox} 对齐（同构独立建表、指数退避 30s→300s、最多 5 次）；
 * 主键雪花 Long；tenant_id 显式落值（补发走 Job 线程，无请求上下文）。
 * 本表不参与线程级多租户过滤（见 oms 的 {@code OmsTenantLineHandler#ignoreTable}），
 * 否则补偿任务按线程租户（回落 0）永远扫不到 tenant_id=1 的待发行。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-24
 */
@Data
@TableName("oms_settlement_outbox")
public class SettlementOutbox implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待发送 */
    public static final int STATUS_PENDING = 0;

    /** 状态：已发送（结算成功） */
    public static final int STATUS_SENT = 1;

    /** 状态：发送失败（重试超限，待人工处理） */
    public static final int STATUS_FAILED = 2;

    /** 主键（雪花） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 发布方租户ID（补发走 Job 线程，无请求上下文，必须显式落值） */
    private Long tenantId;

    /** 订单ID */
    private Long orderId;

    /** 运单ID（可为空） */
    private Long transportOrderId;

    /** 状态：0待发送 1已发送 2发送失败 */
    private Integer status;

    /** 已重试次数 */
    private Integer retryCount;

    /** 下次可投递时间（指数退避）；NULL=立即可发 */
    private LocalDateTime nextRetryTime;

    /** 最近一次投递失败原因 */
    private String errorMsg;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 投递成功时间 */
    private LocalDateTime sentTime;
}
