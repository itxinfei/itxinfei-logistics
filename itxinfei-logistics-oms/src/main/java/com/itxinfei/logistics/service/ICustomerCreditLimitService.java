package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.entity.CustomerCreditLimit;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * 客户授信额度服务（C1 支付闸门 / PAY-004、PAY-008）。
 *
 * <p>只管理额度主数据 + 实时汇总已用额度；超额判定由调用方（调度）按
 * 「已用 + 本单金额 &gt; 额度」执行，本服务提供 {@link CustomerCreditLimitSummary#exceeds} 便于统一口径。</p>
 */
public interface ICustomerCreditLimitService {

    /**
     * 单客户额度视图：未配置额度的客户 creditAmount 为 null（视为不限额、不拦）。
     *
     * @param clientId 客户id
     * @return 额度视图；clientId 必填
     */
    CustomerCreditLimitSummary summarize(String clientId);

    /**
     * 批量额度视图，key=clientId，只含入参中出现的客户。
     */
    Map<String, CustomerCreditLimitSummary> summarize(Collection<String> clientIds);

    /** 分页（可按 clientId 精确过滤）。 */
    IPage<CustomerCreditLimit> page(Integer page, Integer pageSize, String clientId);

    /** 按客户查额度配置；未配置返回 null。 */
    CustomerCreditLimit getByClientId(String clientId);

    /** 新增（同一客户重复新增报错）。 */
    boolean save(CustomerCreditLimit limit, Long operatorId);

    /** 修改额度/账期/备注。 */
    boolean update(CustomerCreditLimit limit, Long operatorId);

    /** 冻结/解冻。 */
    boolean changeStatus(Long id, Integer status, Long operatorId);

    /** 删除。 */
    boolean remove(Long id, Long operatorId);

    /**
     * 单客户额度视图：creditAmount 为 null 表示未配置额度。
     */
    record CustomerCreditLimitSummary(String clientId, BigDecimal creditAmount, BigDecimal usedAmount) {

        /** 未配置额度视为不限额，不拦。 */
        public boolean configured() {
            return creditAmount != null;
        }

        /**
         * 加上本单金额后是否超授信。
         *
         * @param amount 本单金额（null 按 0 处理）
         */
        public boolean exceeds(BigDecimal amount) {
            if (!configured()) {
                return false;
            }
            BigDecimal base = usedAmount == null ? BigDecimal.ZERO : usedAmount;
            BigDecimal add = amount == null ? BigDecimal.ZERO : amount;
            return base.add(add).compareTo(creditAmount) > 0;
        }
    }
}
