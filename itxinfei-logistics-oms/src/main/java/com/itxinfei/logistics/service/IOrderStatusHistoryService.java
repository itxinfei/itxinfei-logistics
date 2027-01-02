package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.OrderStatusHistory;

import java.util.List;

/**
 * 订单状态流转历史服务（《112》§3.2 末端节点 OUTLETS_WAREHOUSE 的数据源）。
 *
 * <p>写：{@code OrderServiceImpl.updateById} 在状态真正变化时调用一次；
 * 读：留给后续版本的全链路聚合器与状态溯源。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public interface IOrderStatusHistoryService {

    /**
     * 记录一次状态变更。
     *
     * <p><b>失败不抛</b>：状态本身已经落库成功，历史行缺失只影响轨迹展示，
     * 不该把正常业务（下单/交件/签收）拖垮——实现内部降级为错误日志。</p>
     *
     * @param orderId    订单ID
     * @param fromStatus 变更前状态（可空）
     * @param toStatus   变更后状态（必填）
     * @param operatorId 操作人（可空）
     * @param source     触发来源标识（可空，缺省 UPDATE_BY_ID）
     */
    void record(Long orderId, Integer fromStatus, Integer toStatus, Long operatorId, String source);

    /** 按订单查历史（时间升序），供聚合器生成末端节点；订单无历史时返回空表 */
    List<OrderStatusHistory> listByOrderId(Long orderId);

    /**
     * 批量按订单查历史（时间升序，一次 {@code IN} 查询）。
     *
     * <p>供 BFF 的全链路轨迹批量场景（管理端 batch 一次最多 100 单）使用，避免逐单调 Feign；
     * 入参为空直接返回空表，不产生 {@code IN ()} 语法错误。</p>
     *
     * @param orderIds 订单ID集合（可空/空集合）
     * @return 命中的历史行（按 change_time 升序）；无命中返回空表
     */
    List<OrderStatusHistory> listByOrderIds(List<Long> orderIds);
}
