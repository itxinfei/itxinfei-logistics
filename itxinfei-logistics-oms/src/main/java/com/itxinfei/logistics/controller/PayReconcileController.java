package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.PayReconcileBatch;
import com.itxinfei.logistics.entity.PayReconcileDetail;
import com.itxinfei.logistics.service.IPayReconcileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 渠道对账文件导入与差异比对内部数据服务（PAY-04，《138》）。
 *
 * <p>网关无 /api/oms 通用路由，对外一律由 web-manager BFF 经 Feign 暴露
 * （{@code /api/manager/finance/pay-reconcile/**}，权限码 {@code finance:pay-reconcile:*}）。</p>
 *
 * <p>授权在 BFF：本控制器不加 {@code @SaCheckPermission}，操作人由 BFF 透传的
 * 登录态解密得到（{@link RequestContext#getUserId()}）。</p>
 *
 * <p>登记态口径（D-65 + Q-X46）：只做文件导入、逐笔匹配与差异留痕，
 * 不产生任何资金动作，真实支付渠道挂起期间不接线上对账 API。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@RestController
@RequestMapping("pay-reconcile")
@Tag(name = "渠道对账文件导入与差异比对")
public class PayReconcileController {

    @Autowired
    private IPayReconcileService payReconcileService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private String str(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }

    @Operation(summary = "导入渠道账单并按两级匹配生成差异清单（rows/reconcileDate/channel）")
    @PostMapping("/import")
    public Result importRows(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            return Result.ok().put("data", payReconcileService.importRows(body, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "对账批次分页（渠道/状态/批次号/对账日期区间）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "channel", required = false) String channel,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "beginDate", required = false) String beginDate,
                       @RequestParam(value = "endDate", required = false) String endDate,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        try {
            Page<PayReconcileBatch> result = payReconcileService.page(page, pageSize, channel,
                    status, beginDate, endDate, keyword);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "对账批次详情")
    @GetMapping("/{id:\\d+}")
    public Result detail(@PathVariable("id") Long id) {
        try {
            return Result.ok().put("data", payReconcileService.detail(id));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "批次明细分页（按匹配结果过滤，差异即 matchStatus!=1）")
    @GetMapping("/{id:\\d+}/details")
    public Result details(@PathVariable("id") Long id,
                          @RequestParam(value = "page", required = false) Integer page,
                          @RequestParam(value = "pageSize", required = false) Integer pageSize,
                          @RequestParam(value = "matchStatus", required = false) Integer matchStatus,
                          @RequestParam(value = "keyword", required = false) String keyword) {
        try {
            Page<PayReconcileDetail> result = payReconcileService.detailPage(id, page, pageSize,
                    matchStatus, keyword);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "确认核对（待核对→已核对，CAS；批次锁定）")
    @PostMapping("/{id:\\d+}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        try {
            String remark = body == null ? null : str(body.get("remark"));
            return Result.ok().put("data", payReconcileService.confirm(id, remark, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }
}
