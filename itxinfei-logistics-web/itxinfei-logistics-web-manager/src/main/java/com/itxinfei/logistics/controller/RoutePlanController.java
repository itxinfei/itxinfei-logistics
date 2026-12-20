package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DispatchOpsFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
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
 * 管理端人工排线 / 波次（FEAT-006）—— 薄转发至 itxinfei-logistics-dispatch，
 * 网关前缀 {@code /api/manager/route-plan}。
 *
 * <p>权限码三枚：{@code dispatch:route:list} 看列表/详情、{@code dispatch:route:generate} 生成排线、
 * {@code dispatch:route:cancel} 取消草稿排线。整批指派/撤回的权限随批3补。</p>
 */
@RestController
@RequestMapping("route-plan")
@RequiredArgsConstructor
@Tag(name = "人工排线/波次")
public class RoutePlanController {

    private final DispatchOpsFeign dispatchOpsFeign;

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
}
