package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SettlementRetryFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 结算补偿 Feign 熔断降级。
 *
 * <p>后台任务触发：降级返回失败，让 XXL 任务记「执行失败」并在控制台报警；
 * 待发箱数据仍在 oms，下一轮调度会继续投递，不会丢事件。</p>
 */
@Slf4j
@Component
public class SettlementRetryFeignFallback implements SettlementRetryFeign {

    @Override
    public Result retry() {
        log.error("远程调用 itxinfei-logistics-oms 失败: settlement/internal/retry——本轮结算补偿未执行");
        return Result.error("服务降级，结算补偿未执行");
    }

    @Override
    public Result settleRetry(String orderId, String transportOrderId) {
        log.error("远程调用 itxinfei-logistics-oms 失败: settlement/internal/settle——订单[{}]结算重跑未执行", orderId);
        return Result.error("服务降级，结算重跑未执行");
    }
}
