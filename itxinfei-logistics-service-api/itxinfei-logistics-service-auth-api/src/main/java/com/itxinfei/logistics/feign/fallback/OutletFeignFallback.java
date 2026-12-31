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

    /**
     * 批量变更降级：返回失败而非「全部成功」，让待发箱整批按退避重试（auth 侧 eventId 幂等兜重复）。
     */
    @Override
    public Result changeStockBatch(java.util.List<com.itxinfei.logistics.DTO.OutletStockChangeItemDTO> items) {
        log.error("远程调用 itxinfei-logistics-auth 失败: internal/outlet/stock/batch——{} 条库存事件未投递，待发箱将重试",
                items == null ? 0 : items.size());
        return Result.error("服务降级，库存批次未投递");
    }

    /**
     * 汇总查询降级：返回失败而非空树——空树会被大屏当成"真的没有网点"，故障被静默。
     */
    @Override
    public Result summary() {
        log.error("远程调用 itxinfei-logistics-auth 失败: internal/outlet/summary——汇总不可用");
        return Result.error("服务降级，网点汇总暂不可用");
    }

    /**
     * 预警推送降级：返回失败，让任务 handleFail 在控制台红色告警（本轮没人收到预警必须可见）。
     */
    @Override
    public Result alertPush() {
        log.error("远程调用 itxinfei-logistics-auth 失败: internal/outlet/alert-push——本轮爆仓预警未执行");
        return Result.error("服务降级，爆仓预警未执行");
    }
}
