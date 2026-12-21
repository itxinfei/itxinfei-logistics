package com.itxinfei.logistics.auth.controller.internal;

import com.itxinfei.logistics.auth.service.OutletService;
import com.itxinfei.logistics.common.utils.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网点内部端点（K1，《107》§SPEC-3.3）。
 *
 * <p>安全口径与其他 {@code /internal/**} 一致：不注册到网关、仅内网 Feign 可达，因此不依赖登录态。
 * 调用方是 itxinfei-logistics-oms 的库存待发箱补偿任务，事件ID 由 OMS 生成并作为幂等键传入。</p>
 *
 * <p>返回值统一 {@link Result}，供 Feign 直接反序列化。</p>
 */
@RestController
@RequestMapping("/internal/outlet")
@RequiredArgsConstructor
public class InternalOutletController {

    private final OutletService outletService;

    /**
     * 增减网点当前库存（幂等：同一 eventId 只生效一次）。
     *
     * @param eventId 事件ID（OMS 待发箱唯一键）
     * @param orgId   网点ID（sys_org.id）
     * @param delta   变化量：入库 +1 / 取件核销 -1 / 退回 -1
     * @return data=true 本次实际生效；false 幂等命中
     */
    @PostMapping("/stock")
    public Result changeStock(@RequestParam("eventId") String eventId,
                              @RequestParam("orgId") Long orgId,
                              @RequestParam("delta") Integer delta) {
        return Result.ok().put("data", outletService.changeStock(eventId, orgId, delta));
    }
}
