package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DispatchOpsFeign;
import com.itxinfei.logistics.service.RoutePlanAssignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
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
 * 管理端人工排线 / 波次（FEAT-006）—— 网关前缀 {@code /api/manager/route-plan}。
 *
 * <p>读接口与生成/取消是 dispatch 的薄转发；整批指派/撤回跨 WORK/OMS/base 三个服务，
 * 由 {@link RoutePlanAssignService} 在本 BFF 内编排（与一键派单同模式）。</p>
 *
 * <p>权限码五枚：{@code dispatch:route:list} 列表/详情、{@code dispatch:route:generate} 生成、
 * {@code dispatch:route:cancel} 取消草稿、{@code dispatch:route:assign} 整批指派、
 * {@code dispatch:route:withdraw} 整批撤回。</p>
 */
@RestController
@RequestMapping("route-plan")
@RequiredArgsConstructor
@Tag(name = "人工排线/波次")
public class RoutePlanController {

    private final DispatchOpsFeign dispatchOpsFeign;
    private final RoutePlanAssignService routePlanAssignService;

    @Operation(summary = "生成排线")
    @PostMapping("/generate")
    @SaCheckPermission("dispatch:route:generate")
    public Result generate(@RequestBody Map<String, Object> body) {
        return dispatchOpsFeign.routePlanGenerate(body);
    }

    @Operation(summary = "排线分页")
    @GetMapping("/page")
    @SaCheckPermission("dispatch:route:list")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "lineId", required = false) Long lineId) {
        return dispatchOpsFeign.routePlanPage(page, pageSize, status, lineId);
    }

    @Operation(summary = "排线详情（按 seq 升序的执行顺序）")
    @GetMapping("/{id}")
    @SaCheckPermission("dispatch:route:list")
    public Result detail(@PathVariable("id") Long id) {
        return dispatchOpsFeign.routePlanDetail(id);
    }

    @Operation(summary = "取消排线（仅草稿态）")
    @PutMapping("/{id}/cancel")
    @SaCheckPermission("dispatch:route:cancel")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        return dispatchOpsFeign.routePlanCancel(id, reason);
    }

    /**
     * 整批指派：把草稿排线的全部明细按 seq 灌进配载确认链路，产出方案/任务并回填排线为已指派。
     *
     * <p>body：{@code {truckId, tripsId?}}；返回裸 Map 由 {@code GlobalResponseAdvice} 包壳。</p>
     */
    @Operation(summary = "整批指派（草稿排线 → 配载确认，产出方案/任务并回填）")
    @PutMapping("/{id}/assign")
    @SaCheckPermission("dispatch:route:assign")
    public Object assign(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        if (body == null || body.get("truckId") == null
                || StringUtils.isBlank(String.valueOf(body.get("truckId")))) {
            return Result.error(400, "请选择承运车辆");
        }
        Object tripsId = body.get("tripsId");
        return routePlanAssignService.assign(id,
                String.valueOf(body.get("truckId")).trim(),
                tripsId == null ? null : String.valueOf(tripsId).trim());
    }

    /**
     * 整批撤回：作废司机作业单 → 取消配载方案 → OMS 订单回退 5→4 → 排线回退草稿（幂等，可重试）。
     */
    @Operation(summary = "整批撤回（清下游 + 排线回退草稿）")
    @PutMapping("/{id}/withdraw")
    @SaCheckPermission("dispatch:route:withdraw")
    public Object withdraw(@PathVariable("id") Long id,
                           @RequestParam(value = "reason", required = false) String reason) {
        return routePlanAssignService.withdraw(id, reason);
    }
}
