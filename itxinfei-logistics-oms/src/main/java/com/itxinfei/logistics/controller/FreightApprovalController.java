package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.FreightApproval;
import com.itxinfei.logistics.service.IFreightApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户运费审批单内部接口（《79》卡 H-4 / POD-08 FR-104）
 *
 * <p>数据/服务层：网关无 /api/oms 路由，对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/freight-approval/*} 暴露（见 FreightApprovalFeign）。</p>
 *
 * <p>🔴 D-27：审批通过 ≠ 打款。批准只写内部记账与留痕，本控制器不碰任何支付/结算调用。</p>
 */
@Slf4j
@RestController
@RequestMapping("freight-approval")
@Tag(name = "运费审批（POD-08）")
public class FreightApprovalController {

    @Autowired
    private IFreightApprovalService freightApprovalService;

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

    @Operation(summary = "某账单的审批留痕（新→旧）")
    @GetMapping("/bill/{billId}")
    public Result listByBill(@PathVariable("billId") Long billId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<FreightApproval> rows = freightApprovalService.listByBill(billId);
        // 附带账单维度的"当前是否有待审批单"，前端据此决定按钮文案（申请/撤回）
        boolean hasPending = rows.stream()
                .anyMatch(r -> r.getStatus() != null && r.getStatus() == FreightApproval.STATUS_SUBMITTED);
        return Result.ok().put("rows", rows).put("hasPending", hasPending);
    }

    @Operation(summary = "提交付款审批申请（同一账单仅一张待审批单）")
    @PostMapping("/bill/{billId}/apply")
    public Result apply(@PathVariable("billId") Long billId,
                        @RequestParam(value = "note", required = false) String note) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            FreightApproval approval = freightApprovalService.apply(billId, note, currentOperator());
            if (approval == null) {
                return Result.error(400, "该账单已有待审批申请，请先在留痕列表里撤回或等待审批结果");
            }
            return Result.ok().put("data", approval);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "审批（通过/驳回，驳回理由走枚举白名单）")
    @PutMapping("/{id}/audit")
    public Result audit(@PathVariable("id") Long id,
                        @RequestParam("pass") boolean pass,
                        @RequestParam(value = "rejectReason", required = false) String rejectReason,
                        @RequestParam(value = "note", required = false) String note) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = freightApprovalService.audit(id, pass, rejectReason, note, currentOperator());
        if (ok) {
            return Result.ok();
        }
        return Result.error(400, pass
                ? "审批失败：审批单不存在或已被处理（非待审批）"
                : "驳回失败：审批单不存在/已被处理，或驳回理由不在白名单内");
    }

    @Operation(summary = "撤回自己的待审批申请")
    @PutMapping("/{id}/withdraw")
    public Result withdraw(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = freightApprovalService.withdraw(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "撤回失败：审批单不存在/已被处理，或不是本人提交的申请");
    }

    /**
     * 审批留痕导出：返回行数据，CSV 由前端组装（与本仓卡 F 司机绩效导出同做法，后端不引 xlsx 依赖）。
     *
     * @param billId 账单id，可空（空=全部）
     * @param limit  行数上限，默认 1000
     */
    @Operation(summary = "审批留痕导出（行数据，CSV 前端组装）")
    @GetMapping("/export")
    public Result export(@RequestParam(value = "billId", required = false) Long billId,
                         @RequestParam(value = "limit", required = false) Integer limit) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<FreightApproval> rows = freightApprovalService.exportRows(billId, limit == null ? 0 : limit);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rows", rows);
        data.put("limit", 1000);
        return Result.ok().put("data", data);
    }
}
