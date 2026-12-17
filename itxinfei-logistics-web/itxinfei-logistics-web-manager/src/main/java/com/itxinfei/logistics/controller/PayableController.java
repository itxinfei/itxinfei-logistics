package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端承运商应付（《79》卡 D ①）—— 薄转发至 itxinfei-logistics-oms。
 *
 * <p>网关前缀 {@code /api/manager/payable}。权限码沿用财务域命名习惯：
 * {@code finance:payable:page|confirm|write-off}（不用通配符，理由同 ManagerFreightBillController）。</p>
 *
 * <p>权限口径：《79》卡 D 要求财务专员操作、财务主管确认（D-45 分离）；D-45 落地前先按角色授权，
 * 代码层不再叠加兜底全权——是否存在"ADMIN 例外"由 RBAC 数据决定，不写死在接口上。</p>
 */
@RestController
@RequestMapping("payable")
@RequiredArgsConstructor
@Tag(name = "承运商应付")
public class PayableController {

    private final CarrierPayableFeign carrierPayableFeign;

    @Operation(summary = "应付分页列表")
    @GetMapping("/page")
    @SaCheckPermission("finance:payable:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "payableNo", required = false) String payableNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "status", required = false) Integer status) {
        return carrierPayableFeign.page(page, pageSize, payableNo, carrierId, status);
    }

    @Operation(summary = "确认应付（0→1）")
    @PostMapping("/{id}/confirm")
    @SaCheckPermission("finance:payable:confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestParam(value = "remark", required = false) String remark) {
        return carrierPayableFeign.confirm(id, remark);
    }

    @Operation(summary = "核销应付（1→2）")
    @PostMapping("/{id}/write-off")
    @SaCheckPermission("finance:payable:write-off")
    public Result writeOff(@PathVariable("id") Long id) {
        return carrierPayableFeign.writeOff(id);
    }

    /** 承运商月结对账单：按承运商 + 自然月实时汇总（不落账单头，避免与明细状态漂移）。 */
    @Operation(summary = "承运商月结对账单汇总")
    @GetMapping("/monthly-summary")
    @SaCheckPermission("finance:payable:page")
    public Result monthlySummary(@RequestParam("carrierId") Long carrierId,
                                 @RequestParam(value = "month", required = false) String month) {
        return carrierPayableFeign.monthlySummary(carrierId, month);
    }

    /**
     * 承运商月结对账单导出：列由后端白名单决定，每次导出写 oms_export_log 留痕。
     * 独立权限码 finance:payable:export —— 导出等于把成本明细带走，权限要单独收。
     */
    @Operation(summary = "承运商月结对账单导出（白名单 + 留痕）")
    @GetMapping("/monthly-export")
    @SaCheckPermission("finance:payable:export")
    public Result monthlyExport(@RequestParam("carrierId") Long carrierId,
                                @RequestParam(value = "month", required = false) String month) {
        return carrierPayableFeign.monthlyExport(carrierId, month);
    }
}
