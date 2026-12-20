package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.Quotation;
import com.itxinfei.logistics.service.IQuotationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 报价单内部接口 —— FEAT-003 报价单与协议价管理
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/quotation/*} 暴露（见 QuotationFeign）。</p>
 */
@Slf4j
@RestController
@RequestMapping("quotation")
@Tag(name = "报价单")
public class QuotationController {

    @Autowired
    private IQuotationService quotationService;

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

    @Operation(summary = "新增/修改报价单")
    @PostMapping
    public Result save(@RequestBody Quotation quotation) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            Quotation saved = quotationService.saveQuotation(quotation, currentOperator());
            return Result.ok().put("data", saved);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "报价单详情（含明细）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Quotation quotation = quotationService.detail(id);
        return quotation == null ? Result.error(404, "报价单不存在") : Result.ok().put("data", quotation);
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "memberId", required = false) String memberId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Page<Quotation> p = quotationService.page(page, pageSize, memberId, status, keyword);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "转协议价")
    @PostMapping("/{id}/convert")
    public Result convert(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            Long agreementId = quotationService.convertToAgreement(id, currentOperator());
            return Result.ok().put("data", agreementId);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "作废报价单")
    @PostMapping("/{id}/void")
    public Result voidQuotation(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = quotationService.voidQuotation(id, currentOperator());
        return ok ? Result.ok() : Result.error(400, "作废失败：报价单不存在或非草稿态");
    }
}
