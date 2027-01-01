package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.CostShareConfig;
import com.itxinfei.logistics.entity.WorkCostAllocation;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * C26 精细分摊引擎（《96》§SPEC-4）：按趟把 work_task_cost 合计分摊到订单并持久化。
 *
 * <p>纯后端能力，不触发资金结算、不写 oms_settlement_order；admin UI 后置。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
public interface ICostAllocationService {

    /**
     * 按趟重算分摊：解析趟内订单→取成本合计→选策略/权重→尾差分配→软删旧批次并写新批次（幂等覆盖）。
     *
     * @param taskId           趟次ID（work_task_transport.id）
     * @param strategyOverride 显式策略，可空（空＝读配置，再缺省 EQUAL）
     * @param operatorId       操作人（可空）
     * @return 结果视图（策略、降级、批次、合计、明细）
     */
    Map<String, Object> allocateTask(Long taskId, String strategyOverride, Long operatorId);

    /** 查询某趟当前有效分摊明细（deleted=0）。 */
    List<WorkCostAllocation> listByTask(Long taskId);

    /** 查询某订单跨趟有效分摊明细。 */
    List<WorkCostAllocation> listByOrder(Long orderId);

    /** 查询配置：taskId 非空时返回该趟配置 + 租户默认头；为空时返回全部有效配置。 */
    List<CostShareConfig> listConfigs(Long taskId);

    /**
     * 保存某趟（或全局默认）配置：事务内软删旧配置后重插策略头与 RATIO 明细。
     *
     * @param taskId      趟次ID；空＝租户默认策略头（RATIO 明细不允许挂全局）
     * @param strategy    EQUAL/RATIO/MILEAGE/DURATION/WEIGHT/VOLUME
     * @param orderRatios RATIO 时 orderId→比例；其余策略可空
     * @param remark      备注
     * @param operatorId  操作人
     * @return 保存后的有效配置列表
     */
    List<CostShareConfig> saveConfig(Long taskId, String strategy, Map<Long, BigDecimal> orderRatios,
                                     String remark, Long operatorId);
}
