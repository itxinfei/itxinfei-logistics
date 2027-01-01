package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.EventOutboxEntity;
import com.itxinfei.logistics.mq.EventPublishCmd;

import java.util.List;

/**
 * 领域事件待发箱服务（D13）
 *
 * <p>发布语义：先落库（待发送）再尝试投递，投递结果回写状态；失败由
 * {@link #retryPending()} 定时补发，超限转「发送失败」并可经 {@link #resend(Long)} 人工重发。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
public interface IEventOutboxService {

    /**
     * 发布事件：幂等（同一 eventId 已发送则直接返回 true）
     *
     * @param cmd 事件发布命令
     * @return true=已交给 RabbitMQ；false=暂未送达（已留在待发箱等待补偿）
     */
    boolean publish(EventPublishCmd cmd);

    /**
     * 补偿扫描：补发所有到期的待发事件
     *
     * @return 本次发送成功条数
     */
    int retryPending();

    /**
     * 人工重发：把失败件重置为待发并立即尝试一次
     *
     * @param id 待发箱主键
     * @return true=本次已送达
     */
    boolean resend(Long id);

    /**
     * 查询发送失败件（运维/管理端用）
     *
     * @return 失败件列表（按更新时间倒序，最多 100 条）
     */
    List<EventOutboxEntity> listFailed();
}