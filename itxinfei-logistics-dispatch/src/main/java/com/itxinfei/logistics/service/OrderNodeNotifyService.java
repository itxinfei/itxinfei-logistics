package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyResult;

import java.time.LocalDateTime;

/**
 * 订单节点触达扫描服务（MSG-02 扩面：《55》MSG-02）。
 *
 * <p>由 {@code OrderNodeNotifyTask} 按租户调用；实现只做「扫库 → 逐单投站内信+短信」，
 * 不碰租户上下文（Job 已绑定），便于单测。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface OrderNodeNotifyService {

    /**
     * 扫描并投递一个租户的待触达节点。
     *
     * @param tenantId 租户（由 Job 从参数解析后传入，且已绑定到线程上下文）
     * @param after    节点时间下限（update_time &gt;= after）
     * @return 本轮结果；任何单租户异常都在内部消化成 failures，不抛出
     */
    OrderNodeNotifyResult scanAndNotify(long tenantId, LocalDateTime after);
}
