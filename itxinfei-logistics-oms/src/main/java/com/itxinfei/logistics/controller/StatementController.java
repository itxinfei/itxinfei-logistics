/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单导出内部接口（FEAT-014）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.service.IFreightBillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 客户对账单（对外口径）—— FEAT-014
 *
 * <p>与 {@link FreightBillController} 的区别只在「调用方与归属」：
 * 本控制器面向客户端（web-customer）与对外导出，数据范围由调用方传入的 customerId 决定，
 * 服务端只做身份存在性校验，<b>不做跨客户放行</b>；管理端对账仍走 /freight-bill。</p>
 *
 * <p>账单本体不另建表：对账单 = 账单（应收载体）的对外视图 + 在线确认/异议动作，
 * 避免出现第二套金额口径（《79》卡 D 「不建明细表、不双写金额」的延续）。</p>
 */
@Slf4j
@RestController
@RequestMapping("statement")
@Tag(name = "客户对账单")
public class StatementController {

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

    /**
     * 客户视角账单列表：只返回该 customerId 名下、未作废的账单。
     * customerId 必填——不允许"不传就查全部"，越权面收死。
     */
    @Operation(summary = "客户对账单列表（按客户id，不含已作废）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam("customerId") String customerId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "billType", required = false) String billType,
                       @RequestParam(value = "counterparty", required = false) String counterparty) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (StringUtils.isBlank(customerId)) {
            return Result.error(400, "客户id不能为空");
        }
        return Result.ok().put("data",
                freightBillService.statementPage(page, pageSize, customerId, status, billType, counterparty));
    }

    /** 对账单详情（含分项、结算单明细、差异标记），归属校验在 BFF 层完成。 */
    @Operation(summary = "对账单详情（账单头+结算单+分项+差异）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Map<String, Object> vo = freightBillService.reconcile(id);
        if (vo == null) {
            return Result.error(404, "对账单不存在");
        }
        return Result.ok().put("data", vo);
    }

    /**
     * 客户在线确认：账单 0→1，联动其下结算单 0→1。
     * 与财务确认同一动作，身份由 BFF 区分（客户端只能确认自己名下的账单）。
     */
    @Operation(summary = "在线确认对账单（0→1）")
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = freightBillService.confirm(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "确认失败：对账单不存在或状态非待确认");
    }

    /** 客户提出异议：→4 争议中，原因必填，争议单不进核销统计。 */
    @Operation(summary = "对账异议（→4争议中，原因必填）")
    @PostMapping("/{id}/objection")
    public Result objection(@PathVariable("id") Long id,
                            @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (StringUtils.isBlank(reason)) {
            return Result.error(400, "异议原因必填");
        }
        boolean ok = freightBillService.dispute(id, currentOperator(), reason);
        return ok ? Result.ok() : Result.error(400, "提交失败：对账单不存在或状态非待确认/已确认");
    }

    /** 对账单导出（列白名单 + 导出留痕）；行结构见 FreightBillServiceImpl#exportRows。 */
    @Operation(summary = "对账单导出（含差异行原因标记）")
    @GetMapping("/{id}/export")
    public Result export(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<Map<String, Object>> rows = freightBillService.exportRows(id, currentOperator());
        if (rows == null) {
            return Result.error(404, "对账单不存在");
        }
        return Result.ok().put("data", rows);
    }
}
