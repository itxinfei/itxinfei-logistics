package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 司机端配载接口（C8《77》§8.10 / §9.2）
 *
 * <p>路径前缀 {@code /business/load-plan}，面向司机 App：查看本人任务的装车清单、装车/卸车扫码、
 * 封签、异常件人工豁免。所有写操作先做「方案绑定司机 = 当前登录用户」归属校验，再透传 WORK；
 * WORK 返回 {@code Result}（含业务 code/msg），失败原样返回，不允许静默提示成功。</p>
 *
 * @author itxinfei
 */
@Slf4j
@RestController
@Tag(name = "司机配载API")
@RequestMapping("business/load-plan")
public class DriverLoadPlanController {

    private final LoadPlanFeign loadPlanFeign;

    public DriverLoadPlanController(LoadPlanFeign loadPlanFeign) {
        this.loadPlanFeign = loadPlanFeign;
    }

    @Operation(summary = "司机查看任务装车清单（含清单行，按任务查不到方案时 data=null）")
    @GetMapping("/task/{taskId}")
    public Result task(@PathVariable("taskId") Long taskId) {
        Result taskResult = loadPlanFeign.task(taskId);
        Map<?, ?> data = dataMap(taskResult);
        if (data == null) {
            // 任务尚未配载（WORK findByTaskId 返回 null）：正常态，前端展示“暂无配载方案”
            return Result.ok().put("data", null);
        }
        Long planId = planIdOf(data);
        if (planId == null) {
            return Result.ok().put("data", null);
        }
        Result detail = loadPlanFeign.detail(planId);
        Map<?, ?> detailData = dataMap(detail);
        if (detailData == null) {
            return Result.error(400, "配载方案不存在");
        }
        Result deny = checkOwnership(detailData);
        if (deny != null) {
            return deny;
        }
        return detail;
    }

