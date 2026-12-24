package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.SettlementRetryFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 签收结算待发箱补偿内部 Feign（B-1，2026-12-24）。
 *
 * <p>触发方：itxinfei-logistics-dispatch 的 XXL-Job 处理器 {@code settlementOutboxRetryTask}
 * （执行器 appname=xinfei-dispatch，不新增 oms 执行器）。真正的扫描与重试在 itxinfei-logistics-oms。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = SettlementRetryFeignFallback.class,
        path = "/settlement/internal")
public interface SettlementRetryFeign {

    /**
     * 投递一次到期未成功的结算补偿事件。
     *
     * @return data 为统计：sent / failed / scanned
     */
    @PostMapping("/retry")
    Result retry();
}
