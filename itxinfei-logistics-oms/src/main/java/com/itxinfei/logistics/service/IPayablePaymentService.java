package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.PayablePayment;

/**
 * 应付付款单服务（FEAT-015）
 *
 * <p>流程：申请（0待审批）→ 批准（1已批准）→ 线下打款登记（2已支付）。
 * <b>D-27 红线：不接支付通道</b>，「已支付」只是财务在线下完成对公转账后的登记留痕。</p>
 */
public interface IPayablePaymentService extends IService<PayablePayment> {

    /**
     * 申请付款（幂等：同一张对账单存在未作废付款单时直接返回既有单）。
     *
     * @throws IllegalArgumentException 对账单不存在或未确认
     */
    PayablePayment apply(Long billId, Long operatorId);

    /** 批准付款（0→1） */
    boolean approve(Long id, Long operatorId);

    /**
     * 线下打款登记（1→2）：登记回单号与打款时间，同时把对账单置为已付款。
     *
     * @param payVoucher 线下打款凭证号（银行回单号），必填
     * @throws IllegalArgumentException 单据状态非已批准，或未填凭证号
     */
    boolean pay(Long id, String payVoucher, Long operatorId);

    /** 作废付款单（0/1→3）：已支付不可作废 */
    boolean cancel(Long id, Long operatorId);

    /** 分页查询 */
    IPage<PayablePayment> page(Integer page, Integer pageSize, String paymentNo, Long carrierId,
                               Long billId, Integer status);
}
