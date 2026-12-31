package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OutletFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 网点库存变更内部 Feign（K1，《107》§SPEC-3.3）。
 *
 * <p>调用方：itxinfei-logistics-oms 的库存待发箱补偿任务（也可由其他服务在事务提交后调用）。
 * 目标端点是 auth 的 {@code /internal/outlet/stock}，属内网端点，不经网关暴露。</p>
 *
 * <p>幂等：{@code eventId} 是 OMS 待发箱的唯一事件键，auth 侧按它去重，
 * 因此 Job 重复投递同一条事件不会重复增减库存。</p>
 *
 * <p>同一 FeignClient 还承载 {@link #summary()}（聚合层取三级汇总）与
 * {@link #alertPush()}（爆仓预警任务触发），均为 auth 内网端点。</p>
 */
@FeignClient(value = "itxinfei-logistics-auth", fallback = OutletFeignFallback.class,
        path = "/internal/outlet")
public interface OutletFeign {

    /**
     * 增减某网点的当前库存。
     *
     * @param eventId 事件ID（幂等键，重投不变）
     * @param orgId   网点ID（sys_org.id）
     * @param delta   变化量：入库 +1 / 取件核销 -1 / 异常件退回 +1
     * @return data=true 表示本次实际生效；false 表示幂等命中（该 eventId 已处理过）
     */
    @PostMapping("/stock")
    Result changeStock(@RequestParam("eventId") String eventId,
                       @RequestParam("orgId") Long orgId,
                       @RequestParam("delta") Integer delta);

    /**
     * 批量增减网点当前库存（《110》§3.2 库存同步批量化，2026-12-31）。
     *
     * <p>为什么要批量：补偿任务原来逐条 Feign，50 条一批就是 50 次 HTTP 往返 + 50 次单行 UPDATE，
     * 吞吐被卡在「批次上限 × 调度频率」，与 §3.1 的 1000 次/秒相差 2~3 个数量级。
     * 本接口一次收整批，auth 侧按 orgId 聚合 delta 后「每个网点只更新一次」。</p>
     *
     * <p>语义与单条接口一致：{@code eventId} 幂等、{@code GREATEST} 兜底不为负；
     * 单条接口保留，便于灰度与回滚。</p>
     *
     * @param items 事件条目（单批上限 500，由 auth 侧校验）
     * @return data={applied,duplicated,invalid,missing,orgs}
     */
    @PostMapping("/stock/batch")
    Result changeStockBatch(@RequestBody List<OutletStockChangeItemDTO> items);

    /**
     * 三级网点库存汇总树（大屏用，《107》§SPEC-4.1）。
     *
     * @return data=List&lt;OutletSummaryVO&gt;（按 parent_id 组树）
     */
    @GetMapping("/summary")
    Result summary();

    /**
     * 扫一轮爆仓预警并推送（定时任务触发）。
     *
     * @return data={scanned,pushed,duplicated,tenants}
     */
    @PostMapping("/alert-push")
    Result alertPush();
}
