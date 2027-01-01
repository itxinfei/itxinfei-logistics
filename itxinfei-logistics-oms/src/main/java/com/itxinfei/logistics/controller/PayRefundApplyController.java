package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.PayRefundApply;
import com.itxinfei.logistics.service.IPayRefundApplyService;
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

import java.math.BigDecimal;
import java.util.Map;

/**
 * 退款申请两级审批登记态内部数据服务（PAY-03，《137》）。
 *
 * <p>网关无 /api/oms 通用路由，对外一律由 web-manager BFF 经 Feign 暴露
 * （{@code /api/manager/pay-refund/**}，权限码 {@code order:refund*}）。</p>
 *
 * <p>授权在 BFF：本控制器不加 {@code @SaCheckPermission}，操作人由 BFF 透传的
 * 登录态解密得到（{@link RequestContext#getUserId()}）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@RestController
@RequestMapping("pay-refund-apply")
@Tag(name = "退款申请两级审批登记态")
public class PayRefundApplyController {

    @Autowired
    private IPayRefundApplyService payRefundApplyService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private String str(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }

    private BigDecimal decimal(Object value) {
        if (value == null || StringUtils.isBlank(value.toString())) {
            return null;
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new XfException("金额格式不正确", 400);
        }
    }

    @Operation(summary = "退款申请分页（状态/订单ID/关键字/发起时间区间）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "orderId", required = false) String orderId,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "beginTime", required = false) String beginTime,
                       @RequestParam(value = "endTime", required = false) String endTime) {
        try {
            Page<PayRefundApply> result = payRefundApplyService.page(page, pageSize, status,
                    orderId, keyword, beginTime, endTime);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "退款申请详情")
    @GetMapping("/{id:\\d+}")
    public Result detail(@PathVariable("id") Long id) {
        try {
            return Result.ok().put("data", payRefundApplyService.detail(id));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "发起退款申请（落库为待初审）")
    @PostMapping("/submit")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            return Result.ok().put("data", payRefundApplyService.submit(body, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "初审（pass=true 转待终审；pass=false 驳回，原因必填）")
    @PostMapping("/{id:\\d+}/first")
    public Result first(@PathVariable("id") Long id,
                        @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            return Result.ok().put("data", payRefundApplyService.firstReview(
                    id, bool(b.get("pass")), str(b.get("remark")), currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "终审（pass=true 转审批通过；pass=false 驳回，原因必填）")
    @PostMapping("/{id:\\d+}/final")
    public Result finalReview(@PathVariable("id") Long id,
                              @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            return Result.ok().put("data", payRefundApplyService.finalReview(
                    id, bool(b.get("pass")), str(b.get("remark")), currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "作废申请（仅待初审/待终审，仅发起人本人）")
    @PostMapping("/{id:\\d+}/cancel")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            return Result.ok().put("data", payRefundApplyService.cancel(
                    id, str(b.get("reason")), currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "登记线下退款（仅审批通过；不调用渠道 API）")
    @PostMapping("/{id:\\d+}/record")
    public Result record(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            return Result.ok().put("data", payRefundApplyService.recordOffline(
                    id, b, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    private boolean bool(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }
}
