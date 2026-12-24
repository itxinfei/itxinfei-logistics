package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 签收结算待发箱内部端点（B-1，2026-12-24，供 XXL-Job 触发）。
 *
 * <p>为什么由 dispatch 的执行器来调：xxl-job 执行器按服务注册，新增 oms 执行器要在控制台另建组并配 token/端口；
 * 与 {@code /outlet-stock/internal/retry} 同一取舍，复用既有的 xinfei-dispatch 执行器，少一处运维配置。</p>
 *
 * <p>路径 {@code /settlement/internal/**} 不经网关暴露。</p>
 */
@Slf4j
@RestController
@RequestMapping("/settlement/internal")
@RequiredArgsConstructor
@Tag(name = "结算补偿（内部）")
public class SettlementInternalController {

    private final ISettlementOutboxService settlementOutboxService;

    /**
     * 投递一次到期未成功的结算补偿。
     *
     * <p>单条失败不阻断整批；重试超限的置「发送失败」并在日志中 error 留痕。</p>
     */
    @Operation(summary = "投递到期的结算补偿事件")
    @PostMapping("/retry")
    public Result retry() {
        return Result.ok().put("data", settlementOutboxService.retryPending());
    }
}
