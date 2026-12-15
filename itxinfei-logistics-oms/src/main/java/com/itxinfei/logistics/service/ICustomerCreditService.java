package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CustomerCredit;

import java.time.LocalDate;
import java.util.Map;

/**
 * 客户价值快照服务（《79》卡 E ⑤ RPT-07）。
 *
 * <p>分层规则：金额与等级在归集时一次算好落库，页面只读快照——不在每次查询时重算，
 * 否则同一客户在不同时间点看到的等级会漂移，业务方无法用它对账。</p>
 */
public interface ICustomerCreditService extends IService<CustomerCredit> {

    /**
     * 按区间重新归集客户价值快照（覆盖式：已存在的客户更新、新客户插入）。
     *
     * @param startDate 统计区间起（含），可空（空则不设下界）
     * @param endDate   统计区间止（含），可空（空则取今天）
     * @param operatorId 操作人
     * @return { clientCount, startDate, endDate, levels:[{level,threshold,clientCount,totalAmount}] }
     */
    Map<String, Object> rebuild(LocalDate startDate, LocalDate endDate, Long operatorId);

    /**
     * 客户价值分页（按金额倒序）。
     *
     * @param page     页码
     * @param pageSize 页大小
     * @param level    客户等级（1~5），可空
     */
    IPage<CustomerCredit> page(Integer page, Integer pageSize, Integer level);

    /**
     * 单客户按月趋势（最近 N 个月，按结算单账期 period_start 归月）。
     *
     * @param clientId 客户id
     * @param months   回看月数（默认 6，上限 24）
     * @return { clientId, points:[{month, amount, orderCount}], months }
     */
    Map<String, Object> trend(String clientId, Integer months);

    /**
     * 等级阈值数组（外部化配置 report.customer-credit.thresholds 解析结果）。
     */
    java.math.BigDecimal[] thresholds();
}
