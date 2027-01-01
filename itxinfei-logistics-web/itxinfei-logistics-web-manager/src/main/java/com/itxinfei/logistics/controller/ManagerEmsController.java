/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：管理端 EMS 快递管理聚合层（收件→分拣→发运，派件复用 DIS）
 */
package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.EmsHandoverFeign;
import com.itxinfei.logistics.feign.EmsIntakeFeign;
import com.itxinfei.logistics.feign.EmsReconcileFeign;
import com.itxinfei.logistics.feign.EmsSortFeign;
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

import java.util.Map;

/**
 * 管理端 EMS 快递管理（EMS-01~03）—— 薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/ems。
 *
 * <p>快递商/网点管理视角：收件批量登记（收件即建运单）→ 分拣路由（规则→装车清单）→
 * 发运交接留痕；派件流转复用既有 DIS 取派件控制器，本控制器不新建状态机。
 * 权限码 {@code express:ems:*}（具体码持码方可见，禁用通配符，与 freight-bill 同口径）。</p>
 */
@RestController
@RequestMapping("/ems")
@RequiredArgsConstructor
@Tag(name = "EMS快递管理")
public class ManagerEmsController {

    private final EmsIntakeFeign emsIntakeFeign;
    private final EmsSortFeign emsSortFeign;
    private final EmsHandoverFeign emsHandoverFeign;
    private final EmsReconcileFeign emsReconcileFeign;

    /** EMS-01 批量收件登记 */
    @Operation(summary = "批量收件登记")
    @PostMapping("/intake/batch")
    @SaCheckPermission("express:ems:intake:batch")
    public Result intakeBatch(@RequestBody Map<String, Object> dto) {
        return emsIntakeFeign.batchIntake(dto);
    }

    /** EMS-01 收件清单分页 */
    @Operation(summary = "收件清单分页")
    @GetMapping("/intake/page")
    @SaCheckPermission("express:ems:intake:page")
    public Result intakePage(@RequestParam(value = "page", required = false) Integer page,
                             @RequestParam(value = "pageSize", required = false) Integer pageSize,
                             @RequestParam(value = "waybillNo", required = false) String waybillNo,
                             @RequestParam(value = "sortStatus", required = false) Integer sortStatus) {
        return emsIntakeFeign.intakePage(page, pageSize, waybillNo, sortStatus);
    }

    /** EMS-02 路由规则分页 */
    @Operation(summary = "路由规则分页")
    @GetMapping("/rules/page")
    @SaCheckPermission("express:ems:rule:page")
    public Result rulePage(@RequestParam(value = "page", required = false) Integer page,
                          @RequestParam(value = "pageSize", required = false) Integer pageSize,
                          @RequestParam(value = "ruleName", required = false) String ruleName,
                          @RequestParam(value = "status", required = false) Integer status) {
        return emsSortFeign.rulePage(page, pageSize, ruleName, status);
    }

    /** EMS-02 保存路由规则 */
    @Operation(summary = "保存路由规则")
    @PostMapping("/rules")
    @SaCheckPermission("express:ems:rule:save")
    public Result saveRule(@RequestBody Map<String, Object> dto) {
        return emsSortFeign.saveRule(dto);
    }

    /** EMS-02 启停路由规则 */
    @Operation(summary = "启停路由规则")
    @PostMapping("/rules/{id}/status")
    @SaCheckPermission("express:ems:rule:toggle")
    public Result toggleRuleStatus(@PathVariable("id") Long id,
                                  @RequestParam("status") Integer status) {
        return emsSortFeign.toggleRuleStatus(id, status);
    }

    /** EMS-02 执行分拣 */
    @Operation(summary = "执行分拣")
    @PostMapping("/sort")
    @SaCheckPermission("express:ems:sort:run")
    public Result sortAll() {
        return emsSortFeign.sortAll();
    }

    /** EMS-02 装车清单分页 */
    @Operation(summary = "装车清单分页")
    @GetMapping("/sort-results/page")
    @SaCheckPermission("express:ems:sort:list")
    public Result sortResultPage(@RequestParam(value = "page", required = false) Integer page,
                                 @RequestParam(value = "pageSize", required = false) Integer pageSize,
                                 @RequestParam(value = "lineId", required = false) Long lineId) {
        return emsSortFeign.sortResultPage(page, pageSize, lineId);
    }

