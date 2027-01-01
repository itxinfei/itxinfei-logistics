package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.DriverKpiMonth;
import com.itxinfei.logistics.service.IDriverKpiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 司机月度绩效（《79》卡 F ① / PER-01）内部端点。
 *
 * <p>网关不对外开放 /work；管理端经 web-manager {@code /api/manager/kpi/driver/*} 访问，
 * 权限校验在 web-manager 侧（kpi:driver:page / kpi:driver:rebuild）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Slf4j
@RestController
@RequestMapping("work/driver-kpi")
@Tag(name = "司机月度绩效")
public class DriverKpiController {

    @Autowired
    private IDriverKpiService driverKpiService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        if (StringUtils.isBlank(userId)) {
            return null;
        }
        try {
            return Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            // 身份值非法时只丢审计字段，不阻断归集
            return null;
        }
    }

    @Operation(summary = "按月重算司机绩效（覆盖式，可重跑）")
    @PostMapping("/rebuild")
    public Result rebuild(@RequestParam(value = "month", required = false) String month) {
        try {
            return Result.ok(driverKpiService.rebuild(month, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[司机绩效] 归集失败: month={}", month, e);
            return Result.error(500, "归集失败，请稍后重试");
        }
    }

    @Operation(summary = "司机绩效列表（读快照）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "month", required = false) String month,
                       @RequestParam(value = "driverId", required = false) Long driverId) {
        IPage<DriverKpiMonth> result = driverKpiService.page(page, pageSize, month, driverId);
        return Result.ok()
                .put("data", result.getRecords())
                .put("counts", result.getTotal())
                .put("page", result.getCurrent())
                .put("pagesize", result.getSize())
                .put("pages", result.getPages())
                .put("summary", driverKpiService.summary(month));
    }

    @Operation(summary = "按任务批量取计划/实际到达（承运商绩效取数用）")
    @GetMapping("/task-timeliness")
    public Result taskTimeliness(@RequestParam(value = "taskIds", required = false) List<Long> taskIds) {
        List<Map<String, Object>> rows = driverKpiService.taskTimeliness(taskIds);
        return Result.ok()
                .put("data", rows)
                .put("counts", rows.size());
    }
}
