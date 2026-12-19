package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.CustomerCreditLimit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 客户授信额度 Mapper。
 *
 * <p>「已用额度」实时汇总应收账单：status ∈ {0 待确认, 1 已确认, 4 争议中}（未核销、未作废即占用），
 * 已核销(2)/已作废(3)不计。租户条件由 oms 租户拦截器自动追加。</p>
 */
@Mapper
public interface CustomerCreditLimitMapper extends BaseMapper<CustomerCreditLimit> {

    /**
     * 单客户已用额度（未核销、未作废的应收账单金额合计）。
     */
    @Select("SELECT COALESCE(SUM(total_amount), 0) FROM oms_freight_bill "
            + "WHERE customer_id = #{clientId} AND status IN (0, 1, 4) AND deleted = 0")
    BigDecimal sumUsedAmount(@Param("clientId") String clientId);

    /**
     * 批量客户已用额度，返回 [{clientId, usedAmount}, ...]（只含有账单的客户）。
     */
    @Select("<script>"
            + "SELECT customer_id AS clientId, SUM(total_amount) AS usedAmount "
            + "FROM oms_freight_bill "
            + "WHERE status IN (0, 1, 4) AND deleted = 0 AND customer_id IN "
            + "<foreach collection='clientIds' item='cid' open='(' separator=',' close=')'>#{cid}</foreach> "
            + "GROUP BY customer_id"
            + "</script>")
    List<Map<String, Object>> sumUsedGroupByClients(@Param("clientIds") Collection<String> clientIds);
}
