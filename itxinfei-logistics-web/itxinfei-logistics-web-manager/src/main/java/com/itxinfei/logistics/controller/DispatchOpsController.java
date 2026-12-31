package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DispatchOpsFeign;
import com.itxinfei.logistics.feign.UserFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;
import java.util.Map;

/**
 * 管理端调度执行与人工干预（《79》卡 H-1）—— 薄转发至 itxinfei-logistics-dispatch，
 * 网关前缀 {@code /api/manager/dispatch-ops}。
 *
 * <p>解决的问题：调度一直是黑盒——定时任务在 xxl-job 控制台跑，运营既看不到「这次为什么这么配」，
 * 也没有带留痕的手动重跑入口（原来只能靠 {@code /schedule/run/{id}} 裸调）。
 * 本控制器把执行记录、阶段结果（分组/线路/车次车辆司机）、被排除订单、人工干预收在一页里。</p>
 *
 * <p>权限码两枚（禁用通配，普通角色会被误拦 403）：
 * <ul>
 *   <li>{@code dispatch:ops:view}：看执行记录与阶段结果（运维/车队/调度）</li>
 *   <li>{@code dispatch:ops:rerun}：人工干预重跑（会改调度结论 + 落合规留痕，收窄到调度与管理）</li>
 * </ul></p>
 */
@RestController
@RequestMapping("dispatch-ops")
@RequiredArgsConstructor
@Tag(name = "调度执行与干预")
public class DispatchOpsController {

    private final DispatchOpsFeign dispatchOpsFeign;
    private final UserFeign userFeign;

    /**
     * 机构缺省补全：dispatch 侧 page 在未传 jobId 时强制要求 orgId，
     * 而前端「调度执行记录」页面按当前登录机构查看，不显式传参；
     * 因此这里统一按登录用户反查所属机构（口径同 TransforCenterBusinessController#saveAgency 的缺省回退）。
     */
    private Long resolveOrgId(Long orgId) {
        if (orgId != null) {
            return orgId;
        }
        String userId = RequestContext.getUserId();
        if (userId == null || userId.isBlank()) {
            return null;
        }
        // 登录态串统一走 IdUtils：解析失败按未登录处理，不抛 NFE
        Long uid = IdUtils.parseOrNull(userId);
        if (uid == null) {
            return null;
        }
        try {
            UserDTO currentUser = userFeign.get(uid);
            return currentUser == null ? null : currentUser.getOrgId();
        } catch (Exception e) {
            return null;
        }
    }

