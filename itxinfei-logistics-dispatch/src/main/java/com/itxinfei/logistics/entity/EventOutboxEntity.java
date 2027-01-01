package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 领域事件待发箱（event_outbox，D13）
 *
 * <p>落地背景：{@code EventPublisher} 位于 itxinfei-logistics-common，common 与各 BFF 均无数据源，
 * 无法落库，故 outbox 统一落在 itxinfei-logistics-dispatch（DB + RabbitMQ + xxl-job 齐备）。
 * 投递链路：先 insert 本表（待发送）→ 立即尝试发送一次 → 成功置「已发送」，
 * 失败保留「待发送」并按退避等待 xxl-job 补偿；超限置「发送失败」待人工重发。</p>
 *
 * <p>主键雪花 Long；tenant_id 显式声明并赋值（事件自带租户，不能依赖多租户插件按请求线程填充，
 * 补发走 Job 线程没有租户上下文）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Data
@TableName("event_outbox")
public class EventOutboxEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 状态：待发送（含首次待发与补发等待中）
     */
    public static final int STATUS_PENDING = 0;

    /**
     * 状态：已发送
     */
    public static final int STATUS_SENT = 1;

    /**
     * 状态：发送失败（重试超限，待人工处理/重发）
     */
    public static final int STATUS_FAILED = 2;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 发布方租户ID（来自事件）
     */
    private Long tenantId;

    /**
     * 事件ID（全局唯一，幂等去重键）
     */
    private String eventId;

    /**
     * 事件类型（= MQ routingKey）
     */
    private String eventType;

    /**
     * 事件负载 JSON
     */
    private String payload;

    /**
     * 状态：0-待发送 1-已发送 2-发送失败
     */
    private Integer status;

    /**
     * 已重试发送次数
     */
    private Integer retryCount;

    /**
     * 下次可补发时间（退避后）；NULL=立即可发
     */
    private LocalDateTime nextRetryTime;

    /**
     * 最近一次发送失败原因
     */
    private String errorMsg;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 发送成功时间
     */
    private LocalDateTime sentTime;
}