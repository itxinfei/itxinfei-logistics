package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.service.IFreightBillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

/**
 * 运费账单（对账）内部接口 —— P0-6b 应收对账闭环
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/freight-bill/*} 暴露（见 FreightBillFeign）。</p>
 *
 * <p>身份校验 deny-by-default：直连端口须网关透传 userid，否则拒绝。</p>
 */
@Slf4j
@RestController
@RequestMapping("freight-bill")
@Tag(name = "运费账单(对账)")
public class FreightBillController {

    @Autowired
    private IFreightBillService freightBillService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "生成账单（归集应收结算单，含附加费分项）")
    @PostMapping("/generate")
    public Result generate(@RequestParam("customerId") String customerId,
                           @RequestParam("periodStart") LocalDate periodStart,
                           @RequestParam("periodEnd") LocalDate periodEnd,
                           @RequestParam(value = "counterparty", required = false) String counterparty) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (StringUtils.isBlank(customerId) || periodStart == null || periodEnd == null) {
            return Result.error(400, "客户id与账期起止不能为空");
        }
        try {
            FreightBill bill = freightBillService.generate(customerId, periodStart, periodEnd, currentOperator(),
                    counterparty);
            if (bill == null) {
                return Result.error(400, "无可归集的应收结算单，或同客户同账期账单已存在（幂等拒绝）");
            }
            return Result.ok().put("data", bill);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "按账期批量出账（自动化月结：扫描全部有可归集结算单的客户）")
    @PostMapping("/generate-by-period")
    public Result generateByPeriod(@RequestParam("periodStart") LocalDate periodStart,
                                   @RequestParam("periodEnd") LocalDate periodEnd) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (periodStart == null || periodEnd == null) {
            return Result.error(400, "账期起止不能为空");
        }
        try {
            Map<String, Object> summary = freightBillService.generateByPeriod(
                    periodStart.toString(), periodEnd.toString(), currentOperator());
            return Result.ok().put("data", summary);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[账单] 批量出账异常: period={}~{}", periodStart, periodEnd, e);
            return Result.error(500, "批量出账异常: " + e.getMessage());
        }
    }

    @Operation(summary = "账单分页列表")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "billNo", required = false) String billNo,
                       @RequestParam(value = "customerId", required = false) String customerId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "billType", required = false) String billType,
                       @RequestParam(value = "counterparty", required = false) String counterparty) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data",
                freightBillService.page(page, pageSize, billNo, customerId, status, billType, counterparty));
    }

    @Operation(summary = "对账视图（账单头+结算单列表+差异标记）")
    @GetMapping("/{id}")
    public Result reconcile(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Map<String, Object> vo = freightBillService.reconcile(id);
        if (vo == null) {
            return Result.error(404, "账单不存在");
        }
        return Result.ok().put("data", vo);
    }

    @Operation(summary = "确认账单（0→1，结算单联动 0→1）")
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = freightBillService.confirm(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "确认失败：账单不存在或状态非待确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "核销账单（1→2，结算单联动 1→2）")
    @PostMapping("/{id}/write-off")
    public Result writeOff(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = freightBillService.writeOff(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "核销失败：账单不存在或状态非已确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "作废账单（→3，原因必填，释放其下结算单）")
    @PostMapping("/{id}/void")
    public Result voidBill(@PathVariable("id") Long id,
                           @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (StringUtils.isBlank(reason)) {
            return Result.error(400, "作废原因必填");
        }
        try {
            boolean ok = freightBillService.voidBill(id, currentOperator(), reason);
            return ok ? Result.ok() : Result.error(400, "作废失败：账单不存在或状态非待确认/已确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "标记争议（→4，原因必填，不进核销统计）")
    @PostMapping("/{id}/dispute")
    public Result dispute(@PathVariable("id") Long id,
                          @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (StringUtils.isBlank(reason)) {
            return Result.error(400, "争议原因必填");
        }
        try {
            boolean ok = freightBillService.dispute(id, currentOperator(), reason);
            return ok ? Result.ok() : Result.error(400, "转争议失败：账单不存在或状态非待确认/已确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "解除争议（4→1）")
    @PostMapping("/{id}/resolve-dispute")
    public Result resolveDispute(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = freightBillService.resolveDispute(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "解除争议失败：账单不存在或状态非争议中");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * 月结锁定：已确认账单置为「已关账」（《139》）。仅 status=1 且未锁；
     * CAS 条件更新，并发冲突返回 409。锁定后核销/作废/争议/解除争议/差异标记一律拒绝。
     */
    @Operation(summary = "月结锁定（→已关账，写动作全冻）")
    @PostMapping("/{id}/lock")
    public Result lock(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            freightBillService.lock(id, currentOperator());
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * 反锁：解除月结锁定并留痕（原因必填）。与 {@link #lock} 同一权限码，
     * 由 BFF 侧按角色控制（只授财务/主管，普通经办不给）。
     */
    @Operation(summary = "反锁（解除月结锁定，原因必填）")
    @PostMapping("/{id}/unlock")
    public Result unlock(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            freightBillService.unlock(id, reason, currentOperator());
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "账期毛利口径对账（应收−应付−赔付）")
    @GetMapping("/{id}/diff")
    public Result diff(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Map<String, Object> vo = freightBillService.diffDetail(id);
        if (vo == null) {
            return Result.error(404, "账单不存在");
        }
        return Result.ok().put("data", vo);
    }

    @Operation(summary = "标记差异原因（枚举白名单 + 说明）")
    @PostMapping("/{id}/diff-reason")
    public Result markDiffReason(@PathVariable("id") Long id,
                                 @RequestParam("reason") String reason,
                                 @RequestParam(value = "note", required = false) String note) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = freightBillService.markDiffReason(id, reason, note, currentOperator());
            return ok ? Result.ok() : Result.error(400, "标记失败：账单不存在或差异原因不在枚举白名单内");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * RPT-04 账期回款：按客户统计应收账龄四桶（0-30/31-60/61-90/90+）与回款率。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @Operation(summary = "账期回款报表（账龄四桶+回款率）")
    @GetMapping("/receivable-aging")
    public Result receivableAging(
            @RequestParam(value = "endDate", required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        return Result.ok(freightBillService.receivableAging(endDate));
    }

    /**
     * RPT-05 坏账账龄：超 90 天未核销账单挂坏账风险，附坏账率与争议处置入口。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @Operation(summary = "坏账账龄报表（>90天未核销）")
    @GetMapping("/bad-debt")
    public Result badDebt(
            @RequestParam(value = "endDate", required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        return Result.ok(freightBillService.badDebt(endDate));
    }
}
