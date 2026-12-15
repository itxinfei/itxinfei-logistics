package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IClaimOverdueEscalationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 理赔超期扫描内部端点（《79》卡 B ②，供 XXL-Job 触发）
 *
 * <p>为什么放在 oms 侧、由 dispatch 的执行器来调：xxl-job 执行器是按服务注册的，
 * 新增一个 oms 执行器要在 xxl-job-admin 控制台另建执行器组并配 token/端口，
 * 属于运维动作；dispatch 已经是登记在册的执行器（xinfei-dispatch），
 * 让它的 JobHandler 调本端点，能少一处控制台配置，也少一个端口暴露。</p>
 *
 * <p>路径 {@code /claim/internal/**} 不经网关暴露（网关只路由已有前缀），
 * 与 {@code /order/internal/**} 同一口径。</p>
 */
@Slf4j
@RestController
@RequestMapping("/claim/internal")
@Tag(name = "理赔超期扫描（内部）")
public class ClaimEscalationInternalController {

    private final IClaimOverdueEscalationService claimOverdueEscalationService;

    public ClaimEscalationInternalController(IClaimOverdueEscalationService claimOverdueEscalationService) {
        this.claimOverdueEscalationService = claimOverdueEscalationService;
    }

    /**
     * 执行一次超期扫描 + 升级提醒。
     *
     * <p>幂等：同一天重复调用只会新增首轮投递，后续命中站内信幂等键返回 duplicated，
     * 所以 XXL 任务被手动点多次也不会刷屏。</p>
     */
    @Operation(summary = "扫描超期未结理赔并投递升级提醒")
    @PostMapping("/escalate")
    public Result escalate() {
        return Result.ok().put("data", claimOverdueEscalationService.scanAndEscalate());
    }
}