    /** EMS-03 发运交接 */
    @Operation(summary = "发运交接")
    @PostMapping("/handover")
    @SaCheckPermission("express:ems:handover")
    public Result handover(@RequestParam("lineId") Long lineId,
                           @RequestParam("fromStationId") Long fromStationId,
                           @RequestParam("toStationId") Long toStationId,
                           @RequestParam(value = "handoverBy", required = false) Long handoverBy,
                           @RequestParam(value = "remark", required = false) String remark) {
        return emsHandoverFeign.handover(lineId, fromStationId, toStationId, handoverBy, remark);
    }

    /** EMS-03 交接记录分页（交接留痕查询） */
    @Operation(summary = "交接记录分页")
    @GetMapping("/handover/page")
    @SaCheckPermission("express:ems:handover:page")
    public Result handoverPage(@RequestParam(value = "page", required = false) Integer page,
                               @RequestParam(value = "pageSize", required = false) Integer pageSize,
                               @RequestParam(value = "lineId", required = false) Long lineId) {
        return emsHandoverFeign.handoverPage(page, pageSize, lineId);
    }

    // ==================== EMS-04 快递对账 ====================

    /** EMS-04 导入渠道账单并完成一次匹配 */
    @Operation(summary = "导入快递对账账单")
    @PostMapping("/reconcile/import")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileImport(@RequestBody Map<String, Object> dto) {
        return emsReconcileFeign.importBill(dto, currentOperator());
    }

    /** EMS-04 对账单分页 */
    @Operation(summary = "对账单分页")
    @GetMapping("/reconcile/bill/page")
    @SaCheckPermission("express:ems:reconcile:list")
    public Result reconcileBillPage(@RequestParam(value = "page", required = false) Integer page,
                                    @RequestParam(value = "pageSize", required = false) Integer pageSize,
                                    @RequestParam(value = "providerCode", required = false) String providerCode,
                                    @RequestParam(value = "billMonth", required = false) String billMonth,
                                    @RequestParam(value = "status", required = false) Integer status) {
        return emsReconcileFeign.billPage(page, pageSize, providerCode, billMonth, status);
    }

    /** EMS-04 对账单详情（含逐票明细） */
    @Operation(summary = "对账单详情")
    @GetMapping("/reconcile/bill/{billId}")
    @SaCheckPermission("express:ems:reconcile:list")
    public Result reconcileBillDetail(@PathVariable("billId") Long billId) {
        return emsReconcileFeign.billDetail(billId);
    }

    /** EMS-04 重新匹配 */
    @Operation(summary = "重新匹配对账单")
    @PostMapping("/reconcile/bill/{billId}/reconcile")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileRerun(@PathVariable("billId") Long billId) {
        return emsReconcileFeign.reReconcile(billId, currentOperator());
    }

    /** EMS-04 处理单条差异 */
    @Operation(summary = "处理对账差异")
    @PostMapping("/reconcile/item/{itemId}/handle")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileHandleItem(@PathVariable("itemId") Long itemId,
                                      @RequestParam("handleStatus") Integer handleStatus,
                                      @RequestParam(value = "remark", required = false) String remark) {
        return emsReconcileFeign.handleItem(itemId, handleStatus, remark, currentOperator());
    }

    /** EMS-04 确认对账单 */
    @Operation(summary = "确认对账单")
    @PostMapping("/reconcile/bill/{billId}/confirm")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileConfirm(@PathVariable("billId") Long billId) {
        return emsReconcileFeign.confirm(billId, currentOperator());
    }

    /** EMS-04 结算对账单 */
    @Operation(summary = "结算对账单")
    @PostMapping("/reconcile/bill/{billId}/settle")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileSettle(@PathVariable("billId") Long billId) {
        return emsReconcileFeign.settle(billId, currentOperator());
    }

    /** EMS-04 作废对账单 */
    @Operation(summary = "作废对账单")
    @PostMapping("/reconcile/bill/{billId}/void")
    @SaCheckPermission("express:ems:reconcile:operate")
    public Result reconcileVoid(@PathVariable("billId") Long billId,
                                @RequestParam("reason") String reason) {
        return emsReconcileFeign.voidBill(billId, reason, currentOperator());
    }

    /** 当前登录人ID（无登录态时留空，对账留痕允许为空） */
    private Long currentOperator() {
        return StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
    }
}
