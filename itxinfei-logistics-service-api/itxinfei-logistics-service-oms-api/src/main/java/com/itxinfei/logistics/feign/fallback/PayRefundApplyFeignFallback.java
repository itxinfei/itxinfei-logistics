package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayRefundApplyFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 退款申请两级审批登记态 Feign 熔断降级（PAY-03，《137》）。
 */
@Slf4j
@Component
public class PayRefundApplyFeignFallback implements PayRefundApplyFeign {

    private static final String UNavailable = "退款申请服务不可用";

    @Override
    public Result page(Integer page, Integer pageSize, String status, String orderId,
                       String keyword, String beginTime, String endTime) {
        log.warn("远程调用 itxinfei-logistics-oms 退款申请分页失败");
        return Result.error(500, UNavailable);
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 退款申请详情失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result submit(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 发起退款申请失败");
        return Result.error(500, UNavailable);
    }

    @Override
    public Result firstReview(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 退款初审失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result finalReview(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 退款终审失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result cancel(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 退款作废失败: id={}", id);
        return Result.error(500, UNavailable);
    }

    @Override
    public Result recordOffline(Long id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 线下退款登记失败: id={}", id);
        return Result.error(500, UNavailable);
    }
}
