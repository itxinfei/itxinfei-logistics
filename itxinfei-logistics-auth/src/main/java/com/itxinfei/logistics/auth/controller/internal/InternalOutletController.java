package com.itxinfei.logistics.auth.controller.internal;

import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.auth.service.OutletAlertService;
import com.itxinfei.logistics.auth.service.OutletService;
import com.itxinfei.logistics.common.utils.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 网点内部端点（K1，《107》§SPEC-3.3）。
 *
 * <p>安全口径与其他 {@code /internal/**} 一致：不注册到网关、仅内网 Feign 可达，因此不依赖登录态。
 * 调用方：oms 的库存待发箱补偿任务（事件ID 由 OMS 生成并作为幂等键传入）、
 * aggregation 的网点汇总编排、dispatch 的爆仓预警定时任务。</p>
 *
 * <p>租户口径：summary 经聚合层被管理端调用，租户由网关注入并经 Feign 透传，插件自动隔离；
 * alert-push 由系统态任务触发，无租户上下文，由 {@link OutletAlertService} 自行按租户分组绑定。</p>
 *
 * <p>返回值统一 {@link Result}，供 Feign 直接反序列化。</p>
 */
@RestController
@RequestMapping("/internal/outlet")
@RequiredArgsConstructor
public class InternalOutletController {

    private final OutletService outletService;
    private final OutletAlertService outletAlertService;

    /**
     * 增减网点当前库存（幂等：同一 eventId 只生效一次）。
     *
     * @param eventId 事件ID（OMS 待发箱唯一键）
     * @param orgId   网点ID（sys_org.id）
     * @param delta   变化量：入库 +1 / 取件核销 -1 / 异常件退回 +1
     * @return data=true 本次实际生效；false 幂等命中
     */
    @PostMapping("/stock")
    public Result changeStock(@RequestParam("eventId") String eventId,
                              @RequestParam("orgId") Long orgId,
                              @RequestParam("delta") Integer delta) {
        return Result.ok().put("data", outletService.changeStock(eventId, orgId, delta));
    }

    /**
     * 批量增减网点当前库存（《110》§3.2 库存同步批量化）。
     *
     * <p>一次收整批事件，按 orgId 聚合后每个网点只做一次原子 UPDATE；eventId 幂等语义与单条接口一致。
     * 补偿任务改成调本端点，把「50 条 = 50 次 HTTP + 50 次 UPDATE」压成「1 次 HTTP + 每网点 1 次 UPDATE」。</p>
     *
     * @param items 事件条目（≤ 500 条/批）
     * @return data={applied,duplicated,invalid,missing,orgs}
     */
    @PostMapping("/stock/batch")
    public Result changeStockBatch(@RequestBody List<OutletStockChangeItemDTO> items) {
        return Result.ok().put("data", outletService.changeStockBatch(items));
    }

    /**
     * 三级网点库存汇总树（大屏用，《107》§SPEC-4.1）。
     *
     * @return data=汇总树（按 parent_id 组树，节点取自身登记容量/库存）
     */
    @GetMapping("/summary")
    public Result summary() {
        List<OutletSummaryVO> tree = outletService.summary();
        return Result.ok().put("data", tree);
    }

    /**
     * 扫一轮爆仓预警并推送（《107》§SPEC-4.1，由 dispatch 执行器上的定时任务触发）。
     *
     * @return data={scanned,pushed,duplicated,tenants}
     */
    @PostMapping("/alert-push")
    public Result alertPush() {
        Map<String, Object> stat = outletAlertService.scanAndPush();
        return Result.ok().put("data", stat);
    }
}
