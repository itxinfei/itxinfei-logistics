package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.PayReconcileBatch;
import com.itxinfei.logistics.entity.PayReconcileDetail;

import java.util.Map;

/**
 * 渠道对账文件导入与差异比对服务（PAY-04，《138》）。
 *
 * <p>只做「文件导入 + 逐笔匹配 + 差异留痕 + 人工确认核对」的登记态，
 * 不产生任何资金动作；差异处置复用已有线下/对公核销入口（POD-09）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface IPayReconcileService {

    /**
     * 导入渠道账单流水并按「渠道交易号 → 我方支付单号」两级匹配
     *
     * @param body       入参：rows（必填）、reconcileDate、channel、fileName
     * @param operatorId 操作人（解密后 userId，可空）
     * @return 导入结果摘要（batchId/batchNo/总数/匹配数/差异数/坏行明细）
     */
    Map<String, Object> importRows(Map<String, Object> body, Long operatorId);

    /**
     * 对账批次分页
     */
    Page<PayReconcileBatch> page(Integer page, Integer pageSize, String channel, Integer status,
                                 String beginDate, String endDate, String keyword);

    /**
     * 批次详情
     */
    PayReconcileBatch detail(Long id);

    /**
     * 批次明细分页（可按匹配结果过滤）
     */
    Page<PayReconcileDetail> detailPage(Long batchId, Integer page, Integer pageSize,
                                        Integer matchStatus, String keyword);

    /**
     * 确认核对（待核对 → 已核对，CAS）
     */
    PayReconcileBatch confirm(Long id, String remark, Long operatorId);
}
