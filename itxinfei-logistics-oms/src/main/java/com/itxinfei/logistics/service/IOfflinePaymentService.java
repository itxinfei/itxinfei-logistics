package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.OfflinePaymentRecord;

import java.math.BigDecimal;

/**
 * 对公转账到账登记与结算单核销服务（C18-POD-09，《133》AC-3）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
public interface IOfflinePaymentService {

    /** 录款（回单号同租户幂等；规则走 sys_config 可配） */
    OfflinePaymentRecord submit(String receiptNo, String payerName, BigDecimal amount,
                                Long settlementOrderId, Long operatorId, String remark);

    /** 分页查询 */
    Page<OfflinePaymentRecord> page(Integer page, Integer pageSize, Integer status,
                                    Long settlementOrderId, String keyword);

    /** 待核销记录关联/变更结算单 */
    OfflinePaymentRecord bindSettlement(Long id, Long settlementOrderId, Long operatorId);

    /** 核销：PENDING → CONFIRMED，同事务累加结算单已结算金额（幂等） */
    int confirm(Long id, Long operatorId, String remark);

    /** 标记争议：PENDING → DISPUTED，不计入核销金额，原因必填 */
    int dispute(Long id, Long operatorId, String remark);
}
