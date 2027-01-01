package com.itxinfei.logistics.controller.carrier;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.carrier.CarrierKpiDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.carrier.CarrierKpiMonth;
import com.itxinfei.logistics.service.carrier.ICarrierKpiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 承运商月度绩效快照（《79》卡 F ②）—— base 域存取端点。
 *
 * <p>计算在 web-manager（跨 work/oms/base 三方取数），本控制器只做两件事：
 * 接收整批统计结果落库（{@code POST /batch}）、分页读（{@code GET /page}）。
 * 页面经 web-manager {@code /api/manager/kpi/carrier/*} 访问，权限也在那边校验。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Slf4j
@RestController
@RequestMapping("base/carrier-kpi")
@Tag(name = "承运商月度绩效")
public class CarrierKpiController {

    @Autowired
    private ICarrierKpiService carrierKpiService;

    @Operation(summary = "整批写入承运商绩效（覆盖式，幂等）")
    @PostMapping("/batch")
    public Result batch(@RequestBody List<CarrierKpiDto> rows,
                        @RequestParam(value = "operatorId", required = false) String operatorId) {
        try {
            // 外部串转 Long 统一走 IdUtils（口径唯一），不再裸 valueOf（R-base-002）
            Long operator = com.itxinfei.logistics.common.utils.IdUtils.parseOrNull(operatorId);
            int saved = carrierKpiService.batchSave(rows, operator);
            return Result.ok().put("saved", saved);
        } catch (NumberFormatException e) {
            return Result.error(400, "操作人格式不正确");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[承运商绩效] 批量写入失败: 行数={}", rows == null ? 0 : rows.size(), e);
            return Result.error(500, "写入失败，请稍后重试");
        }
    }

    @Operation(summary = "承运商绩效列表（读快照）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "month", required = false) String month,
                       @RequestParam(value = "carrierId", required = false) Long carrierId) {
        IPage<CarrierKpiMonth> result = carrierKpiService.page(page, pageSize, month, carrierId);
        return Result.ok()
                .put("data", result.getRecords())
                .put("counts", result.getTotal())
                .put("page", result.getCurrent())
                .put("pagesize", result.getSize())
                .put("pages", result.getPages())
                .put("summary", carrierKpiService.summary(month));
    }
}