    @Operation(summary = "装车/卸车扫码：BFF 解析扫码内容为本方案运单，WORK 幂等判重")
    @PostMapping("/{id}/scan")
    public Result scan(@PathVariable("id") Long id, @RequestBody(required = false) LoadPlanScanDTO dto) {
        OwnedPlan owned = requireOwned(id);
        if (owned.deny != null) {
            return owned.deny;
        }
        if (dto == null) {
            return Result.error(400, "扫码内容不能为空");
        }
        // BFF 负责把扫码内容解析为方案内运单：匹配 运单ID/订单ID/货物条码；解析不到直接拒绝且不计进度
        Long transportOrderId = matchTransportOrderId(owned.plan, StringUtils.trimToEmpty(dto.getScanCode()));
        if (transportOrderId == null) {
            return Result.error(400, "条码未匹配本配载方案的任何运单");
        }
        dto.setTransportOrderId(transportOrderId);
        // 一票多件 P0：不传数量则由 WORK 取清单计划件数（申报口径，非包裹级核验）
        if (dto.getEventType() == null) {
            dto.setEventType(1);
        }
        if (StringUtils.isBlank(dto.getClientSource())) {
            dto.setClientSource("DRIVER_PDA");
        }
        // 重复扫码前置识别：该行对应事件已完成时不再调 WORK，返回 data=false 供前端提示（WORK 仍幂等兜底）
        if (isAlreadyScanned(owned.plan, transportOrderId, dto.getEventType())) {
            return Result.ok().put("msg", "重复扫码，未重复计数").put("data", false);
        }
        Result result = loadPlanFeign.scan(id, dto);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[C8] 司机扫码失败: planId={}, transportOrderId={}, msg={}", id, transportOrderId,
                    result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
            return result == null ? Result.error("itxinfei-logistics-work 不可用，扫码失败") : result;
        }
        return Result.ok().put("msg", "扫码成功").put("data", true);
    }

    @Operation(summary = "司机封签（未全部核验时 WORK 返回缺失清单）")
    @PostMapping("/{id}/seal")
    public Result seal(@PathVariable("id") Long id,
                       @RequestBody(required = false) LoadPlanSealDTO dto) {
        OwnedPlan owned = requireOwned(id);
        if (owned.deny != null) {
            return owned.deny;
        }
        Result result = loadPlanFeign.seal(id, dto);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[C8] 司机封签失败: planId={}, msg={}", id,
                    result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
            return result == null ? Result.error("itxinfei-logistics-work 不可用，封签失败") : result;
        }
        return result;
    }

    @Operation(summary = "扫码异常上报：异常件人工豁免（需异常码与备注）")
    @PostMapping("/{id}/exception")
    public Result exception(@PathVariable("id") Long id,
                            @RequestParam("transportOrderId") Long transportOrderId,
                            @RequestParam(value = "exceptionCode", required = false) String exceptionCode,
                            @RequestParam(value = "exceptionRemark", required = false) String exceptionRemark) {
        OwnedPlan owned = requireOwned(id);
        if (owned.deny != null) {
            return owned.deny;
        }
        Result result = loadPlanFeign.manualConfirm(id, transportOrderId, exceptionCode, exceptionRemark);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[C8] 司机异常豁免失败: planId={}, transportOrderId={}, msg={}", id, transportOrderId,
                    result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
            return result == null ? Result.error("itxinfei-logistics-work 不可用，异常上报失败") : result;
        }
        return result;
    }

    // ==================== 归属校验与解析 ====================

    /** 已归属的方案视图：detail map + 可能的拒绝原因 */
    private record OwnedPlan(Map<?, ?> plan, Result deny) {
    }

    private OwnedPlan requireOwned(Long planId) {
        Result detail = loadPlanFeign.detail(planId);
        Map<?, ?> data = dataMap(detail);
        if (data == null) {
            return new OwnedPlan(null, Result.error(400, "配载方案不存在"));
        }
        Result deny = checkOwnership(data);
        if (deny != null) {
            return new OwnedPlan(null, deny);
        }
        return new OwnedPlan(data, null);
    }

    /** 方案必须绑定司机，且与当前登录用户一致；防止越权扫码/封签/豁免 */
    private Result checkOwnership(Long planId) {
        Result detail = loadPlanFeign.detail(planId);
        Map<?, ?> data = dataMap(detail);
        if (data == null) {
            return Result.error(400, "配载方案不存在");
        }
        return checkOwnership(data);
    }

    private Result checkOwnership(Map<?, ?> plan) {
        Object driverId = plan.get("driverId");
        String userId = StringUtils.trimToEmpty(RequestContext.getUserId());
        if (driverId == null) {
            return Result.error(400, "方案未绑定司机，无法操作");
        }
        if (!String.valueOf(driverId).equals(userId)) {
            return Result.error(403, "只能操作本人配载方案");
        }
        return null;
    }

    private Map<?, ?> dataMap(Result result) {
        Object data = result == null ? null : result.get("data");
        return data instanceof Map ? (Map<?, ?>) data : null;
    }

    private Long planIdOf(Map<?, ?> plan) {
        Object id = plan.get("id");
        return id instanceof Number ? ((Number) id).longValue() : null;
    }

    /** 从方案清单中解析扫码内容对应的运单ID：依次匹配 运单ID / 订单ID / 货物条码 */
    private Long matchTransportOrderId(Map<?, ?> plan, String scanCode) {
        if (StringUtils.isBlank(scanCode)) {
            return null;
        }
        Object ordersValue = plan.get("orders");
        if (!(ordersValue instanceof List)) {
            return null;
        }
        for (Object item : (List<?>) ordersValue) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> order = (Map<?, ?>) item;
            if (scanCode.equals(String.valueOf(order.get("transportOrderId")))
                    || scanCode.equals(String.valueOf(order.get("orderId")))
                    || scanCode.equals(String.valueOf(order.get("cargoBarcode")))) {
                Object transportOrderId = order.get("transportOrderId");
                if (transportOrderId instanceof Number) {
                    return ((Number) transportOrderId).longValue();
                }
                try {
                    return Long.valueOf(String.valueOf(transportOrderId));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 该行对应事件是否已核验完成（1=装车事件看 loadStatus，2=卸车事件看 unloadStatus） */
    private boolean isAlreadyScanned(Map<?, ?> plan, Long transportOrderId, Integer eventType) {
        Object ordersValue = plan.get("orders");
        if (!(ordersValue instanceof List)) {
            return false;
        }
        boolean loading = !Integer.valueOf(2).equals(eventType);
        for (Object item : (List<?>) ordersValue) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> order = (Map<?, ?>) item;
            if (!String.valueOf(order.get("transportOrderId")).equals(String.valueOf(transportOrderId))) {
                continue;
            }
            Object status = order.get(loading ? "loadStatus" : "unloadStatus");
            // 清单行状态：1=已完成（已装/已卸）、3=人工豁免，均视为已核验
            String statusText = String.valueOf(status);
            return "1".equals(statusText) || "3".equals(statusText);
        }
        return false;
    }
}
