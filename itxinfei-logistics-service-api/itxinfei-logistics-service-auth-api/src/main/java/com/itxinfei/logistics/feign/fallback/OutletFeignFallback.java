package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 网点库存变更 Feign 熔断降级。
 *
 * <p>库存变更走「OMS 待发箱 + Job 补偿」：这里降级返回失败，让待发箱保持待发送并按退避重试，
 * 绝不伪装成功——否则订单已推进而库存永久少一次变更，且无人知晓。</p>
 */
@Slf4j
@Component
public class OutletFeignFallback implements OutletFeign {

    @Override
    public Result changeStock(String eventId, Long orgId, Integer delta) {
        log.error("远程调用 itxinfei-logistics-auth 失败: internal/outlet/stock——事件 {} 未投递，待发箱将重试", eventId);
        return Result.error("服务降级，库存变更未投递");
    }
}
