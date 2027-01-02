package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanFreight;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 配载方案（零担拼车组）运费按订单分摊服务（POD-07）。
 *
 * <p>与 C26 趟成本分摊（{@code ICostAllocationService}）的分工：C26 拆的是「这趟车的成本」，
 * 面向财务利润；本服务拆的是「这车收到的整车运费」，面向客户运费结算——两者共用同一套
 * 权重解析与最大余数法，但数据源与落表不同（本服务读 {@code work_load_plan_order}、
 * 写 {@code work_load_plan_freight}）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface ILoadPlanFreightService {

    /**
     * 试算：按策略把整车运费拆到各订单，不落库。
     *
     * @param planId       配载方案ID
     * @param totalFreight 整车运费总额（元）
     * @param strategy     策略 QUANTITY/WEIGHT/VOLUME/EQUAL，留空按 WEIGHT
     * @return 含 items 试算明细与降级标注的视图对象
     */
    Map<String, Object> preview(Long planId, BigDecimal totalFreight, String strategy);

    /**
     * 确认分摊：软删该方案旧有效批次后落新批次（重复调用结果幂等覆盖）。
     *
     * @param planId       配载方案ID
     * @param totalFreight 整车运费总额（元）
     * @param strategy     策略 QUANTITY/WEIGHT/VOLUME/EQUAL，留空按 WEIGHT
     * @param operatorId   操作人
     */
    Map<String, Object> allocate(Long planId, BigDecimal totalFreight, String strategy, Long operatorId);

    /** 查该方案当前有效分摊明细（跨批次，仅 deleted=0） */
    List<WorkLoadPlanFreight> listByPlan(Long planId);

    /**
     * 查某订单的全部有效分摊记录（POD-07 需求②「账单透明」/ 需求④「多对多分摊」）。
     *
     * <p>一个客户可跨多车（同一订单在多个拼车方案里各分摊一次），反之一个方案可含多客户，
     * 故按订单维度聚合查询，返回按方案分组的分摊明细——调用方据此展示「这单运费怎么分来的」，
     * 比例可复算（{@code shareRatio × totalFreight}）。无分摊记录时返回空列表（不报错）。</p>
     *
     * @param orderId 订单ID（oms_order.id）
     */
    List<WorkLoadPlanFreight> listByOrder(Long orderId);
}
