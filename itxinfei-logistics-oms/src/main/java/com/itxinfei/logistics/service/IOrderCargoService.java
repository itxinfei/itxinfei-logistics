package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.OrderCargo;

import java.util.List;

/**
 * 货物
 */
public interface IOrderCargoService extends IService<OrderCargo> {


    /**
     * 保存货物信息
     *
     * @param record 货物信息
     * @return 货物信息
     */
    OrderCargo saveSelective(OrderCargo record);

    /**
     * 获取货物列表
     *
     * @param tranOrderId 运单id
     * @param orderId     订单id
     * @return 货物列表
     */
    List<OrderCargo> findAll(String tranOrderId, String orderId);

    /**
     * 按订单聚合货物总件数 = SUM(oms_order_cargo.quantity)。
     *
     * <p>C20 部分签收「计划件数」的**后端权威源**：结算/判定一律以此为准，不信任客户端上报的 plan_quantity。
     * 无货物明细返回 0（调用方据此兜底，避免把 0 当有效计划）。</p>
     */
    int sumQuantityByOrderId(Long orderId);
}
