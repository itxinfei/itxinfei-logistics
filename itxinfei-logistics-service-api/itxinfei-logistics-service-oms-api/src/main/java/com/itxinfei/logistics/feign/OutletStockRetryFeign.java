package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OutletStockRetryFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 网点库存待发箱重投内部 Feign（K1，《107》§SPEC-3.3）。
 *
 * <p>触发方：itxinfei-logistics-dispatch 的 XXL-Job 处理器 {@code outletStockOutboxRetryTask}
 * （执行器 appname=xinfei-dispatch，不新增 oms 执行器）。真正的投递在 itxinfei-logistics-oms。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = OutletStockRetryFeignFallback.class,
        path = "/outlet-stock/internal")
public interface OutletStockRetryFeign {

    /**
     * 投递一次到期未发送的库存变更事件。
     *
     * @return data 为统计：sent / failed / scanned
     */
    @PostMapping("/retry")
    Result retry();
}
