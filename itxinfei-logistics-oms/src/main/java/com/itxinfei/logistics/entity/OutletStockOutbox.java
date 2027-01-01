package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 网点库存变更待发箱（K1，《107》§SPEC-3.3；迁移 V20261221_1630）。
 *
 * <p>用途：OMS 改订单与「网点 current_stock 变更」跨服务（auth 的 sys_org），无法同事务，
 * 故在 OMS 事务内先落本表（与订单改动同生共死），提交后由 XXL-Job 补偿重投到 auth；
 * 保证「订单状态推进了，库存迟早一致」，不会因 Feign 抖动永久丢更新。</p>
 *
 * <p>与 dispatch 的 {@code event_outbox} 同构但独立建表：库存事件属 oms 域，
 * 且不希望跨服务写同一张表。主键雪花 Long；tenant_id 显式落值（补发走 Job 线程，无请求上下文）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@Data
@TableName("oms_outlet_stock_outbox")
public class OutletStockOutbox implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待发送 */
    public static final int STATUS_PENDING = 0;

    /** 状态：已发送 */
    public static final int STATUS_SENT = 1;

    /** 状态：发送失败（重试超限，待人工处理） */
    public static final int STATUS_FAILED = 2;

    /** 主键（雪花） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 发布方租户ID */
    private Long tenantId;

    /** 事件ID（UUID，幂等去重键；重投不变） */
    private String eventId;

    /** 网点ID（sys_org.id） */
    private Long orgId;

    /** 库存变化量：入库 +1 / 取件核销 -1 / 退回 -1 */
    private Integer delta;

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
