package com.itxinfei.logistics.DTO.ops;

/**
 * RabbitMQ 队列运行态快照（来源：管理接口 {@code GET /api/queues}）。
 *
 * <p>只保留告警判定真正要用的五项；管理接口返回的 60+ 字段一律丢弃，
 * 避免把 broker 内部结构泄进日志。</p>
 *
 * @param name      队列名
 * @param state     状态（running / idle / flow …）
 * @param ready     待消费条数
 * @param unacked   已投递未确认条数
 * @param consumers 消费者数量（0 表示无人消费）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public record RabbitQueueStat(String name, String state, long ready, long unacked, int consumers) {

    /**
     * 积压总量：待消费 + 未确认。
     *
     * @return 积压条数
     */
    public long backlog() {
        return ready + unacked;
    }

    /**
     * 是否「无人消费但有积压」——这是比单纯堆高更严重的信号（消费端挂了）。
     *
     * @return true 表示有积压且没有消费者
     */
    public boolean noConsumerWithBacklog() {
        return consumers == 0 && ready > 0;
    }
}
