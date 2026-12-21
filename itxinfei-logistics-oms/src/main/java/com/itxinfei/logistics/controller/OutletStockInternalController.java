package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IOutletStockOutboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网点库存待发箱内部端点（K1，《107》§SPEC-3.3，供 XXL-Job 触发）。
 *
 * <p>为什么由 dispatch 的执行器来调：xxl-job 执行器按服务注册，新增 oms 执行器要在控制台另建组并配 token/端口；
 * 与 {@code /claim/internal/escalate} 同一取舍，复用既有的 xinfei-dispatch 执行器，少一处运维配置。</p>
 *
 * <p>路径 {@code /outlet-stock/internal/**} 不经网关暴露。</p>
 */
@Slf4j
@RestController
@RequestMapping("/outlet-stock/internal")
@RequiredArgsConstructor
@Tag(name = "网点库存补偿（内部）")
public class OutletStockInternalController {

    private final IOutletStockOutboxService outletStockOutboxService;

    /**
     * 投递一次到期未发送的库存变更事件。
     *
     * <p>单条失败不阻断整批；重试超限的事件置「发送失败」并在日志中 error 留痕。</p>
     */
    @Operation(summary = "投递到期的网点库存变更事件")
    @PostMapping("/retry")
    public Result retry() {
        return Result.ok().put("data", outletStockOutboxService.retryPending());
    }
}
