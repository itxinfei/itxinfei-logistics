package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.service.ICarrierPayableBillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * 承运商对账单内部接口（FEAT-015）
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 web-manager 聚合
 * {@code /api/manager/payable-bill/*} 暴露。读写接口均需登录态。</p>
 */
@Slf4j
@RestController
@RequestMapping("carrier-payable-bill")
@Tag(name = "承运商对账单")
public class CarrierPayableBillController {

    @Autowired
    private ICarrierPayableBillService billService;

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

    @Operation(summary = "生成对账单（按承运商+账期归集已确认应付，幂等）")
    @PostMapping("/generate")
    public Result generate(@RequestParam("carrierId") Long carrierId,
                           @RequestParam(value = "month", required = false) String month) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            CarrierPayableBill bill = billService.generate(carrierId, month, currentOperator());
            if (bill == null) {
                return Result.error(400, "无可归集的已确认应付，未生成对账单");
            }
            return Result.ok().put("data", bill);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "按账期批量出账（自动化月结：扫描全部有已确认应付行的承运商）")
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
            Map<String, Object> summary = billService.generateByPeriod(
                    periodStart.toString(), periodEnd.toString(), currentOperator());
            return Result.ok().put("data", summary);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[对账单] 批量出账异常: period={}~{}", periodStart, periodEnd, e);
            return Result.error(500, "批量出账异常: " + e.getMessage());
        }
    }

    @Operation(summary = "对账单分页")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "billNo", required = false) String billNo,
                       @RequestParam(value = "carrierId", required = false) Long carrierId,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", billService.page(page, pageSize, billNo, carrierId, status));
    }

    @Operation(summary = "对账单详情（含归集应付行与差异行）")
    @GetMapping("/{id}/detail")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Object data = billService.detail(id);
        return data == null ? Result.error(404, "对账单不存在") : Result.ok().put("data", data);
    }

    @Operation(summary = "确认对账单（0→1）")
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestParam(value = "remark", required = false) String remark) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = billService.confirm(id, currentOperator(), remark);
            return ok ? Result.ok() : Result.error(400, "确认失败：对账单不存在或状态非待确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "追加差异行并重算总额（仅待确认态）")
    @PostMapping("/{id}/diff")
    public Result addDiff(@PathVariable("id") Long id,
                          @RequestParam(value = "payableId", required = false) Long payableId,
                          @RequestParam("amount") String amount,
                          @RequestParam(value = "reason", required = false) String reason,
                          @RequestParam(value = "remark", required = false) String remark) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        BigDecimal diffAmount;
        try {
            diffAmount = new BigDecimal(StringUtils.trim(amount));
        } catch (Exception e) {
            return Result.error(400, "差异金额格式非法");
        }
        try {
            boolean ok = billService.addDiff(id, payableId, diffAmount, reason, remark, currentOperator());
            return ok ? Result.ok() : Result.error(400, "追加失败：对账单不存在、状态非待确认，或参数不合法");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "删除差异行并重算总额（仅待确认态）")
    @PostMapping("/diff/remove")
    public Result removeDiff(@RequestParam("diffId") Long diffId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = billService.removeDiff(diffId, currentOperator());
            return ok ? Result.ok() : Result.error(400, "删除失败：差异行不存在或对账单状态非待确认");
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * 月结锁定：已确认对账单置为「已关账」（《139》）。仅 status=1 且未锁；
     * CAS 条件更新，并发冲突返回 409。锁定后差异行增删与付款申请一律拒绝。
     */
    @Operation(summary = "月结锁定（→已关账，写动作全冻）")
    @PostMapping("/{id}/lock")
    public Result lock(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            billService.lock(id, currentOperator());
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /** 反锁：解除月结锁定并留痕（原因必填）；权限码与锁定共用 finance:payable-bill:lock。 */
    @Operation(summary = "反锁（解除月结锁定，原因必填）")
    @PostMapping("/{id}/unlock")
    public Result unlock(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            billService.unlock(id, reason, currentOperator());
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }
}
