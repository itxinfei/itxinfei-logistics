package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.RoutePlanDetailDTO;
import com.itxinfei.logistics.DTO.RoutePlanGenerateDTO;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.service.IRoutePlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 人工排线 / 波次（FEAT-006）
 *
 * <p>调度把同区域多单排成一条线路并定执行顺序（seq），一张排线即一波。
 * 管理端经 web-manager 聚合层 {@code DispatchOpsFeign} 转发到本控制器。</p>
 */
@Slf4j
@RestController
@RequestMapping("/routePlan")
@Tag(name = "人工排线/波次")
@RequiredArgsConstructor
public class RoutePlanController {

    private final IRoutePlanService routePlanService;

    @Operation(summary = "生成排线（按 时效→大件→订单id 排序，回填预计里程）")
    @PostMapping("/generate")
    public Result generate(@RequestBody RoutePlanGenerateDTO dto) {
        RoutePlanDetailDTO detail = routePlanService.generate(dto);
        return Result.ok().put("data", detail);
    }

    @Operation(summary = "排线分页")
    @GetMapping("/page")
    public Result page(@RequestParam(name = "page", defaultValue = "1") Integer page,
                       @RequestParam(name = "pageSize", defaultValue = "10") Integer pageSize,
                       @RequestParam(name = "status", required = false) Integer status,
                       @RequestParam(name = "lineId", required = false) Long lineId) {
        Page<RoutePlanEntity> result = routePlanService.page(
                new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)),
                status, lineId);
        return Result.ok().put("data", result);
    }

    @Operation(summary = "排线详情（含按 seq 升序的执行顺序）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        return Result.ok().put("data", routePlanService.detail(id));
    }

    @Operation(summary = "取消排线（仅草稿态；已指派走整批撤回）")
    @PutMapping("/{id}/cancel")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        routePlanService.cancel(id, StringUtils.hasText(reason) ? reason.trim() : "调度取消排线");
        return Result.ok();
    }

    @Operation(summary = "回填整批指派结果（管理端配载确认成功后回调）")
    @PutMapping("/{id}/assign-status")
    public Result assignStatus(@PathVariable("id") Long id,
                               @RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "缺少指派结果");
        }
        Long workPlanId = longValue(body.get("workPlanId"));
        Long workTaskId = longValue(body.get("workTaskId"));
        Long truckId = longValue(body.get("truckId"));
        routePlanService.markAssigned(id, workPlanId, workTaskId, truckId);
        return Result.ok();
    }

    @Operation(summary = "整批撤回（排线侧状态回退为草稿并清空指派产出）")
    @PutMapping("/{id}/withdraw")
    public Result withdraw(@PathVariable("id") Long id,
                           @RequestParam(value = "reason", required = false) String reason) {
        routePlanService.markWithdrawn(id, reason);
        return Result.ok();
    }

    /** Feign 反序列化后数值可能是 Integer/Long，统一转 Long；空白非法返回 null */
    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
