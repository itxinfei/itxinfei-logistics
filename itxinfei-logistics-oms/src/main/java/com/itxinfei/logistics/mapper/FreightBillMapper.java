package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.FreightBill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 客户运费账单 Mapper（P0-6b 应收对账闭环）
 */
@Mapper
public interface FreightBillMapper extends BaseMapper<FreightBill> {

    /**
     * 账龄聚合（RPT-04）：按客户分组一次算出应收/已核销/未核销与四档账龄桶，替代全量 load 内存聚合。
     * 租户条件由租户拦截器自动追加；口径与 FreightBillServiceImpl.receivableAging 一致。
     */
    @Select("SELECT customer_id AS customerId, COUNT(*) AS billCount, "
            + "SUM(total_amount) AS receivable, "
            + "SUM(CASE WHEN status = 2 THEN total_amount ELSE 0 END) AS settled, "
            + "SUM(CASE WHEN status IS NULL OR status <> 2 THEN total_amount ELSE 0 END) AS outstanding, "
            + "SUM(CASE WHEN (status IS NULL OR status <> 2) AND DATEDIFF(#{base}, period_end) <= 30 THEN total_amount ELSE 0 END) AS bucket0To30, "
            + "SUM(CASE WHEN (status IS NULL OR status <> 2) AND DATEDIFF(#{base}, period_end) BETWEEN 31 AND 60 THEN total_amount ELSE 0 END) AS bucket31To60, "
            + "SUM(CASE WHEN (status IS NULL OR status <> 2) AND DATEDIFF(#{base}, period_end) BETWEEN 61 AND 90 THEN total_amount ELSE 0 END) AS bucket61To90, "
            + "SUM(CASE WHEN (status IS NULL OR status <> 2) AND DATEDIFF(#{base}, period_end) > 90 THEN total_amount ELSE 0 END) AS bucketOver90 "
            + "FROM oms_freight_bill "
            + "WHERE deleted = 0 AND status <> 3 AND period_end IS NOT NULL AND period_end <= #{base} "
            + "GROUP BY customer_id")
    List<Map<String, Object>> selectAgingAggregate(@Param("base") LocalDate base);

    /**
     * 坏账风险金额合计（RPT-05 用）：未核销、未作废账单总额，SQL 侧聚合。
     */
    @Select("SELECT COALESCE(SUM(total_amount), 0) FROM oms_freight_bill "
            + "WHERE deleted = 0 AND status <> 3 AND period_end IS NOT NULL AND period_end <= #{base}")
    BigDecimal sumReceivable(@Param("base") LocalDate base);

    /**
     * 坏账风险明细（RPT-05）：账龄超过 90 天仍未核销的账单，行数有界（仅高风险单），替代全量 load 后内存过滤。
     */
    @Select("SELECT id, bill_no, customer_id, period_start, period_end, status, total_amount "
            + "FROM oms_freight_bill "
            + "WHERE deleted = 0 AND (status IS NULL OR (status <> 3 AND status <> 2)) AND period_end IS NOT NULL "
            + "AND DATEDIFF(#{base}, period_end) > 90 ORDER BY period_end")
    List<FreightBill> selectBadDebtRiskBills(@Param("base") LocalDate base);
}
