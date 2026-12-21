package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletStockRetryFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 网点库存重投 Feign 熔断降级。
 *
 * <p>后台任务触发：降级返回失败，让 XXL 任务记「执行失败」并在控制台报警；
 * 待发箱数据仍在 oms，下一轮调度会继续投递，不会丢事件。</p>
 */
@Slf4j
@Component
public class OutletStockRetryFeignFallback implements OutletStockRetryFeign {

    @Override
    public Result retry() {
        log.error("远程调用 itxinfei-logistics-oms 失败: outlet-stock/internal/retry——本轮库存补偿未执行");
        return Result.error("服务降级，库存补偿未执行");
    }
}
