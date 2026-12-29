package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.service.ISubsidySettlementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 补贴月结内部接口 —— 111（《111》§SPEC-3.3，管理端前缀 /api/manager/settlement/subsidy）。
 *
 * <p>数据/服务层，网关无 /api/work 路由；对外由 web-manager 聚合暴露。
 * 月结计算允许系统态调用（{@code subsidySettlementJob} 经 Feign 触发），操作人可空；
 * 分页/详情/审核为运营操作，准入由 BFF 权限码把守。</p>
 */
@RestController
@RequestMapping("settlement/subsidy")
@RequiredArgsConstructor
@Tag(name = "补贴结算")
public class SubsidySettlementController {

    private final ISubsidySettlementService subsidySettlementService;

    /** RequestContext.userId(String) → Long；系统任务/缺失时为 null */
    private Long operatorId() {
        try {
            String userId = RequestContext.getUserId();
            return userId == null || userId.isBlank() ? null : Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Operation(summary = "月结计算/重算（month 缺省=上一自然月）")
    @PostMapping("/calculate")
    public Result calculate(@RequestParam(value = "month", required = false) String month) {
        try {
            Map<String, Object> summary = subsidySettlementService.calculate(month, operatorId());
            return Result.ok().put("data", summary);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "结算单分页")
    @PostMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "settleNo", required = false) String settleNo,
                       @RequestParam(value = "orgId", required = false) Long orgId,
                       @RequestParam(value = "ruleId", required = false) Long ruleId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "statMonth", required = false) String statMonth) {
        Page<SubsidySettlement> p = subsidySettlementService.page(page, pageSize, settleNo,
                orgId, ruleId, status, statMonth);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "结算单详情（头+派件明细+规则名）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        try {
            Map<String, Object> vo = subsidySettlementService.detail(id);
            return Result.ok().put("data", vo);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "审核（0→1）")
    @PostMapping("/{id}/approve")
    public Result approve(@PathVariable("id") Long id,
                         @RequestParam(value = "auditRemark", required = false) String auditRemark) {
        boolean ok = subsidySettlementService.approve(id, auditRemark, operatorId());
        return ok ? Result.ok() : Result.error(400, "结算单状态已变化，请刷新后重试");
    }
}
