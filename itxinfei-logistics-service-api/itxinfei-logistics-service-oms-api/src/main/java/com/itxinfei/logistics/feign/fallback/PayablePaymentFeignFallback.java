package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayablePaymentFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 应付付款单 Feign 熔断降级（FEAT-015）
 *
 * <p>付款涉及资金动作，降级一律拒绝而不是静默成功：宁可让财务重试，也不能出现
 * 「界面显示已支付、实际没登记」的账面错位。</p>
 */
@Slf4j
@Component
public class PayablePaymentFeignFallback implements PayablePaymentFeign {

    @Override
    public Result apply(Long billId) {
        log.warn("[付款单降级] oms 不可用，apply(billId={})", billId);
        return Result.error("服务降级，付款申请失败");
    }

    @Override
    public Result approve(Long id) {
        log.warn("[付款单降级] oms 不可用，approve(id={})", id);
        return Result.error("服务降级，付款批准失败");
    }

    @Override
    public Result pay(Long id, String payVoucher) {
        log.warn("[付款单降级] oms 不可用，pay(id={}, payVoucher={})", id, payVoucher);
        return Result.error("服务降级，线下打款登记失败（请稍后重试，勿重复打款）");
    }

    @Override
    public Result cancel(Long id) {
        log.warn("[付款单降级] oms 不可用，cancel(id={})", id);
        return Result.error("服务降级，付款单作废失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String paymentNo, Long carrierId,
                       Long billId, Integer status) {
        log.warn("[付款单降级] oms 不可用，page(page={}, pageSize={}, paymentNo={}, carrierId={}, billId={}, status={})",
                page, pageSize, paymentNo, carrierId, billId, status);
        return Result.error("服务降级，付款单列表获取失败");
    }
}
