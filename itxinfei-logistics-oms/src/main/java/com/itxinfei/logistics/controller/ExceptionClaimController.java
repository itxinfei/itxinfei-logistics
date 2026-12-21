package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.service.IExceptionClaimService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 异常理赔内部接口 —— EXC-01（三段式：登记 → 定责 → 赔付）。
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/exception-claim/*} 暴露（见 ExceptionClaimFeign）。</p>
 *
 * <p>状态流转统一走 {@code StateTransitionValidator#validateExceptionClaimTransition}；
 * 已取消/已赔付单不可再定责（400），由服务层状态闸门保证。</p>
 */
@Slf4j
@RestController
@RequestMapping("exception-claim")
@Tag(name = "异常理赔(EXC-01)")
public class ExceptionClaimController {

    @Autowired
    private IExceptionClaimService exceptionClaimService;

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

    @Operation(summary = "登记理赔（状态置登记，写入结案时限）")
    @PostMapping("")
    public Result register(@RequestBody ExceptionClaimRegisterDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            OmsExceptionClaim entity = exceptionClaimService.register(dto, currentOperator());
            return Result.ok().put("data", entity);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[异常理赔] 登记失败: orderId={}", dto == null ? null : dto.getOrderId(), e);
            return Result.error(500, "登记失败，请稍后重试");
        }
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                       @RequestParam(value = "exceptionType", required = false) String exceptionType,
                       @RequestParam(value = "overdue", required = false) Boolean overdue) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        ExceptionClaimQueryDTO query = new ExceptionClaimQueryDTO();
        query.setOrderId(orderId);
        query.setStatus(status);
        query.setResponsibleParty(responsibleParty);
        query.setExceptionType(exceptionType);
        query.setOverdue(overdue);
        IPage<OmsExceptionClaim> p = exceptionClaimService.page(query, page, pageSize);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "导出理赔留痕（同分页筛选，上限 EXPORT_LIMIT 行）")
    @GetMapping("/export")
    public Result export(@RequestParam(value = "orderId", required = false) Long orderId,
                         @RequestParam(value = "status", required = false) Integer status,
                         @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                         @RequestParam(value = "exceptionType", required = false) String exceptionType,
                         @RequestParam(value = "overdue", required = false) Boolean overdue) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        ExceptionClaimQueryDTO query = new ExceptionClaimQueryDTO();
        query.setOrderId(orderId);
        query.setStatus(status);
        query.setResponsibleParty(responsibleParty);
        query.setExceptionType(exceptionType);
        query.setOverdue(overdue);
        return Result.ok().put("data", exceptionClaimService.exportRows(query));
    }

    @Operation(summary = "定责（登记 → 已定责，留痕操作人+时间）")
    @PutMapping("/{id}/responsibility")
    public Result confirmResponsibility(@PathVariable("id") Long id,
                                        @RequestBody ExceptionClaimConfirmDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            OmsExceptionClaim entity = exceptionClaimService.confirmResponsibility(id, dto, currentOperator());
            return Result.ok().put("data", entity);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[异常理赔] 定责失败: id={}", id, e);
            return Result.error(500, "定责失败，请稍后重试");
        }
    }

    @Operation(summary = "赔付确认（已定责 → 已赔付，不入支付通道）")
    @PutMapping("/{id}/compensate")
    public Result compensate(@PathVariable("id") Long id,
                             @RequestBody ExceptionClaimCompensateDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            OmsExceptionClaim entity = exceptionClaimService.compensate(id, dto, currentOperator());
            return Result.ok().put("data", entity);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[异常理赔] 赔付失败: id={}", id, e);
            return Result.error(500, "赔付失败，请稍后重试");
        }
    }

    @Operation(summary = "退回自提点（库存 +1，订单 11→9，仅自提点单）")
    @PutMapping("/{id}/return-to-outlet")
    public Result returnToOutlet(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            OmsExceptionClaim entity = exceptionClaimService.returnToOutlet(id, currentOperator());
            return Result.ok().put("data", entity);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[异常理赔] 退回自提点失败: id={}", id, e);
            return Result.error(500, "退回自提点失败，请稍后重试");
        }
    }

    @Operation(summary = "按月取已定责理赔明细（内部端点：卡 F 绩效归因用）")
    @GetMapping("/month-detail")
    public Result monthDetail(@RequestParam("month") String month,
                              @RequestParam(value = "partyNames", required = false) List<String> partyNames) {
        try {
            return Result.ok().put("data", exceptionClaimService.monthDetail(month, partyNames));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "取消理赔（仅登记态可取消）")
    @PutMapping("/{id}/cancel")
    public Result cancel(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = exceptionClaimService.cancel(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "取消失败：记录不存在");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[异常理赔] 取消失败: id={}", id, e);
            return Result.error(500, "取消失败，请稍后重试");
        }
    }
}