    @Operation(summary = "执行记录分页（按机构）")
    @GetMapping("/page")
    @SaCheckPermission("dispatch:ops:view")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "orgId", required = false) Long orgId,
                       @RequestParam(value = "jobId", required = false) Long jobId) {
        return Result.ok().put("data", dispatchOpsFeign.logPage(page, pageSize, resolveOrgId(orgId), jobId));
    }

    @Operation(summary = "单次执行详情（分组/线路/车次车辆司机）")
    @GetMapping("/log/{id}")
    @SaCheckPermission("dispatch:ops:view")
    public Result logDetail(@PathVariable("id") Long id) {
        Map<String, Object> detail = dispatchOpsFeign.logDetail(id);
        if (detail == null || detail.isEmpty()) {
            return Result.error(404, "执行记录不存在");
        }
        return Result.ok().put("data", detail);
    }

    @Operation(summary = "异常调度单分页（被排除的订单及原因）")
    @GetMapping("/exception/page")
    @SaCheckPermission("dispatch:ops:view")
    public Result exceptionPage(@RequestParam(value = "page", required = false) Integer page,
                                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                                @RequestParam(value = "status", required = false) Integer status,
                                @RequestParam(value = "orgId", required = false) Long orgId) {
        return dispatchOpsFeign.exceptionPage(page, pageSize, status, resolveOrgId(orgId));
    }

    @Operation(summary = "干预理由枚举（白名单）")
    @GetMapping("/reasons")
    @SaCheckPermission("dispatch:ops:view")
    public Result reasons() {
        return dispatchOpsFeign.interveneReasons();
    }

    @Operation(summary = "人工干预并重跑（先留痕后重跑）")
    @PostMapping("/rerun")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result rerun(@RequestBody Map<String, Object> form) {
        return dispatchOpsFeign.interveneRerun(form);
    }

    // ---------- M3 智能路径重算（《113》§SPEC-3）----------

    /**
     * 当前登录用户id：留痕与「触发方=调度」判定用；未登录按空处理（dispatch 侧会记为系统触发）。
     */
    private Long currentOperatorId() {
        String userId = RequestContext.getUserId();
        return userId == null || userId.isBlank() ? null : IdUtils.parseOrNull(userId);
    }

    @Operation(summary = "手动触发路径重算（仅已指派排线）")
    @PostMapping("/routePlan/{id}/recalculate")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result routePlanRecalculate(@PathVariable("id") Long id) {
        return dispatchOpsFeign.routePlanRecalculate(id, currentOperatorId());
    }

    @Operation(summary = "确认路线建议（切生效，版本+1）")
    @PostMapping("/routePlan/{id}/recalc/confirm")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result routePlanRecalcConfirm(@PathVariable("id") Long id) {
        return dispatchOpsFeign.routePlanRecalcConfirm(id, currentOperatorId());
    }

    @Operation(summary = "驳回路线建议（保留原线路）")
    @PostMapping("/routePlan/{id}/recalc/reject")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result routePlanRecalcReject(@PathVariable("id") Long id,
                                        @RequestParam(value = "reason", required = false) String reason) {
        return dispatchOpsFeign.routePlanRecalcReject(id, currentOperatorId(), reason);
    }

    @Operation(summary = "路线历史版本（最近变更在前）")
    @GetMapping("/routePlan/{id}/versions")
    @SaCheckPermission("dispatch:ops:view")
    public Result routePlanVersions(@PathVariable("id") Long id) {
        return dispatchOpsFeign.routePlanVersions(id);
    }

    @Operation(summary = "该机构干预留痕")
    @GetMapping("/records")
    @SaCheckPermission("dispatch:ops:view")
    public Result records(@RequestParam("orgId") Long orgId,
                          @RequestParam(value = "limit", required = false) Integer limit) {
        return dispatchOpsFeign.interveneRecords(orgId, limit);
    }

    // ---------- 末端 TSP 重算（《109》§SPEC-3 / M3 缺口 6）----------

    /**
     * 手动重排某快递员的剩余末端停靠点。
     *
     * <p>与干线 {@link #routePlanRecalculate} 的区别：干线改机构级线路、要调度确认；
     * 本端点改的是快递员手上取派件任务的执行顺序（work_pickup_dispatch_task.route_seq），
     * 直接生效、无需确认，因此权限沿用 {@code dispatch:ops:rerun}。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     */
    @Operation(summary = "手动重排某快递员的剩余末端路线")
    @PostMapping("/terminalRoute/recalculate")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result terminalRouteRecalculate(@RequestParam("courierId") Long courierId) {
        if (courierId == null) {
            return Result.error(400, "快递员id不能为空");
        }
        return Result.ok().put("data", dispatchOpsFeign.terminalRouteRecalculate(courierId, "MANUAL"));
    }

    @Operation(summary = "查某快递员的当前末端路线（按顺序）")
    @GetMapping("/terminalRoute/today")
    @SaCheckPermission("dispatch:ops:view")
    public Result terminalRouteToday(@RequestParam("courierId") Long courierId) {
        if (courierId == null) {
            return Result.error(400, "快递员id不能为空");
        }
        return Result.ok().put("data", dispatchOpsFeign.terminalRouteToday(courierId));
    }

    /**
     * 人工调序：按拖拽排定的顺序直接落 route_seq（《109》§4.2 人工微调）。
     *
     * <p>与重算同权限 {@code dispatch:ops:rerun}：两者都改快递员手上的执行顺序、都直接生效，
     * 不另开权限码，避免再动一次菜单与角色授权。</p>
     *
     * <p>入参在前置校验：{@code taskIds} 必须是非空数组，否则直接 400——
     * 空列表到 service 层也只是被拒，但到了前端提示不如这里直接给清楚。</p>
     */
    @Operation(summary = "人工调序（拖拽末端路线顺序，直接生效）")
    @PostMapping("/terminalRoute/adjust")
    @SaCheckPermission("dispatch:ops:rerun")
    public Result terminalRouteAdjust(@RequestBody Map<String, Object> form) {
        if (form == null || form.get("courierId") == null
                || String.valueOf(form.get("courierId")).isBlank()) {
            return Result.error(400, "快递员id不能为空");
        }
        Object taskIds = form.get("taskIds");
        if (!(taskIds instanceof Collection<?> ids) || ids.isEmpty()) {
            return Result.error(400, "任务顺序不能为空");
        }
        return Result.ok().put("data", dispatchOpsFeign.terminalRouteAdjust(form));
    }
}
