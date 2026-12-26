package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IComplaintService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客服工单 SLA 监控与 KPI 补偿内部端点（C19，《86》§7.3，供 dispatch 的 XXL-Job 触发）。
 *
 * <p>与 {@code /claim/internal/**} 同口径：oms 不单建 xxl-job 执行器，
 * 由已登记的 {@code xinfei-dispatch} 执行器调本端点，不经网关暴露。</p>
 */
@Slf4j
@RestController
@RequestMapping("/complaint/internal")
@Tag(name = "客服工单SLA与KPI补偿（内部）")
public class ComplaintInternalController {

    private final IComplaintService complaintService;

    public ComplaintInternalController(IComplaintService complaintService) {
        this.complaintService = complaintService;
    }

    /** SLA 分级监控：剩余50%升级一级、超时100%升级二级，幂等 */
    @Operation(summary = "SLA 分级监控与升级")
    @PostMapping("/sla-monitor")
    public Result slaMonitor() {
        return Result.ok().put("data", complaintService.runSlaMonitor());
    }

    /** 关闭工单产生的 KPI 本地消息补偿（覆盖式 rebuild） */
    @Operation(summary = "KPI 本地消息补偿")
    @PostMapping("/kpi-outbox/retry")
    public Result retryKpiOutbox() {
        return Result.ok().put("data", complaintService.retryKpiOutbox());
    }
}
