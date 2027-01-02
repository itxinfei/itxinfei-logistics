package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.LoadPlanFreightDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.DTO.ReassignTaskView;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanFreight;
import com.itxinfei.logistics.service.loadplan.ILoadPlanFreightService;
import com.itxinfei.logistics.service.loadplan.ILoadPlanReassignService;
import com.itxinfei.logistics.service.loadplan.ILoadPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 配载方案内部接口（C8《77》§8.3）
 *
 * <p>数据/服务层，网关无 /api/work 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/load-plan/*}、司机端 BFF 聚合 {@code /api/driver/load-plan/*} 暴露。</p>
 */
@Slf4j
@RestController
@RequestMapping("load-plan")
@RequiredArgsConstructor
@Tag(name = "配载方案")
public class LoadPlanController {

    private final ILoadPlanService loadPlanService;
    private final ILoadPlanReassignService loadPlanReassignService;
    private final ILoadPlanFreightService loadPlanFreightService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "确认配载方案（WORK 本地事务）")
    @PostMapping("/confirm")
    public Result confirm(@RequestBody LoadPlanConfirmDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            LoadPlanDTO plan = loadPlanService.confirm(dto);
            return Result.ok().put("data", plan);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "方案详情（头+清单）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", loadPlanService.detail(id));
    }

    @Operation(summary = "方案分页")
    @PostMapping("/page")
    public Result page(@RequestBody(required = false) LoadPlanQueryDTO query,
                       @RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Page<WorkLoadPlan> p = loadPlanService.page(page, pageSize, query);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "按运输任务查方案")
    @GetMapping("/task/{taskId}")
    public Result task(@PathVariable("taskId") Long taskId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        WorkLoadPlan plan = loadPlanService.findByTaskId(taskId);
        return Result.ok().put("data", plan);
    }

    @Operation(summary = "车辆/司机未完成占用查询")
    @GetMapping("/active")
    public Result active(@RequestParam(value = "truckId", required = false) Long truckId,
                        @RequestParam(value = "driverId", required = false) Long driverId) {
        Map<String, Object> occupancy = loadPlanService.activeOccupancy(truckId, driverId);
        return Result.ok().put("data", occupancy);
    }

    @Operation(summary = "批量在途占用车辆ID（调度候选去重）")
    @PostMapping("/active/trucks")
    public Result occupiedTrucks(@RequestBody List<Long> truckIds) {
        return Result.ok().put("data", loadPlanService.listOccupiedTruckIds(truckIds));
    }

    @Operation(summary = "发车前调整清单")
    @PostMapping("/{id}/adjust")
    public Result adjust(@PathVariable("id") Long id, @RequestBody LoadPlanAdjustDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.adjust(id, dto);
        return ok ? Result.ok() : Result.error(400, "方案状态已变化，请刷新后重试");
    }

    @Operation(summary = "装车/卸车扫码")
    @PostMapping("/{id}/scan")
    public Result scan(@PathVariable("id") Long id, @RequestBody LoadPlanScanDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.scan(id, dto);
        return ok ? Result.ok() : Result.error(400, "扫码失败");
    }

    @Operation(summary = "封签")
    @PostMapping("/{id}/seal")
    public Result seal(@PathVariable("id") Long id, @RequestBody(required = false) LoadPlanSealDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.seal(id, dto);
        return ok ? Result.ok() : Result.error(400, "封签失败");
    }

    @Operation(summary = "发车前解封")
    @PostMapping("/{id}/unseal")
    public Result unseal(@PathVariable("id") Long id,
                         @RequestParam(value = "remark", required = false) String remark) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.unseal(id, remark);
        return ok ? Result.ok() : Result.error(400, "解封失败");
    }

    @Operation(summary = "异常件人工豁免")
    @PostMapping("/{id}/manual-confirm")
    public Result manualConfirm(@PathVariable("id") Long id,
                                @RequestParam("transportOrderId") Long transportOrderId,
                                @RequestParam(value = "exceptionCode", required = false) String exceptionCode,
                                @RequestParam(value = "exceptionRemark", required = false) String exceptionRemark) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.manualConfirm(id, transportOrderId, exceptionCode, exceptionRemark);
        return ok ? Result.ok() : Result.error(400, "人工豁免失败");
    }

    @Operation(summary = "取消方案并释放资源")
    @PostMapping("/{id}/cancel")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.cancel(id, reason);
        return ok ? Result.ok() : Result.error(400, "取消失败");
    }

    @Operation(summary = "发运（必须已封签）")
    @PostMapping("/{id}/departure")
    public Result departure(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.departure(id);
        return ok ? Result.ok() : Result.error(400, "发运失败");
    }

    @Operation(summary = "到车卸车核验")
    @PostMapping("/{id}/arrival")
    public Result arrival(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = loadPlanService.arrival(id);
        return ok ? Result.ok() : Result.error(400, "到车核验失败");
    }

    // ==================== POD-07 零担拼车运费按比例拆分 ====================

    /**
     * 运费分摊试算（不落库）。
     *
     * <p>整车运费总额由调度/财务按与客户的约定口径录入；策略留空默认按重量（零担计费主口径），
     * 件数/体积可作为替代口径。降级时 {@code degraded=true} 并在 {@code degradeReason} 说明原因。</p>
     */
    @Operation(summary = "运费分摊试算（零担拼车，不落库）")
    @PostMapping("/{id}/freight/preview")
    public Result freightPreview(@PathVariable("id") Long id, @RequestBody LoadPlanFreightDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanFreightService.preview(
                    id, dto == null ? null : dto.getTotalFreight(), dto == null ? null : dto.getStrategy()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * 运费分摊确认：软删该方案旧批次后落新批次，重复调用幂等覆盖。
     *
     * <p>落库后即成为该拼车组各订单的客户运费拆分口径，供下游账单/对账按订单归集；
     * 装车重量变化（复称）后可随时按同口径重算。</p>
     */
    @Operation(summary = "运费分摊确认（零担拼车，幂等覆盖）")
    @PostMapping("/{id}/freight")
    public Result freightAllocate(@PathVariable("id") Long id, @RequestBody LoadPlanFreightDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (dto == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            return Result.ok().put("data", loadPlanFreightService.allocate(
                    id, dto.getTotalFreight(), dto.getStrategy(), currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "查该方案当前运费分摊明细")
    @GetMapping("/{id}/freight")
    public Result freightList(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<WorkLoadPlanFreight> items = loadPlanFreightService.listByPlan(id);
        Map<String, Object> vo = new java.util.LinkedHashMap<>();
        vo.put("planId", id);
        vo.put("items", items);
        vo.put("allocatedSum", items.stream()
                .map(f -> f.getShareAmount() == null ? java.math.BigDecimal.ZERO : f.getShareAmount())
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
        vo.put("totalFreight", items.isEmpty() ? null : items.get(0).getTotalFreight());
        vo.put("batchNo", items.isEmpty() ? null : items.get(0).getBatchNo());
        vo.put("degraded", !items.isEmpty() && Integer.valueOf(1).equals(items.get(0).getDegraded()));
        vo.put("degradeReason", items.isEmpty() ? null : items.get(0).getDegradeReason());
        return Result.ok().put("data", vo);
    }

    /**
     * 查某订单的拼车运费分摊依据（POD-07 需求②「账单透明」/ 需求④「多对多分摊」）。
     *
     * <p>一个客户可跨多车（同一订单在多个拼车方案里各分摊一次），故按订单聚合返回全部方案的分摊明细；
     * 比例可复算：{@code shareRatio × totalFreight = shareAmount}（尾差由末单吸收）。</p>
     */
    @Operation(summary = "查订单的拼车运费分摊依据（跨方案）")
    @GetMapping("/freight/order/{orderId}")
    public Result freightListByOrder(@PathVariable("orderId") Long orderId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<WorkLoadPlanFreight> items = loadPlanFreightService.listByOrder(orderId);
        Map<String, Object> vo = new java.util.LinkedHashMap<>();
        vo.put("orderId", orderId);
        vo.put("items", items);
        vo.put("planCount", items.stream()
                .map(WorkLoadPlanFreight::getPlanId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .count());
        vo.put("allocatedSum", items.stream()
                .map(f -> f.getShareAmount() == null ? java.math.BigDecimal.ZERO : f.getShareAmount())
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
        return Result.ok().put("data", vo);
    }

    /** 操作人：请求头 userid；非数字（异常态）返回 null，不让审计字段把业务打 500 */
    private Long currentUserId() {
        String userId = RequestContext.getUserId();
        if (StringUtils.isBlank(userId)) {
            return null;
        }
        try {
            return Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 受影响可改派任务（内部端点，供 dispatch 自动改派编排查询）。
     *
     * <p>不做身份校验：MQ/定时任务线程没有 userid 头，与 {@code /transport-task/internal/**} 同一惯例。
     * 只读，返回方案状态 DRAFT/CONFIRMED/LOADING 且任务未完结的记录。</p>
     */
    @Operation(summary = "受影响可改派任务（内部·自动改派编排用）")
    @GetMapping("/internal/reassign-tasks")
    public Result reassignTasks(@RequestParam(value = "truckId", required = false) Long truckId,
                                @RequestParam(value = "driverId", required = false) Long driverId) {
        List<ReassignTaskView> views = loadPlanReassignService.listActiveReassignTasks(truckId, driverId);
        return Result.ok().put("data", views);
    }

    /**
     * 改派（内部端点，供 dispatch 自动链路调用）。
     *
     * <p>与 {@link #reassign} 同语义，但<b>不校验用户身份</b>——自动链路没有登录态，
     * 可靠性由「事件幂等 + 原因码白名单 + work 侧留痕」承担。</p>
     */
    @Operation(summary = "内部改派（自动链路调用）")
    @PostMapping("/internal/reassign/{id}")
    public Result internalReassign(@PathVariable("id") Long id, @RequestBody LoadPlanReassignDTO dto) {
        try {
            ReassignResultDTO result = loadPlanReassignService.reassign(id, dto);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "改派（换车/换人，在途转人工）")
    @PostMapping("/{id}/reassign")
    public Result reassign(@PathVariable("id") Long id, @RequestBody LoadPlanReassignDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            ReassignResultDTO result = loadPlanReassignService.reassign(id, dto);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
