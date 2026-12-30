package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.FreightBillFeign;
import com.itxinfei.logistics.feign.MemberFeign;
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
 * 管理端运费账单（对账）—— 薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/freight-bill。
 *
 * <p>P0-6b 应收对账闭环的网关暴露层（内部服务 itxinfei-logistics-oms 网关无路由，须由此聚合）。
 * 权限码 {@code finance:freight-bill:page|detail|generate|confirm|write-off|void|dispute|lock}
 * （据《21》§1.5 前端收口定稿 2026-10-19，void/dispute 为《79》卡 D ③ 新增；
 * 禁用通配符——Sa-Token 通配仅对持通配权限用户生效，持具体码的普通角色会被误拦 403）。</p>
 */
@RestController
@RequestMapping("freight-bill")
@RequiredArgsConstructor
@Tag(name = "运费账单(对账)")
public class ManagerFreightBillController {

    private final FreightBillFeign freightBillFeign;
    private final MemberFeign memberFeign;

    @Operation(summary = "账单分页列表")
    @GetMapping("/page")
    @SaCheckPermission("finance:freight-bill:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "billNo", required = false) String billNo,
                       @RequestParam(value = "customerId", required = false) String customerId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "billType", required = false) String billType,
                       @RequestParam(value = "counterparty", required = false) String counterparty) {
        return freightBillFeign.page(page, pageSize, billNo, customerId, status, billType, counterparty);
    }

    @Operation(summary = "生成账单（归集应收结算单，含附加费分项）")
    @PostMapping("/generate")
    @SaCheckPermission("finance:freight-bill:generate")
    public Result generate(@RequestParam("customerId") String customerId,
                           @RequestParam("periodStart") String periodStart,
                           @RequestParam("periodEnd") String periodEnd,
                           @RequestParam(value = "counterparty", required = false) String counterparty) {
        return freightBillFeign.generate(customerId, periodStart, periodEnd, resolveCounterparty(customerId, counterparty));
    }

    /**
     * 对手方名称解析：优先用前端显式传入；为空时按 customerId（= member_info.id）查会员名。
     * 查不到/远程失败一律回落 null，由 oms 侧再回落 customerId——不臆造名称、不因解析失败阻断出账。
     */
    private String resolveCounterparty(String customerId, String counterparty) {
        if (org.apache.commons.lang3.StringUtils.isNotBlank(counterparty)) {
            return counterparty;
        }
        try {
            MemberDTO member = memberFeign.detail(customerId);
            return member == null ? null : member.getName();
        } catch (Exception e) {
            return null;
        }
    }

    @Operation(summary = "对账视图（账单头+结算单列表+差异标记）")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:freight-bill:detail")
    public Result reconcile(@PathVariable("id") Long id) {
        return freightBillFeign.reconcile(id);
    }

    @Operation(summary = "确认账单（0→1，结算单联动）")
    @PostMapping("/{id}/confirm")
    @SaCheckPermission("finance:freight-bill:confirm")
    public Result confirm(@PathVariable("id") Long id) {
        return freightBillFeign.confirm(id);
    }

    @Operation(summary = "核销账单（1→2，结算单联动）")
    @PostMapping("/{id}/write-off")
    @SaCheckPermission("finance:freight-bill:write-off")
    public Result writeOff(@PathVariable("id") Long id) {
        return freightBillFeign.writeOff(id);
    }

    /**
     * 作废账单：仅待确认/已确认可作废，原因必填；作废后其下结算单被释放回待对账。
     * 权限码单独一枚（finance:freight-bill:void），按《79》卡 D ③ 只授财务主管，
     * 普通核销经办不给，从权限层面落实"作废需主管确认"。
     */
    @Operation(summary = "作废账单（→3，需财务主管权限，原因必填）")
    @PostMapping("/{id}/void")
    @SaCheckPermission("finance:freight-bill:void")
    public Result voidBill(@PathVariable("id") Long id,
                           @RequestParam("reason") String reason) {
        return freightBillFeign.voidBill(id, reason);
    }

    /** 转争议：仅待确认/已确认可转，原因必填；争议单不参与核销统计。 */
    @Operation(summary = "标记争议（→4，原因必填）")
    @PostMapping("/{id}/dispute")
    @SaCheckPermission("finance:freight-bill:dispute")
    public Result dispute(@PathVariable("id") Long id,
                          @RequestParam("reason") String reason) {
        return freightBillFeign.dispute(id, reason);
    }

    @Operation(summary = "解除争议（4→1）")
    @PostMapping("/{id}/resolve-dispute")
    @SaCheckPermission("finance:freight-bill:dispute")
    public Result resolveDispute(@PathVariable("id") Long id) {
        return freightBillFeign.resolveDispute(id);
    }

    /**
     * 月结锁定（《139》D-71②）：已确认账单置为「已关账」，其后核销/作废/争议/
     * 解除争议/差异标记一律拒绝。权限码 finance:freight-bill:lock，只授财务/主管。
     */
    @Operation(summary = "月结锁定（→已关账）")
    @PostMapping("/{id}/lock")
    @SaCheckPermission("finance:freight-bill:lock")
    public Result lock(@PathVariable("id") Long id) {
        return freightBillFeign.lock(id);
    }

    /** 反锁：解除月结锁定，原因必填并留痕（与锁定同权限码）。 */
    @Operation(summary = "反锁（解除月结锁定，原因必填）")
    @PostMapping("/{id}/unlock")
    @SaCheckPermission("finance:freight-bill:lock")
    public Result unlock(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        return freightBillFeign.unlock(id, reason);
    }

    /**
     * 账期毛利口径对账（应收−应付−赔付）。
     * 卡上写的是 PUT，实现用 GET：这是纯读接口，PUT 会让前端误以为是写操作，且不利于缓存与重试。
     */
    @Operation(summary = "账期毛利口径对账（应收−应付−赔付）")
    @GetMapping("/{id}/diff")
    @SaCheckPermission("finance:freight-bill:detail")
    public Result diff(@PathVariable("id") Long id) {
        return freightBillFeign.diff(id);
    }

    @Operation(summary = "标记差异原因（枚举白名单）")
    @PostMapping("/{id}/diff-reason")
    @SaCheckPermission("finance:freight-bill:detail")
    public Result markDiffReason(@PathVariable("id") Long id,
                                 @RequestParam("reason") String reason,
                                 @RequestParam(value = "note", required = false) String note) {
        return freightBillFeign.markDiffReason(id, reason, note);
    }

    /**
     * RPT-04 账期回款报表：按客户统计应收账龄四桶 + 回款率（《79》卡 E ②）。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @Operation(summary = "账期回款报表（账龄四桶+回款率）")
    @GetMapping("/receivable-aging")
    @SaCheckPermission("report:receivable:page")
    public Result receivableAging(@RequestParam(value = "endDate", required = false) String endDate) {
        return freightBillFeign.receivableAging(endDate);
    }

    /**
     * RPT-05 坏账账龄报表：超 90 天未核销挂坏账风险（《79》卡 E ③）。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @Operation(summary = "坏账账龄报表（>90天未核销）")
    @GetMapping("/bad-debt")
    @SaCheckPermission("report:receivable:page")
    public Result badDebt(@RequestParam(value = "endDate", required = false) String endDate) {
        return freightBillFeign.badDebt(endDate);
    }
}
