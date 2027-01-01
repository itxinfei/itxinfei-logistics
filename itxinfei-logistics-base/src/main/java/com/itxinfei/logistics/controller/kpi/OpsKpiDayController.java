package com.itxinfei.logistics.controller.kpi;

import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.kpi.OpsKpiDay;
import com.itxinfei.logistics.service.kpi.IOpsKpiDayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 运营度量日快照端点（批 0 · 0.1 埋点）—— base 域存取。
 *
 * <p>本控制器只做取数与触发聚合，不含权限校验（与 {@code CarrierKpiController} 同口径）：
 * 页面统一经 web-manager 访问，权限码在 BFF 侧挂（0.2 接看板时落 {@code xxx:kpi:view}）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@RestController
@RequestMapping("base/ops-kpi")
@Tag(name = "运营度量基线")
public class OpsKpiDayController {

    private final IOpsKpiDayService opsKpiDayService;

    public OpsKpiDayController(IOpsKpiDayService opsKpiDayService) {
        this.opsKpiDayService = opsKpiDayService;
    }

    @Operation(summary = "手工触发某日聚合（冒烟/补数用，等价于 Job 带参执行）")
    @PostMapping("/aggregate")
    public Result aggregate(@RequestParam(value = "statDate", required = false) String statDate) {
        try {
            String target = (statDate == null || statDate.trim().isEmpty())
                    ? java.time.LocalDate.now().minusDays(1).toString()
                    : statDate.trim();
            java.time.LocalDate.parse(target);
            int rows = opsKpiDayService.aggregate(target);
            return Result.ok().put("statDate", target).put("rows", rows);
        } catch (IllegalArgumentException e) {
            return Result.error(400, "statDate 格式应为 yyyy-MM-dd");
        } catch (Exception e) {
            log.error("[运营度量] 手工聚合失败: statDate={}", statDate, e);
            return Result.error(500, "聚合失败，请稍后重试");
        }
    }

    @Operation(summary = "按条件查日快照")
    @GetMapping("/day")
    public Result day(@RequestParam(value = "tenantId", required = false) String tenantId,
                      @RequestParam(value = "startDate", required = false) String startDate,
                      @RequestParam(value = "endDate", required = false) String endDate,
                      @RequestParam(value = "metricCode", required = false) String metricCode) {
        Long tid = IdUtils.parseOrNull(tenantId);
        // 缺省取最近 30 天，避免无条件全表扫
        String end = (endDate == null || endDate.trim().isEmpty())
                ? java.time.LocalDate.now().toString() : endDate.trim();
        String start = (startDate == null || startDate.trim().isEmpty())
                ? java.time.LocalDate.parse(end).minusDays(29).toString() : startDate.trim();
        List<OpsKpiDay> list = opsKpiDayService.list(tid, start, end, metricCode);
        return Result.ok().put("data", list).put("counts", list.size())
                .put("startDate", start).put("endDate", end);
    }

    @Operation(summary = "月度运营基线报表（月报）")
    @GetMapping("/report")
    public Result report(@RequestParam(value = "tenantId", required = false) String tenantId,
                         @RequestParam(value = "month", required = false) String month) {
        Long tid = IdUtils.parseOrNull(tenantId);
        String target = (month == null || month.trim().isEmpty())
                ? java.time.YearMonth.now().toString() : month.trim();
        if (!target.matches("\\d{4}-\\d{2}")) {
            return Result.error(400, "month 格式应为 yyyy-MM");
        }
        Map<String, Object> report = opsKpiDayService.monthlyReport(tid, target);
        return Result.ok().put("data", report);
    }

    @Operation(summary = "上报客户查单事件（度量埋点，服务间内部调用）")
    @PostMapping("/trace-query")
    public Result traceQuery(@RequestParam("orderId") String orderId,
                             @RequestParam(value = "success", defaultValue = "true") Boolean success,
                             @RequestParam(value = "channel", required = false) String channel,
                             @RequestParam(value = "failReason", required = false) String failReason) {
        try {
            opsKpiDayService.recordTraceQuery(orderId, Boolean.TRUE.equals(success), channel, failReason);
            return Result.ok();
        } catch (Exception e) {
            log.error("[运营度量] 查单事件上报失败: orderId={}", orderId, e);
            return Result.error(500, "事件上报失败");
        }
    }
}
