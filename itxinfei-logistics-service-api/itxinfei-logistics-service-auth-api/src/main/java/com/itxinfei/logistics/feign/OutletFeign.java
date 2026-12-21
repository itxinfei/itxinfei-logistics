package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OutletFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 网点库存变更内部 Feign（K1，《107》§SPEC-3.3）。
 *
 * <p>调用方：itxinfei-logistics-oms 的库存待发箱补偿任务（也可由其他服务在事务提交后调用）。
 * 目标端点是 auth 的 {@code /internal/outlet/stock}，属内网端点，不经网关暴露。</p>
 *
 * <p>幂等：{@code eventId} 是 OMS 待发箱的唯一事件键，auth 侧按它去重，
 * 因此 Job 重复投递同一条事件不会重复增减库存。</p>
 */
@FeignClient(value = "itxinfei-logistics-auth", fallback = OutletFeignFallback.class,
        path = "/internal/outlet")
public interface OutletFeign {

    /**
     * 增减某网点的当前库存。
     *
     * @param eventId 事件ID（幂等键，重投不变）
     * @param orgId   网点ID（sys_org.id）
     * @param delta   变化量：入库 +1 / 取件核销 -1 / 退回 -1
     * @return data=true 表示本次实际生效；false 表示幂等命中（该 eventId 已处理过）
     */
    @PostMapping("/stock")
    Result changeStock(@RequestParam("eventId") String eventId,
                       @RequestParam("orgId") Long orgId,
                       @RequestParam("delta") Integer delta);
}
